package au.com.harcourtapples.bopro.repository

import au.com.harcourtapples.bopro.api.models.MarketLine
import au.com.harcourtapples.bopro.api.models.MarketTrip
import au.com.harcourtapples.bopro.api.models.MarketWanted
import kotlin.math.ceil

/**
 * What is left to buy is worked out from the invoices rather than stored, so editing or
 * deleting an invoice puts its items back on the list by itself.
 */
object MarketList {

    fun same(wanted: MarketWanted, barcode: String?, description: String): Boolean =
        if (wanted.barcode != null) wanted.barcode == barcode
        else barcode == null && wanted.description.equals(description, true)

    private fun cartonsOn(wanted: MarketWanted, lines: List<MarketLine>): Double =
        lines.filter { same(wanted, it.barcode, it.description) }
            .sumOf { MarketPricing.num(it.cartons) ?: 0.0 }

    /** Cartons on this trip's finished invoices (not those of a trip already confirmed). */
    fun bought(wanted: MarketWanted, trip: MarketTrip): Double =
        cartonsOn(wanted, trip.invoices.filter { it.clientRef !in trip.reportRefs }.flatMap { it.lines })

    fun remaining(wanted: MarketWanted, trip: MarketTrip): Double =
        (wanted.cartons - bought(wanted, trip)).coerceAtLeast(0.0)

    fun toBuy(trip: MarketTrip): List<MarketWanted> =
        trip.list.filter { !it.skipped && remaining(it, trip) > 0 }
            .sortedBy { it.description.lowercase() }

    /** Still to buy after also allowing for the invoice being typed now. */
    fun toBuyNow(trip: MarketTrip): List<Pair<MarketWanted, Int>> {
        val draftLines = trip.draft?.lines.orEmpty()
        return toBuy(trip).mapNotNull { w ->
            val left = remaining(w, trip) - cartonsOn(w, draftLines)
            if (left > 0) w to ceil(left).toInt() else null
        }
    }
}
