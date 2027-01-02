package pl.btmap.core.api

import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Bands

/** A station as btmap.pl shows it: one operator's site from the UKE registry or the community. */
data class BtmapTower(
    val id: String,
    val stationId: String?,
    val address: String,
    val province: String?,
    val lat: Double,
    val lng: Double,
    /** "BTMAP" (added by the community) or "UKE" (the registry). */
    val source: String,
    val operators: List<TowerOperator>,
    val heightM: Double?,
    val mastType: String?,
    val owner: String?,
    val notes: String?,
    val createdAt: String?,
    val azimuths: List<Int>,
    val isNew: Boolean,
    val nodeLinks: List<TowerNodeLink>,
) {
    val isCommunity: Boolean get() = source == "BTMAP"
    val mainOperator: TowerOperator? get() = operators.firstOrNull()

    companion object {
        fun parse(o: JSONObject): BtmapTower = BtmapTower(
            id = o.getString("id"),
            stationId = o.str("stationId"),
            address = o.optString("address"),
            province = o.str("province"),
            lat = o.optDouble("lat"),
            lng = o.optDouble("lng"),
            source = o.str("source") ?: "BTMAP",
            operators = o.optJSONArray("operators").objects().map(TowerOperator::parse),
            heightM = o.optDouble("height").takeIf { !it.isNaN() && it > 0 },
            mastType = o.str("mastType")?.takeIf { it != "Nieznany" },
            owner = o.str("owner")?.takeIf { it != "Nieznany" },
            notes = o.str("notes"),
            createdAt = o.str("createdAt"),
            azimuths = o.optJSONArray("azimuths").ints(),
            isNew = o.optBoolean("isNew"),
            nodeLinks = o.optJSONArray("nodeLinks").objects().map {
                TowerNodeLink(it.optString("operator"), it.optString("tech"), it.optLong("nodeId"))
            },
        )
    }
}

data class TowerOperator(val name: String, val color: Long?, val stationIds: List<String>, val bands: List<TowerBand>) {
    companion object {
        fun parse(o: JSONObject) = TowerOperator(
            name = o.optString("name"),
            color = o.str("color")?.removePrefix("#")?.toLongOrNull(16)?.let { 0xFF000000 or it },
            stationIds = o.optJSONArray("stationIds").strings(),
            bands = o.optJSONArray("bands").objects().map(TowerBand::parse),
        )
    }
}

/** One permit or registry entry: technology, band (MHz) and the cell data the community added. */
data class TowerBand(
    val tech: String,
    val band: String,
    val status: String?,
    val permit: String?,
    val entryDate: String?,
    val isNew: Boolean,
    val mode: String?,
    val nodeId: Long?,
    val cellId: Long?,
    val pci: Int?,
    val earfcn: Int?,
    val azimuth: Int?,
) {
    /** The frequency alone: UKE has "1800", btmap.pl stores "1800 (b3)" or "2600 TDD (b41)", this app "b41" or "GSM900". */
    val mhz: String get() = Regex("^(?:GSM)?(\\d+)").find(band)?.groupValues?.get(1)
        ?: code?.let { MHZ[it.drop(1).toInt()] }?.toString() ?: band

    /** The 3GPP band written in the label, "b41" or "n78"; null for a UKE entry, which has the frequency only. */
    val code: String? get() = Regex("(?:^|\\()([bn]\\d+)", RegexOption.IGNORE_CASE).find(band)?.groupValues?.get(1)?.lowercase()

    /** The band the way people write it, "B3" or "n78"; null in 3G and 2G, and when the band is not known. */
    val sign: String? get() {
        val rat = when (tech) { "LTE" -> Rat.LTE; "5G" -> Rat.NR; else -> return null }
        return code?.drop(1)?.let { (if (rat == Rat.NR) "n" else "B") + it } ?: Bands.sign(rat, mhz.toIntOrNull(), earfcn)
    }

    companion object {
        /** Band number → the frequency it is known by; the same for LTE, 5G and 3G. */
        private val MHZ = mapOf(
            1 to 2100, 3 to 1800, 7 to 2600, 8 to 900, 20 to 800, 28 to 700, 31 to 450, 38 to 2600, 40 to 2300, 41 to 2600, 78 to 3500, 87 to 420,
        )

        fun parse(o: JSONObject) = TowerBand(
            tech = o.optString("tech").let { if (it == "NR") "5G" else it },
            band = o.optString("band"),
            status = o.str("status"),
            permit = o.str("permit"),
            entryDate = o.str("entryDate"),
            isNew = o.optBoolean("isNew"),
            mode = o.str("mode"),
            nodeId = o.long("nodeId"),
            cellId = o.long("cellId"),
            pci = o.long("pci")?.toInt(),
            earfcn = o.long("earfcn")?.toInt(),
            azimuth = o.long("azimuth")?.toInt(),
        )
    }
}

data class TowerNodeLink(val operator: String, val tech: String, val nodeId: Long)

private fun JSONObject.str(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "null" }

private fun JSONObject.long(key: String): Long? =
    if (!has(key) || isNull(key)) null else optLong(key, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

private fun JSONArray?.ints(): List<Int> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { i -> optDouble(i).takeIf { !it.isNaN() }?.toInt() }
