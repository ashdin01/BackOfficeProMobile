package au.com.harcourtapples.bopro.repository

import au.com.harcourtapples.bopro.api.models.MarketInvoice
import au.com.harcourtapples.bopro.api.models.MarketLine
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Invoice sums and mark-up. The totals mirror BackOfficePro's market_controller, which
 * re-checks them: change both together.
 *
 * Carton prices and costs are ex GST; sell prices include it.
 */
object MarketPricing {
    const val MIN_MARKUP = 70.0
    const val MAX_MARKUP = 100.0
    private const val COST_JUMP = 0.30
    private const val TOTAL_TOLERANCE = 0.02

    fun num(text: String?): Double? =
        text?.trim()?.replace(',', '.')?.toDoubleOrNull()?.takeIf { !it.isNaN() && !it.isInfinite() }

    fun round2(value: Double): Double =
        BigDecimal(value.toString()).setScale(2, RoundingMode.HALF_UP).toDouble()

    fun money(value: Double): String = String.format(Locale.US, "%.2f", value)

    fun qty(value: Double): String =
        if (value == Math.floor(value)) value.toLong().toString() else value.toString()

    /** Cost per kg or each, or null until size and price are entered. */
    fun unitCost(line: MarketLine): Double? {
        val size = num(line.size) ?: return null
        val price = num(line.price) ?: return null
        return if (size > 0 && price >= 0) price / size else null
    }

    fun lineEx(line: MarketLine): Double = round2((num(line.cartons) ?: 0.0) * (num(line.price) ?: 0.0))

    fun enteredTotal(invoice: MarketInvoice): Double {
        val lines = invoice.lines.sumOf { lineEx(it) + round2(lineEx(it) * it.taxRate / 100) }
        val charges = invoice.charges.sumOf { round2(num(it.amount) ?: 0.0) }
        return round2(lines + charges)
    }

    fun totalsDiffer(invoice: MarketInvoice): Boolean {
        val total = num(invoice.total) ?: return true
        return abs(enteredTotal(invoice) - total) > TOTAL_TOLERANCE + 1e-9
    }

    fun sellPrice(line: MarketLine): Double? = if (line.sell == null) line.currentSell else num(line.sell)

    fun markup(sell: Double, cost: Double, taxRate: Double): Double? =
        if (cost > 0 && sell > 0) (sell / (1 + taxRate / 100) / cost - 1) * 100 else null

    fun sellFor(markup: Double, cost: Double, taxRate: Double): Double =
        round2(cost * (1 + markup / 100) * (1 + taxRate / 100))

    fun outsideRange(markup: Double): Boolean = markup < MIN_MARKUP - 0.5 || markup > MAX_MARKUP + 0.5

    /** .49/.99 prices inside 70–100%; if there are none, the nearest one on each side. */
    fun suggestions(cost: Double, taxRate: Double): List<Double> {
        if (cost <= 0) return emptyList()
        val low = sellFor(MIN_MARKUP, cost, taxRate)
        val high = sellFor(MAX_MARKUP, cost, taxRate)
        val endings = (0..ceil(high).toInt() + 1).flatMap { listOf(round2(it + 0.49), round2(it + 0.99)) }
        val inside = endings.filter { it in low..high }
        if (inside.isNotEmpty()) {
            return if (inside.size <= 4) inside
            else (0..3).map { inside[it * (inside.size - 1) / 3] }
        }
        return listOfNotNull(endings.lastOrNull { it < low }, endings.firstOrNull { it > high })
    }

    /** Reasons the invoice cannot be finished at all. */
    fun problems(invoice: MarketInvoice, others: List<MarketInvoice>): List<String> {
        val out = mutableListOf<String>()
        if (invoice.supplierId == 0) out += "Choose the seller."
        if (invoice.isCash && invoice.vendorName.isBlank()) out += "Enter the cash seller's name."
        if (!invoice.isCash && invoice.invoiceNumber.isBlank()) out += "Enter the invoice number."
        if (num(invoice.total) == null) out += "Enter the invoice total."
        if (invoice.lines.isEmpty()) out += "Add at least one item."
        invoice.lines.forEach { l ->
            if ((num(l.cartons) ?: 0.0) <= 0) out += "${l.description}: enter how many ${BuyUnit.plural(l.buyUnit, 2.0).lowercase()}."
            if ((num(l.size) ?: 0.0) <= 0) out += "${l.description}: enter what a ${l.buyUnit.lowercase()} holds."
            if ((num(l.price) ?: -1.0) < 0) out += "${l.description}: enter the price per ${l.buyUnit.lowercase()}."
            if (l.barcode != null && l.sell != null && (num(l.sell) ?: 0.0) <= 0)
                out += "${l.description}: check the sell price."
        }
        invoice.charges.forEach { if (num(it.amount) == null) out += "${it.description}: enter the amount." }
        val number = invoice.invoiceNumber.trim()
        if (number.isNotEmpty() && others.any {
                it.clientRef != invoice.clientRef && it.supplierId == invoice.supplierId &&
                    it.vendorName.equals(invoice.vendorName, true) && it.invoiceNumber.trim().equals(number, true)
            }) out += "Invoice $number from this seller is already on this trip."
        return out
    }

    /** Things worth a second look before finishing; the user may carry on. */
    fun warnings(invoice: MarketInvoice): List<String> = invoice.lines.flatMap { l ->
        val cost = unitCost(l) ?: return@flatMap emptyList<String>()
        val out = mutableListOf<String>()
        if (l.lastCost > 0 && abs(cost - l.lastCost) / l.lastCost > COST_JUMP)
            out += "${l.description}: cost $${money(cost)} was $${money(l.lastCost)}."
        val sell = sellPrice(l)
        val markup = if (l.barcode != null && sell != null) markup(sell, cost, l.taxRate) else null
        if (markup != null && outsideRange(markup))
            out += "${l.description}: mark-up ${Math.round(markup)}% at $${money(sell!!)}."
        out
    }
}
