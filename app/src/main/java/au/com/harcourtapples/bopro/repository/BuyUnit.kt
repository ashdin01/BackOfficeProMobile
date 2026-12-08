package au.com.harcourtapples.bopro.repository

/**
 * What goods are bought as. Mirrors BackOfficePro's config BUY_UNITS / utils/buy_unit.py:
 * change both together. Dec measures have a set size.
 */
object BuyUnit {
    val ALL = listOf("Carton", "Tray", "Bin", "Bag", "Half-Dec", "Dec")

    fun fixedSize(name: String): Int? = when (name) {
        "Dec" -> 10
        "Half-Dec" -> 5
        else -> null
    }

    fun label(name: String): String = fixedSize(name)?.let { "$name ($it)" } ?: name

    fun plural(name: String, count: Double): String = if (count == 1.0) name else name + "s"
}
