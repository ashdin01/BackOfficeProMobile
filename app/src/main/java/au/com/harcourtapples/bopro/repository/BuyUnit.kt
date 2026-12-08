package au.com.harcourtapples.bopro.repository

/**
 * What goods are bought as. Mirrors BackOfficePro's config BUY_UNITS / utils/buy_unit.py:
 * change both together. Dec measures have a set size.
 */
object BuyUnit {
    val ALL = listOf("Carton", "Box", "Tray", "Punnet", "Bag", "Bin", "Bunch", "Half-Dec", "Dec")

    fun fixedSize(name: String): Int? = when (name) {
        "Dec" -> 10
        "Half-Dec" -> 5
        else -> null
    }

    fun label(name: String): String = fixedSize(name)?.let { "$name ($it)" } ?: name

    fun plural(name: String, count: Double): String = when {
        count == 1.0 -> name
        name == "Box" || name == "Bunch" -> name + "es"
        else -> name + "s"
    }
}
