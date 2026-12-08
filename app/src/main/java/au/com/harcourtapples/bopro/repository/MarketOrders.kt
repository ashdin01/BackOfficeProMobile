package au.com.harcourtapples.bopro.repository

import au.com.harcourtapples.bopro.api.models.MarketData
import au.com.harcourtapples.bopro.api.models.MarketOrder
import au.com.harcourtapples.bopro.api.models.MarketTrip
import au.com.harcourtapples.bopro.api.models.MarketWanted

/** Who a list item is ordered from, and which orders still await an invoice. */
object MarketOrders {

    /** Supplier to order from today, or 0 to buy it at the market. */
    fun supplierFor(wanted: MarketWanted, data: MarketData?): Int {
        if (data == null || wanted.barcode == null) return 0
        val id = wanted.supplierId
            ?: data.products.find { it.barcode == wanted.barcode }?.supplierId ?: 0
        return if (data.orderSuppliers.any { it.id == id }) id else 0
    }

    /** Open orders no invoice on this trip answers yet. */
    fun waiting(trip: MarketTrip, data: MarketData?): List<MarketOrder> {
        val used = (trip.invoices + listOfNotNull(trip.draft)).mapNotNull { it.poId }.toSet()
        return data?.openOrders.orEmpty().filter { it.poId !in used }
    }

    fun orderedFrom(barcode: String?, data: MarketData?): String =
        data?.openOrders.orEmpty()
            .filter { order -> order.lines.any { it.barcode == barcode } }
            .joinToString { it.supplierName }
}
