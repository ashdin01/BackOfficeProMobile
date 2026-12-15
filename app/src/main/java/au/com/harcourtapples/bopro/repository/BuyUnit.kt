package au.com.harcourtapples.bopro.repository

/**
 * What goods are bought as. Mirrors BackOfficePro's config BUY_UNITS / utils/buy_unit.py:
 * change both together. Dec measures have a set size.
 */
object BuyUnit {
    val ALL = listOf("-", "Carton", "Each", "Box", "Crate", "Pack", "Tray", "Punnet", "Bag", "Bin", "Bunch", "Half-Dec", "Dec")

    fun fixedSize(name: String): Int? = when (name) {
        "Dec" -> 10
        "Half-Dec" -> 5
        else -> null
    }

    fun label(name: String): String = fixedSize(name)?.let { "$name ($it)" } ?: name

    /** The word for one of these in a sentence or field label: "-" has none. */
    fun word(name: String): String = if (name == "-") "pack" else name

    fun plural(name: String, count: Double): String = when {
        name == "-" -> ""
        count == 1.0 || name == "Each" -> name
        name == "Box" || name == "Bunch" -> name + "es"
        else -> name + "s"
    }
}
