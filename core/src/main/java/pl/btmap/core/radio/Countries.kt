package pl.btmap.core.radio

/**
 * Countries with BTMap station and coverage data, and which one a point lies in. Same boxes and
 * coarse borders as btmap.pl (shared/countries.ts): Poland, Romania and Ukraine overlap in their
 * boxes, so the shared borders (Bug, Romania's north, the Prut and the Danube) decide. Egypt's box
 * holds parts of its neighbours, so its borders with them are drawn as well.
 */
object Countries {
    enum class Country(val mcc: String) { PL("260"), RO("226"), UA("255"), EG("602") }

    private class Box(val south: Double, val north: Double, val west: Double, val east: Double)

    private val BOXES = linkedMapOf(
        Country.PL to Box(49.0, 55.0, 14.0, 24.5),
        Country.RO to Box(43.6, 48.3, 20.2, 29.8),
        Country.UA to Box(44.3, 52.4, 22.1, 40.3),
        Country.EG to Box(22.0, 31.7, 24.7, 36.9),
    )

    /** Poland–Ukraine border as (lat, lng). */
    private val PL_UA = listOf(49.08 to 22.57, 49.47 to 22.70, 49.81 to 22.96, 50.26 to 23.62, 50.58 to 24.05, 50.85 to 24.12, 51.17 to 23.85, 51.55 to 23.62)
    /** Romania's north border with Ukraine as (lng, lat). */
    private val RO_UA_NORTH = listOf(22.9 to 48.0, 24.2 to 47.95, 24.9 to 47.74, 25.4 to 47.85, 26.0 to 47.97, 26.63 to 48.26)
    /** The Prut as (lat, lng). */
    private val RO_PRUT = listOf(45.47 to 28.2, 46.0 to 28.12, 46.5 to 28.22, 46.9 to 28.05, 47.2 to 27.8, 47.5 to 27.45, 47.9 to 27.0, 48.26 to 26.63)
    /** The Danube's Chilia arm as (lng, lat). */
    private val RO_DANUBE = listOf(28.2 to 45.47, 28.35 to 45.33, 28.6 to 45.29, 28.83 to 45.32, 29.27 to 45.41, 29.6 to 45.38, 29.75 to 45.2)

    /** Egypt's border with Libya, from the desert to the sea at Sallum, as (lat, lng). */
    private val EG_WEST = listOf(29.24 to 25.0, 30.04 to 24.7, 30.66 to 24.95, 31.09 to 24.8, 31.57 to 25.13)
    /** The middle of the Red Sea and of the Gulf of Aqaba, then the land border from Taba to Rafah, as (lat, lng). */
    private val EG_EAST = listOf(
        22.0 to 37.4, 24.0 to 36.3, 26.0 to 35.2, 27.5 to 34.6, 28.0 to 34.5, 28.5 to 34.65, 29.0 to 34.78, 29.35 to 34.87, 29.49 to 34.905,
        31.22 to 34.27, 31.33 to 34.22, 31.7 to 34.0,
    )

    /** Second coordinate of a border line at [x], from points sorted by their first coordinate. */
    private fun along(points: List<Pair<Double, Double>>, x: Double): Double {
        if (x <= points.first().first) return points.first().second
        for (i in 1 until points.size) {
            val (xa, ya) = points[i - 1]
            val (xb, yb) = points[i]
            if (x <= xb) return ya + (x - xa) / (xb - xa) * (yb - ya)
        }
        return points.last().second
    }

    private fun insideBorders(c: Country, lat: Double, lng: Double): Boolean = when (c) {
        Country.PL -> !(lat < 51.6 && lng > along(PL_UA, lat))
        Country.RO -> when {
            lat > 45.47 && lng > along(RO_PRUT, lat) -> false
            lat <= 45.47 && lng > 28.2 && lat > along(RO_DANUBE, lng) -> false
            lng < 26.63 && lat > along(RO_UA_NORTH, lng) -> false
            else -> true
        }
        Country.UA -> true
        Country.EG -> lng >= along(EG_WEST, lat) && lng <= along(EG_EAST, lat)
    }

    fun at(lat: Double, lng: Double): Country? = BOXES.entries.firstOrNull { (c, b) ->
        lat in b.south..b.north && lng in b.west..b.east && insideBorders(c, lat, lng)
    }?.key

    /**
     * Whether a phone on a network of [mcc] can be at this place: its country's box with half a degree
     * around it, as btmap.pl checks measurements. Null for a country BTMap does not know.
     */
    fun fits(mcc: String?, lat: Double, lng: Double): Boolean? = byMcc(mcc)?.let(BOXES::getValue)?.let { b ->
        lat in b.south - EDGE..b.north + EDGE && lng in b.west - EDGE..b.east + EDGE
    }

    private const val EDGE = 0.5

    fun byMcc(mcc: String?): Country? = Country.entries.firstOrNull { it.mcc == mcc }
}
