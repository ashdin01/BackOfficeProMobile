package au.com.harcourtapples.bopro.api.models

import com.google.gson.annotations.SerializedName

// ── Reference data from BackOfficePro, cached for use without signal ─────────

data class MarketData(
    @SerializedName("as_of")        val asOf: String = "",
    @SerializedName("sales_from")   val salesFrom: String? = null,
    @SerializedName("sales_to")     val salesTo: String? = null,
    val sellers: List<MarketSeller> = emptyList(),
    @SerializedName("vendor_names") val vendorNames: List<String> = emptyList(),
    val products: List<MarketProduct> = emptyList(),
    @SerializedName("order_suppliers") val orderSuppliers: List<MarketSupplier> = emptyList(),
    @SerializedName("open_orders")     val openOrders: List<MarketOrder> = emptyList()
)

/** A supplier that can be sent an order. */
data class MarketSupplier(val id: Int = 0, val name: String = "")

/** A draft or sent purchase order still waiting for its invoice. */
data class MarketOrder(
    @SerializedName("po_id")         val poId: Int = 0,
    @SerializedName("po_number")     val poNumber: String = "",
    val status: String = "",
    @SerializedName("supplier_id")   val supplierId: Int = 0,
    @SerializedName("supplier_name") val supplierName: String = "",
    val lines: List<MarketOrderLine> = emptyList()
)

data class MarketOrderLine(
    val barcode: String = "",
    val description: String = "",
    val packs: Double = 0.0,
    @SerializedName("pack_size") val packSize: Double = 0.0,
    @SerializedName("buy_unit")  val buyUnit: String = "Carton"
)

data class MarketSeller(
    val id: Int = 0,
    val name: String = "",
    @SerializedName("is_cash") val isCash: Boolean = false
)

data class MarketProduct(
    val barcode: String = "",
    val plu: String = "",
    val description: String = "",
    val basis: String = "ea",                                   // "kg" or "ea"
    @SerializedName("sell_price")  val sellPrice: Double = 0.0,
    @SerializedName("cost_price")  val costPrice: Double = 0.0,
    @SerializedName("tax_rate")    val taxRate: Double = 0.0,
    val market: Boolean = false,
    @SerializedName("carton_size") val cartonSize: Double = 0.0,
    @SerializedName("buy_unit")    val buyUnit: String = "Carton",
    @SerializedName("supplier_id") val supplierId: Int = 0,    // default supplier
    @SerializedName("sold_7d")     val sold7d: Double? = null, // kg or each; null: unknown
    val group: String = ""                                     // product group, may be none
)

// ── What is typed on the phone (kept as text so half-typed values survive) ───

data class MarketLine(
    val key: String = "",
    val barcode: String? = null,        // null: not yet a product
    val description: String = "",
    val basis: String = "ea",
    val cartons: String = "",
    val size: String = "",
    val price: String = "",
    val sell: String? = null,           // null: sell price left alone
    val taxRate: Double = 0.0,
    val currentSell: Double = 0.0,
    val lastCost: Double = 0.0,
    val buyUnit: String = "Carton",
    val fromOrder: Boolean = false      // filled in from a purchase order
)

data class MarketCharge(
    val key: String = "",
    val description: String = "",
    val amount: String = "",
    val hasGst: Boolean = false
)

object MarketStatus {
    const val WAITING = "WAITING"
    const val SENT = "SENT"
    const val FAILED = "FAILED"
}

data class MarketInvoice(
    val clientRef: String = "",
    val supplierId: Int = 0,
    val sellerName: String = "",
    val isCash: Boolean = false,
    val vendorName: String = "",
    val invoiceNumber: String = "",
    val total: String = "",
    val mismatchReason: String = "",
    val lines: List<MarketLine> = emptyList(),
    val charges: List<MarketCharge> = emptyList(),
    val status: String = MarketStatus.WAITING,
    val attempted: Boolean = false,     // a send was tried, so the PC may already have it
    val error: String = "",
    val poNumber: String = "",
    val poId: Int? = null,              // the order this invoice answers
    val orderNumber: String = ""
)

/** Something to buy: just how many (cartons, trays, bins...), whatever each holds. */
data class MarketWanted(
    val barcode: String? = null,        // null: typed in, not yet a product
    val description: String = "",
    val cartons: Int = 0,
    val skipped: Boolean = false,       // "not buying today"
    val supplierId: Int? = null         // who to order from today; null: default, 0: at the market
)

data class MarketTrip(
    val list: List<MarketWanted> = emptyList(),
    val draft: MarketInvoice? = null,
    val invoices: List<MarketInvoice> = emptyList(),
    val reportRefs: List<String> = emptyList(),   // "Confirm & send" waiting for the PC
    val lastReport: String = ""
)

// ── Requests / responses ─────────────────────────────────────────────────────

data class MarketLineRequest(
    val barcode: String?,
    val description: String,
    val basis: String,
    val cartons: Double,
    @SerializedName("carton_size")  val cartonSize: Double,
    @SerializedName("carton_price") val cartonPrice: Double,
    @SerializedName("new_sell")     val newSell: Double?,
    @SerializedName("buy_unit")     val buyUnit: String
)

data class MarketChargeRequest(
    val description: String,
    val amount: Double,
    @SerializedName("tax_rate")    val taxRate: Double,
    @SerializedName("charge_type") val chargeType: String
)

data class MarketInvoiceRequest(
    @SerializedName("client_ref")      val clientRef: String,
    @SerializedName("po_id")           val poId: Int?,
    @SerializedName("supplier_id")     val supplierId: Int,
    @SerializedName("vendor_name")     val vendorName: String,
    @SerializedName("invoice_number")  val invoiceNumber: String,
    @SerializedName("invoice_total")   val invoiceTotal: Double,
    @SerializedName("mismatch_reason") val mismatchReason: String,
    val lines: List<MarketLineRequest>,
    val charges: List<MarketChargeRequest>
)

data class MarketOrderRequestLine(val barcode: String, val packs: Int)

data class MarketOrderRequest(
    @SerializedName("supplier_id") val supplierId: Int,
    val lines: List<MarketOrderRequestLine>
)

data class MarketOrdersRequest(val orders: List<MarketOrderRequest>)

data class MarketDraft(
    @SerializedName("po_number")     val poNumber: String = "",
    @SerializedName("supplier_name") val supplierName: String = "",
    @SerializedName("line_count")    val lineCount: Int = 0
)

data class MarketOrdersResponse(val drafts: List<MarketDraft> = emptyList())

data class MarketInvoiceResponse(@SerializedName("po_number") val poNumber: String = "")

data class MarketReportRequest(@SerializedName("client_refs") val clientRefs: List<String>)

data class MarketReportResponse(val count: Int = 0, val pdf: String? = null)
