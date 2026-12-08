package au.com.harcourtapples.bopro.repository

import android.content.Context
import au.com.harcourtapples.bopro.SettingsStore
import au.com.harcourtapples.bopro.api.ApiClient
import au.com.harcourtapples.bopro.api.models.*
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.io.File
import java.util.UUID

/**
 * Market invoices. Everything typed is saved on the phone straight away; finished invoices
 * queue until the shop PC answers. Each carries its own reference, so sending one twice
 * cannot add stock twice.
 */
class MarketRepository(context: Context, private val settings: SettingsStore) {

    private val appContext = context.applicationContext
    private val tripFile = File(appContext.filesDir, "market_trip.json")
    private val dataFile = File(appContext.filesDir, "market_data.json")
    private val gson = Gson()
    private val sending = Mutex()

    private val _trip = MutableStateFlow(read(tripFile, MarketTrip::class.java) ?: MarketTrip())
    val trip: StateFlow<MarketTrip> = _trip

    private val _data = MutableStateFlow(read(dataFile, MarketData::class.java))
    val data: StateFlow<MarketData?> = _data

    private fun <T> read(file: File, type: Class<T>): T? = try {
        if (file.exists()) gson.fromJson(file.readText(), type) else null
    } catch (_: Exception) { null }

    private fun write(file: File, value: Any) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(gson.toJson(value))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized
    private fun updateTrip(change: (MarketTrip) -> MarketTrip) {
        val next = change(_trip.value)
        write(tripFile, next)
        _trip.value = next
    }

    @Synchronized
    private fun setData(next: MarketData) {
        write(dataFile, next)
        _data.value = next
    }

    val hasPending: Boolean
        get() = _trip.value.let { t ->
            t.reportRefs.isNotEmpty() || t.invoices.any { it.status == MarketStatus.WAITING }
        }

    // ── Shopping list ────────────────────────────────────────────────────────

    /** Set how many cartons of an item to buy; zero takes it off the list. */
    fun setWanted(barcode: String?, description: String, cartons: Int) = updateTrip { t ->
        val existing = t.list.find { MarketList.same(it, barcode, description) }
        val list = when {
            cartons <= 0 -> t.list.filter { it !== existing }
            existing == null -> t.list + MarketWanted(barcode, description, cartons)
            else -> t.list.map { if (it === existing) it.copy(cartons = cartons, skipped = false) else it }
        }
        t.copy(list = list)
    }

    fun setSkipped(wanted: MarketWanted, skipped: Boolean) = updateTrip { t ->
        t.copy(list = t.list.map { if (it == wanted) it.copy(skipped = skipped) else it })
    }

    fun clearList() = updateTrip { it.copy(list = emptyList()) }

    fun setOrderSupplier(wanted: MarketWanted, supplierId: Int) = updateTrip { t ->
        t.copy(list = t.list.map { if (it == wanted) it.copy(supplierId = supplierId) else it })
    }

    /**
     * Make the draft purchase orders on the PC match the list. The whole list goes each
     * time, so it is safe to repeat. Returns what to tell the user.
     */
    suspend fun sendOrders(): String = try {
        val data = _data.value
        val orders = _trip.value.list
            .filter { !it.skipped && it.barcode != null }
            .groupBy { MarketOrders.supplierFor(it, data) }
            .filterKeys { it > 0 }
            .map { (supplierId, items) ->
                MarketOrderRequest(supplierId, items.map { MarketOrderRequestLine(it.barcode!!, it.cartons) })
            }
        val resp = api().postMarketOrders(MarketOrdersRequest(orders))
        val body = resp.body()
        if (resp.isSuccessful && body != null) {
            refresh()
            if (body.drafts.isEmpty()) "No new draft orders were needed."
            else "Draft orders on the PC, to check and send:\n" +
                body.drafts.joinToString("\n") { "${it.poNumber}  ${it.supplierName} (${it.lineCount} item(s))" }
        } else if (resp.code() == 404) "BackOfficePro on the PC needs updating first."
        else "Not sent: ${message(resp)}"
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        "Can't reach the shop PC. Try again on the shop Wi-Fi."
    }

    /** Choose the seller on the open invoice, filling in what was ordered from them. */
    fun chooseSeller(seller: MarketSeller) {
        val data = _data.value
        updateTrip { t ->
            val draft = t.draft ?: return@updateTrip t
            // Lines filled in for a previously chosen seller, and not yet priced, go.
            val kept = draft.lines.filterNot { it.fromOrder && it.price.isBlank() }
            val order = MarketOrders.waiting(t.copy(draft = null), data)
                .firstOrNull { it.supplierId == seller.id }
            val added = order?.lines.orEmpty()
                .filter { line -> kept.none { it.barcode == line.barcode } }
                .mapNotNull { line ->
                    val p = data?.products?.find { it.barcode == line.barcode } ?: return@mapNotNull null
                    MarketLine(
                        key = UUID.randomUUID().toString(), barcode = p.barcode, description = p.description,
                        basis = p.basis, cartons = MarketPricing.qty(line.packs), buyUnit = line.buyUnit,
                        size = BuyUnit.fixedSize(line.buyUnit)?.toString() ?: MarketPricing.qty(line.packSize),
                        taxRate = p.taxRate, currentSell = p.sellPrice, lastCost = p.costPrice,
                        fromOrder = true
                    )
                }
            t.copy(draft = draft.copy(
                supplierId = seller.id, sellerName = seller.name, isCash = seller.isCash,
                lines = kept + added, poId = order?.poId, orderNumber = order?.poNumber ?: ""
            ))
        }
    }

    // ── Editing ──────────────────────────────────────────────────────────────

    fun startInvoice() {
        if (_trip.value.draft != null) return
        updateTrip { it.copy(draft = MarketInvoice(clientRef = UUID.randomUUID().toString()), lastReport = "") }
    }

    fun updateDraft(change: (MarketInvoice) -> MarketInvoice) =
        updateTrip { t -> t.draft?.let { t.copy(draft = change(it)) } ?: t }

    fun discardDraft() = updateTrip { t ->
        // A reopened invoice that is thrown away must not hold up the price change sheet.
        t.copy(draft = null, reportRefs = t.reportRefs - (t.draft?.clientRef ?: ""))
    }

    fun finishDraft() {
        val draft = _trip.value.draft ?: return
        val done = draft.copy(status = MarketStatus.WAITING, attempted = false, error = "")
        _data.value?.let { setData(applyPrices(it, done)) }
        updateTrip { t ->
            t.copy(draft = null, invoices = t.invoices.filter { it.clientRef != done.clientRef } + done)
        }
    }

    /** Not once the PC might have it: a changed resend would be ignored. */
    fun canChange(invoice: MarketInvoice): Boolean =
        invoice.status == MarketStatus.FAILED ||
            (invoice.status == MarketStatus.WAITING && !invoice.attempted)

    fun reopen(clientRef: String) = updateTrip { t ->
        val invoice = t.invoices.find { it.clientRef == clientRef }
        if (t.draft != null || invoice == null || !canChange(invoice)) t
        else t.copy(draft = invoice, invoices = t.invoices - invoice)
    }

    fun delete(clientRef: String) = updateTrip { t ->
        val invoice = t.invoices.find { it.clientRef == clientRef }
        if (invoice == null || !canChange(invoice)) t
        else t.copy(invoices = t.invoices - invoice, reportRefs = t.reportRefs - clientRef)
    }

    /**
     * "Confirm & send": ask for the price change sheet covering this trip's invoices.
     * The shopping list ends with the trip; unbought items do not carry over.
     */
    fun confirmTrip() = updateTrip { t ->
        t.copy(reportRefs = t.invoices.map { it.clientRef }, lastReport = "", list = emptyList())
    }

    /** Show prices entered on this phone as current, even before the PC has them. */
    private fun applyPrices(data: MarketData, invoice: MarketInvoice): MarketData {
        val byBarcode = invoice.lines.filter { it.barcode != null }.associateBy { it.barcode }
        val products = data.products.map { p ->
            val line = byBarcode[p.barcode] ?: return@map p
            p.copy(
                sellPrice = MarketPricing.num(line.sell) ?: p.sellPrice,
                costPrice = MarketPricing.unitCost(line) ?: p.costPrice,
                cartonSize = MarketPricing.num(line.size) ?: p.cartonSize,
                buyUnit = line.buyUnit
            )
        }
        val names = if (invoice.isCash && invoice.vendorName.isNotBlank())
            (listOf(invoice.vendorName.trim()) + data.vendorNames).distinctBy { it.lowercase() }
        else data.vendorNames
        return data.copy(products = products, vendorNames = names)
    }

    // ── Talking to the PC ────────────────────────────────────────────────────

    private suspend fun api() = run {
        ApiClient.setTrustedFingerprint(settings.trustedCertFingerprint.first().ifBlank { null })
        ApiClient.service(settings.serverUrl.first(), settings.apiKey.first())
    }

    /** Fetch sellers and products. Returns an error message, or null on success. */
    suspend fun refresh(): String? = try {
        val resp = api().getMarketData()
        val body = resp.body()
        if (resp.isSuccessful && body != null) {
            val waiting = _trip.value.invoices.filter { it.status == MarketStatus.WAITING }
            setData(waiting.fold(body, ::applyPrices))
            null
        } else if (resp.code() == 404) "BackOfficePro on the PC needs updating first."
        else "Server error ${resp.code()}"
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        "Can't reach the shop PC — using the saved list."
    }

    /** Send whatever is queued. True when nothing is left to send. */
    suspend fun sync(): Boolean = sending.withLock {
        if (!hasPending) return@withLock true
        var sentAny = false
        try {
            val api = api()
            for (invoice in _trip.value.invoices.filter { it.status == MarketStatus.WAITING }) {
                // Re-read: it may have been reopened or deleted while an earlier one was sending.
                val current = _trip.value.invoices.find { it.clientRef == invoice.clientRef } ?: continue
                replace(current.copy(attempted = true))
                val resp = api.postMarketInvoice(toRequest(current))
                when {
                    resp.isSuccessful -> {
                        sentAny = true
                        replace(current.copy(
                            status = MarketStatus.SENT, attempted = true, error = "",
                            poNumber = resp.body()?.poNumber ?: ""))
                    }
                    resp.code() == 400 || resp.code() == 409 -> replace(current.copy(
                        status = MarketStatus.FAILED, attempted = true, error = message(resp)))
                    else -> return@withLock false
                }
            }
            if (sentAny) refresh()      // drop the orders just received from the open list
            sendReport(api)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withLock false
        }
        !hasPending
    }

    private suspend fun sendReport(api: au.com.harcourtapples.bopro.api.ApiService) {
        val refs = _trip.value.reportRefs
        if (refs.isEmpty()) return
        val covered = _trip.value.invoices.filter { it.clientRef in refs }
        val allSent = covered.size == refs.size && covered.all { it.status == MarketStatus.SENT }
        if (!allSent) return
        val resp = api.postMarketPriceChanges(MarketReportRequest(refs))
        val body = resp.body()
        if (resp.isSuccessful && body != null) {
            val text = if (body.pdf == null) "Trip sent. No sell prices changed, so no PDF was made."
                       else "Trip sent. ${body.count} price change(s) saved to the PC's Downloads:\n${body.pdf}"
            updateTrip { t ->
                t.copy(invoices = t.invoices.filter { it.clientRef !in refs },
                       reportRefs = emptyList(), lastReport = text)
            }
        }
    }

    private fun replace(invoice: MarketInvoice) = updateTrip { t ->
        t.copy(invoices = t.invoices.map { if (it.clientRef == invoice.clientRef) invoice else it })
    }

    private fun message(resp: Response<*>): String = try {
        gson.fromJson(resp.errorBody()?.string(), JsonObject::class.java).get("message").asString
    } catch (_: Exception) { "Rejected by BackOfficePro (${resp.code()})" }

    private fun toRequest(i: MarketInvoice) = MarketInvoiceRequest(
        clientRef = i.clientRef,
        poId = i.poId,
        supplierId = i.supplierId,
        vendorName = i.vendorName.trim(),
        invoiceNumber = i.invoiceNumber.trim(),
        invoiceTotal = MarketPricing.num(i.total) ?: 0.0,
        mismatchReason = i.mismatchReason.trim(),
        lines = i.lines.map { l ->
            MarketLineRequest(
                barcode = l.barcode,
                description = l.description,
                basis = l.basis,
                cartons = MarketPricing.num(l.cartons) ?: 0.0,
                cartonSize = MarketPricing.num(l.size) ?: 0.0,
                cartonPrice = MarketPricing.num(l.price) ?: 0.0,
                // Only a price the user actually changed, so an untouched line never
                // overwrites a price set at the shop in the meantime.
                newSell = MarketPricing.num(l.sell)?.takeIf {
                    l.barcode != null && MarketPricing.round2(it) != MarketPricing.round2(l.currentSell)
                },
                buyUnit = l.buyUnit
            )
        },
        charges = i.charges.map { c ->
            val amount = MarketPricing.num(c.amount) ?: 0.0
            MarketChargeRequest(
                description = c.description,
                amount = amount,
                taxRate = if (c.hasGst) 10.0 else 0.0,
                chargeType = if (amount < 0) "ROUNDING" else "OTHER"
            )
        }
    )
}
