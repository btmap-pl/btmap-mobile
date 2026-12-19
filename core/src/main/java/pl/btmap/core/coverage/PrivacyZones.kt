package pl.btmap.core.coverage

import org.json.JSONArray
import pl.btmap.core.location.Geo
import java.io.File

/**
 * Places that must not show up in uploaded coverage: where a trip starts (the phone was idle or
 * the app just started) and where the phone stays for [STAY_MS] (home, work). Measurements within
 * the chosen radius of such a place are dropped before upload, so the shared map does not reveal
 * where someone lives. Kept on the phone only, never sent.
 */
class PrivacyZones(private val file: File?) {
    data class Zone(val lat: Double, val lng: Double)

    private val lock = Any()
    private val zones = ArrayList<Zone>()
    private var lastFixAt: Long? = null
    /** First fix of the current stay: where the phone has been within [STAY_RADIUS_M] since. */
    private var stay: Triple<Double, Double, Long>? = null
    private var stayMarked = false

    init {
        runCatching { file?.takeIf { it.exists() }?.readText()?.let(::decode)?.let(zones::addAll) }
    }

    val count: Int get() = synchronized(lock) { zones.size }

    /** Follows the position; true when a new zone was added (worth saving). */
    fun onFix(lat: Double, lng: Double, timeMillis: Long): Boolean = synchronized(lock) {
        var added = false
        // A trip starts after a pause without fixes (or right after the app starts).
        val last = lastFixAt
        if (last == null || timeMillis - last > TRIP_GAP_MS) {
            added = add(lat, lng)
            stay = Triple(lat, lng, timeMillis)
            stayMarked = true
        } else {
            val s = stay
            if (s == null || Geo.distanceMeters(s.first, s.second, lat, lng) > STAY_RADIUS_M) {
                stay = Triple(lat, lng, timeMillis)
                stayMarked = false
            } else if (!stayMarked && timeMillis - s.third >= STAY_MS) {
                // Parked here long enough: the place where the stop began is private.
                added = add(s.first, s.second)
                stayMarked = true
            }
        }
        lastFixAt = maxOf(last ?: timeMillis, timeMillis)
        added
    }

    /** Whether [lat],[lng] is within [radiusM] of a private place. */
    fun isPrivate(lat: Double, lng: Double, radiusM: Int): Boolean = synchronized(lock) {
        radiusM > 0 && zones.any { Geo.distanceMeters(it.lat, it.lng, lat, lng) <= radiusM }
    }

    fun clear() {
        synchronized(lock) { zones.clear() }
        flush()
    }

    fun flush() {
        val f = file ?: return
        val text = synchronized(lock) { JSONArray().apply { zones.forEach { put(JSONArray().put(it.lat).put(it.lng)) } }.toString() }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(f)
    }

    private fun add(lat: Double, lng: Double): Boolean {
        // The same place (home every morning) is kept once.
        if (zones.any { Geo.distanceMeters(it.lat, it.lng, lat, lng) <= MERGE_M }) return false
        zones += Zone(lat, lng)
        if (zones.size > MAX_ZONES) zones.removeAt(0)
        return true
    }

    private fun decode(text: String): List<Zone> {
        val a = JSONArray(text)
        return (0 until a.length()).map { i -> a.getJSONArray(i).let { Zone(it.getDouble(0), it.getDouble(1)) } }
    }

    companion object {
        /** No fix for this long ends a trip; the next fix starts one. */
        const val TRIP_GAP_MS = 10 * 60_000L
        /** Staying within [STAY_RADIUS_M] this long marks the place. */
        const val STAY_MS = 10 * 60_000L
        const val STAY_RADIUS_M = 150.0
        private const val MERGE_M = 75.0
        private const val MAX_ZONES = 200

        /** Radii offered in the settings; the default is the first. */
        val RADII = listOf(100, 200, 300)
        const val DEFAULT_RADIUS_M = 100
    }
}
