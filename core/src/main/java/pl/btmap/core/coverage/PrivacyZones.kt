package pl.btmap.core.coverage

import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.location.Geo
import java.io.File

/**
 * Places that must not show up in uploaded coverage: where a trip starts (the phone was idle or
 * the app just started), where it ends, and where the phone stays for [STAY_MS] (home, work).
 * Measurements within the chosen radius of such a place are dropped before upload, so the shared
 * map does not reveal where someone lives. Kept on the phone only, never sent.
 */
class PrivacyZones(private val file: File?) {
    data class Zone(val lat: Double, val lng: Double)
    private data class Fix(val lat: Double, val lng: Double, val at: Long)

    private val lock = Any()
    /** Least recently visited first. */
    private val zones = ArrayList<Zone>()
    /** Last known position; saved, so a trip that ended with the app being closed has its end protected too. */
    private var last: Fix? = null
    /** First fix of the current stay: the phone has been within [STAY_RADIUS_M] of it since. */
    private var stay: Fix? = null
    private var dirty = false

    init {
        runCatching { file?.takeIf { it.exists() }?.readText()?.let(::load) }
    }

    val count: Int get() = synchronized(lock) { zones.size }

    /** Follows the position. */
    fun onFix(lat: Double, lng: Double, timeMillis: Long): Unit = synchronized(lock) {
        val fix = Fix(lat, lng, timeMillis)
        val previous = last
        if (previous == null || timeMillis - previous.at > TRIP_GAP_MS) {
            // A pause without fixes (or the first start): the last trip ended there, a new one starts here.
            previous?.let { add(it.lat, it.lng) }
            add(lat, lng)
            stay = fix
        } else {
            val s = stay
            if (s == null || Geo.distanceMeters(s.lat, s.lng, lat, lng) > STAY_RADIUS_M) {
                stay = fix
            } else if (timeMillis - s.at >= STAY_MS) {
                // Where the phone is now, not where the stay began: that may be up to 150 m down the road.
                add(lat, lng)
                stay = fix
            }
        }
        last = fix
        dirty = true
    }

    /**
     * Call before anything is sent. A phone lying still often gets no fixes at all (Android reports
     * only movement, and there is no GPS indoors), so a stop is also recognised by the time passed.
     */
    fun settle(now: Long): Unit = synchronized(lock) {
        val at = last ?: return
        if (now - (stay ?: at).at >= STAY_MS) add(at.lat, at.lng)
    }

    /** Whether [lat],[lng] is within [radiusM] of a private place. */
    fun isPrivate(lat: Double, lng: Double, radiusM: Int): Boolean = touches(lat, lat, lng, lng, radiusM)

    /**
     * Whether any part of an area is within [radiusM] of a private place. The map shows whole
     * squares, so a measurement just outside the radius would still colour the square with the house.
     */
    fun touches(south: Double, north: Double, west: Double, east: Double, radiusM: Int): Boolean = synchronized(lock) {
        // MERGE_M: a place may be remembered under another one that far away.
        radiusM > 0 && zones.any {
            Geo.distanceMeters(it.lat, it.lng, it.lat.coerceIn(south, north), it.lng.coerceIn(west, east)) <= radiusM + MERGE_M
        }
    }

    /** Forgets all places; the one where the phone is now is added again with the next fix. */
    fun clear() {
        synchronized(lock) {
            zones.clear()
            last = null
            stay = null
            dirty = true
        }
        flush()
    }

    @Synchronized
    fun flush() {
        val f = file ?: return
        val text = synchronized(lock) {
            if (!dirty) return
            dirty = false
            JSONObject()
                .put("places", JSONArray().apply { zones.forEach { put(JSONArray().put(it.lat).put(it.lng)) } })
                .apply { last?.let { put("last", JSONArray().put(it.lat).put(it.lng).put(it.at)) } }
                .toString()
        }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    private fun add(lat: Double, lng: Double) {
        // The same place (home every morning) is kept once, and moved to the end so that it is never the one dropped.
        val known = zones.indexOfFirst { Geo.distanceMeters(it.lat, it.lng, lat, lng) <= MERGE_M }
        zones += if (known >= 0) zones.removeAt(known) else Zone(lat, lng)
        if (zones.size > MAX_ZONES) zones.removeAt(0)
        dirty = true
    }

    private fun load(text: String) {
        // Up to beta.22 the file was only the list of places.
        val json = if (text.trimStart().startsWith("[")) JSONObject().put("places", JSONArray(text)) else JSONObject(text)
        val places = json.getJSONArray("places")
        for (i in 0 until places.length()) places.getJSONArray(i).let { zones += Zone(it.getDouble(0), it.getDouble(1)) }
        last = json.optJSONArray("last")?.let { Fix(it.getDouble(0), it.getDouble(1), it.getLong(2)) }
        stay = last
    }

    companion object {
        /** No fix for this long ends a trip; the next fix starts one. */
        const val TRIP_GAP_MS = 10 * 60_000L
        /** Staying within [STAY_RADIUS_M] this long marks the place. */
        const val STAY_MS = 10 * 60_000L
        const val STAY_RADIUS_M = 150.0
        private const val MERGE_M = 30.0
        private const val MAX_ZONES = 500

        /** Radii offered in the settings; the default is the first. */
        val RADII = listOf(100, 200, 300)
        const val DEFAULT_RADIUS_M = 100
    }
}
