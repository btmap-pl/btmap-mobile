package pl.btmap.core.radio

import pl.btmap.core.model.Plmn

/** Operator known to BTMap; [btmapName] matches the operator names on btmap.pl. */
data class Operator(
    val plmn: Plmn,
    val btmapName: String,
    val displayName: String,
    /** Brand colour, ARGB. */
    val color: Long,
)

object Operators {

    private val KNOWN = listOf(
        Operator(Plmn("260", "01"), "Plus", "Plus", 0xFF13FB76),
        Operator(Plmn("260", "02"), "T-Mobile", "T-Mobile", 0xFFE20074),
        Operator(Plmn("260", "03"), "Orange", "Orange", 0xFFFF7900),
        Operator(Plmn("260", "06"), "Play", "Play", 0xFF6C43BF),
        Operator(Plmn("260", "11"), "Plus", "Nordisk / Plus", 0xFF13FB76),
        Operator(Plmn("260", "34"), "T-Mobile", "NetWorkS!", 0xFFE20074),
        Operator(Plmn("260", "98"), "Play", "Play (testowa)", 0xFF6C43BF),
        // Romania (MCC 226); names as on btmap.pl.
        Operator(Plmn("226", "01"), "Vodafone RO", "Vodafone", 0xFFE60000),
        Operator(Plmn("226", "03"), "Telekom RO", "Telekom", 0xFFE20074),
        Operator(Plmn("226", "05"), "Digi RO", "Digi", 0xFF1F6FD1),
        Operator(Plmn("226", "10"), "Orange RO", "Orange", 0xFFFF7900),
        // Ukraine (MCC 255).
        Operator(Plmn("255", "01"), "Vodafone UA", "Vodafone", 0xFFE60000),
        Operator(Plmn("255", "03"), "Kyivstar", "Kyivstar", 0xFF00A3E0),
        Operator(Plmn("255", "06"), "lifecell", "lifecell", 0xFFF5B800),
        // 3Mob: a virtual operator on Vodafone's network.
        Operator(Plmn("255", "07"), "Vodafone UA", "3Mob (Vodafone)", 0xFFE60000),
        // Egypt (MCC 602). Etisalat in its older green: the red of e& is Vodafone's on the map.
        Operator(Plmn("602", "01"), "Orange EG", "Orange", 0xFFFF7900),
        Operator(Plmn("602", "02"), "Vodafone EG", "Vodafone", 0xFFE60000),
        Operator(Plmn("602", "03"), "Etisalat EG", "Etisalat", 0xFF7AB800),
        Operator(Plmn("602", "04"), "WE", "WE", 0xFF8A4FD0),
    ).associateBy { it.plmn.numeric }

    /** Main networks of a country, in the order the coverage map lists them. */
    private val NETWORKS = mapOf(
        "260" to listOf("01", "02", "03", "06"),
        "226" to listOf("10", "01", "03", "05"),
        "255" to listOf("03", "01", "06"),
        "602" to listOf("02", "01", "03", "04"),
    )

    /** Main networks of the country with [mcc] (Poland when unknown). */
    fun networksOf(mcc: String?): List<Operator> =
        (NETWORKS[mcc] ?: NETWORKS.getValue("260")).mapNotNull { KNOWN["${mcc?.takeIf { NETWORKS.containsKey(it) } ?: "260"}$it"] }

    fun byPlmn(plmn: Plmn?): Operator? = plmn?.let { KNOWN[it.numeric] }

    /** Operator by its btmap.pl name ("Plus", "Orange RO"…), the main network when names repeat. */
    fun byName(btmapName: String?): Operator? =
        btmapName?.let { name -> KNOWN.values.firstOrNull { it.btmapName.equals(name, ignoreCase = true) } }

    fun isPolish(plmn: Plmn?): Boolean = plmn?.mcc == "260"

    fun displayName(plmn: Plmn?, alpha: String?): String =
        byPlmn(plmn)?.displayName ?: alpha?.takeIf { it.isNotBlank() } ?: plmn?.toString() ?: "?"
}
