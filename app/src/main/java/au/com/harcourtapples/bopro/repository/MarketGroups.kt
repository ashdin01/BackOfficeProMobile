package au.com.harcourtapples.bopro.repository

import au.com.harcourtapples.bopro.api.models.MarketData

/** Shopping list order: group A–Z, then item A–Z; items with no group come last. */
object MarketGroups {
    const val NONE = "No group"

    fun <T> grouped(items: List<T>, data: MarketData?, barcode: (T) -> String?, name: (T) -> String)
        : List<Pair<String, List<T>>> {
        val groups = data?.products.orEmpty().associate { it.barcode to it.group }
        return items
            .groupBy { item -> barcode(item)?.let { groups[it] }.orEmpty() }
            .toList()
            .sortedWith(compareBy({ it.first.isEmpty() }, { it.first.lowercase() }))
            .map { (group, members) ->
                group.ifEmpty { NONE } to members.sortedBy { name(it).lowercase() }
            }
    }
}
