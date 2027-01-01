package pl.btmap.core.coverage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.LiveState
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.NetworkMode
import pl.btmap.core.model.Rat
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.floor

/** One coverage measurement as the BTMap server expects it. */
data class CoverageSample(
    val lat: Double,
    val lng: Double,
    val mcc: String,
    val mnc: String,
    val tech: String,
    val band: String,
    val rsrp: Int,
    /** When it was measured; samples are held back for a while (see [CoverageRecorder.upload]). */
    val timeMillis: Long = 0,
    /** The phone had LTE bands aggregated (4G+). */
    val aggregated: Boolean = false,
    /** A good GPS position, not one worked out between two of them: the map may draw its line through it. */
    val exact: Boolean = false,
)

/**
 * Builds the crowdsourced coverage map: for every band the phone is connected on (PCell, carrier
 * aggregation SCells, the 5G leg), a measurement with the position is queued and later uploaded
 * in batches. Nothing identifies the phone; the same band in the same ~100 m grid cell is recorded
 * at most once per [REPEAT_MS], which keeps the queue small and stops a parked phone from
 * dominating a cell.
 */
class CoverageRecorder(private val file: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val lock = Any()

    /** Trip starts and stops: measurements near them are never uploaded. */
    val privacy = PrivacyZones(File(file.parentFile, "coverage-private-places.json"))

    /** Radius around private places, in metres (100–300). */
    @Volatile var privacyRadiusM: Int = PrivacyZones.DEFAULT_RADIUS_M

    /** The user agreed that the server remembers where in its square a measurement was, to about 10 m. */
    @Volatile var exactPlaces: Boolean = false
    private val queue = ArrayList<CoverageSample>()
    private val lastRecorded = HashMap<String, Long>()

    /** Last accepted measurement per network + band, to bridge short gaps along a route. */
    private data class Last(val lat: Double, val lng: Double, val atMillis: Long, val dbm: Int)
    private val lastByLayer = HashMap<String, Last>()

    init {
        runCatching { if (file.exists()) queue += decode(file.readText()) }
    }

    /** Measurements btmap.pl did not take in the last upload that had any; they are gone, so the user is told. */
    @Volatile var refused: Int = 0
        private set

    val pending: Int get() = synchronized(lock) { queue.size }

    /**
     * Follows the phone to know its private places. Runs even when coverage is not recorded:
     * uploaded routes avoid the same places.
     */
    fun follow(fix: GeoFix) {
        if ((fix.accuracyMeters ?: Float.MAX_VALUE) > MAX_ACCURACY_M) return
        val now = clock()
        if (now - fix.timeMillis <= MAX_FIX_AGE_MS) privacy.onFix(fix.lat, fix.lng, now)
    }

    /** The whole ~100 m square of a measurement counts, as that is what the map shows. */
    private fun isPrivate(lat: Double, lng: Double): Boolean {
        val south = floor(lat / GRID_LAT) * GRID_LAT
        val west = floor(lng / GRID_LNG) * GRID_LNG
        return privacy.touches(south, south + GRID_LAT, west, west + GRID_LNG, privacyRadiusM)
    }

    /** Adds the bands of [state] at its position. Skips imprecise or stale fixes. */
    fun record(state: LiveState) {
        val fix = state.fix ?: return
        if ((fix.accuracyMeters ?: Float.MAX_VALUE) > MAX_ACCURACY_M) return
        val now = clock()
        if (now - fix.timeMillis > MAX_FIX_AGE_MS) return
        follow(fix)
        val added = mutableListOf<CoverageSample>()
        for (sim in state.snapshot.sims) {
            val plmn = sim.registeredPlmn ?: continue
            if (sim.isRoaming) continue
            // What the Live screen calls 4G+, also when Android names it without listing the bands.
            val lteAggregated = sim.mode == NetworkMode.LTE_CA || sim.carriers.count { it.rat == Rat.LTE } > 1
            for (carrier in sim.carriers) {
                val band = carrier.band ?: continue
                val cell = carrier.cell ?: continue
                // Only fresh measurements: an SCell value older than a few seconds is not "here".
                if ((carrier.signalAgeMs ?: 0) > MAX_SIGNAL_AGE_MS) continue
                val dbm = when (carrier.rat) {
                    Rat.NR -> cell.signal.ssRsrp
                    Rat.LTE -> cell.signal.rsrp
                    Rat.WCDMA -> cell.signal.rscp
                    Rat.GSM -> cell.signal.rssi
                } ?: continue
                val tech = when (carrier.rat) { Rat.NR -> "5G"; Rat.LTE -> "LTE"; Rat.WCDMA -> "UMTS"; Rat.GSM -> "GSM" }
                val layer = "${plmn.numeric}:$tech:${band.label}"
                val ca = lteAggregated && carrier.rat == Rat.LTE
                // A moment of poor GPS or a stale reading leaves holes in a drive; when the same
                // band was measured a short way back, the squares in between get the readings
                // interpolated along the straight line.
                val points = mutableListOf(Triple(fix.lat, fix.lng, dbm))
                lastByLayer[layer]?.let { prev ->
                    if (now - prev.atMillis > MAX_GAP_MS) return@let
                    val dist = Geo.distanceMeters(prev.lat, prev.lng, fix.lat, fix.lng)
                    if (dist <= GAP_STEP_M || dist > MAX_GAP_M) return@let
                    val steps = (dist / GAP_STEP_M).toInt().coerceAtLeast(2)
                    for (k in 1 until steps) {
                        val f = k.toDouble() / steps
                        points += Triple(
                            prev.lat + (fix.lat - prev.lat) * f,
                            prev.lng + (fix.lng - prev.lng) * f,
                            Math.round(prev.dbm + (dbm - prev.dbm) * f).toInt(),
                        )
                    }
                }
                lastByLayer[layer] = Last(fix.lat, fix.lng, now, dbm)
                for ((i, point) in points.withIndex()) {
                    val (lat, lng, value) = point
                    val exact = i == 0 && (fix.accuracyMeters ?: Float.MAX_VALUE) <= EXACT_ACCURACY_M
                    val key = "${floor(lat / GRID_LAT).toLong()}:${floor(lng / GRID_LNG).toLong()}:$layer${if (ca) "+" else ""}"
                    if (now - (lastRecorded[key] ?: 0) < REPEAT_MS) continue
                    lastRecorded[key] = now
                    // Near the start of this trip: never recorded at all.
                    if (isPrivate(lat, lng)) continue
                    added += CoverageSample(lat, lng, plmn.mcc, plmn.mnc, tech, band.label, value, now, ca, exact)
                }
            }
        }
        if (added.isEmpty()) return
        synchronized(lock) {
            queue += added
            if (queue.size > MAX_QUEUE) queue.subList(0, queue.size - MAX_QUEUE).clear()
            if (lastRecorded.size > 20_000) lastRecorded.entries.removeIf { now - it.value > REPEAT_MS }
        }
    }

    /** Saves the queue so measurements survive the app being killed. */
    fun flush() {
        privacy.flush()
        val text = synchronized(lock) { encode(queue, forDisk = true).toString() }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }

    /**
     * Measurements that may leave the phone: older than [HOLD_MS], so a stop at the end of a trip
     * is known before what was measured on the way in is sent, and not near a private place.
     * Those near one are dropped for good.
     */
    private fun ready(): List<CoverageSample> = synchronized(lock) {
        val now = clock()
        privacy.settle(now)
        queue.removeAll { isPrivate(it.lat, it.lng) }
        queue.filter { now - it.timeMillis >= HOLD_MS }
    }

    /** Measurements that will be sent once they are old enough (see [ready]). */
    val held: Int get() = synchronized(lock) { queue.count { clock() - it.timeMillis < HOLD_MS } }

    /**
     * Uploads queued measurements to [apiBase] in batches of 500. Returns how many were sent;
     * on an error the rest stays queued for the next attempt. Anonymous, unless [session] is given:
     * then the server adds the number of measurements (nothing else) to that account's ranking.
     */
    suspend fun upload(apiBase: String, session: String? = null): Int = withContext(Dispatchers.IO) {
        var sent = 0
        val eligible = ready()
        var offset = 0
        var turnedDown = 0
        while (true) {
            val batch = eligible.drop(offset).take(BATCH)
            if (batch.isEmpty()) break
            val conn = (URL(apiBase.trimEnd('/') + "/api/coverage").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "BTMap-Mobile")
                session?.let { setRequestProperty("Cookie", "btmap_session=$it") }
            }
            try {
                conn.outputStream.use { it.write(JSONObject().put("samples", encode(batch)).toString().toByteArray()) }
                val code = conn.responseCode
                if (code !in 200..299) break
                turnedDown += refusedIn(conn.inputStream.bufferedReader().use { it.readText() }, batch.size)
            } catch (e: Exception) {
                break
            } finally {
                conn.disconnect()
            }
            synchronized(lock) { queue.removeAll(batch.toSet()) }
            offset += batch.size
            sent += batch.size
        }
        if (sent > 0) {
            refused = turnedDown
            runCatching { flush() }
        }
        sent
    }

    fun clear() {
        synchronized(lock) { queue.clear() }
        runCatching { flush() }
    }

    /** The time stays on the phone ([forDisk]); the server gets no timestamps, and [CoverageSample.exact] only with the user's consent. */
    internal fun encode(list: List<CoverageSample>, forDisk: Boolean = false) = JSONArray().apply {
        list.forEach {
            put(
                JSONObject().put("lat", Math.round(it.lat * 1e5) / 1e5).put("lng", Math.round(it.lng * 1e5) / 1e5)
                    .put("mcc", it.mcc).put("mnc", it.mnc).put("tech", it.tech).put("band", it.band).put("rsrp", it.rsrp)
                    .apply { if (it.aggregated) put("ca", true) }
                    .apply { if (it.exact && (forDisk || exactPlaces)) put("exact", true) }
                    .apply { if (forDisk) put("t", it.timeMillis) },
            )
        }
    }

    private fun decode(text: String): List<CoverageSample> {
        val a = JSONArray(text)
        // Queued before times were kept: held like new ones, so the privacy zones apply to them too.
        val loadedAt = clock()
        return (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                CoverageSample(o.getDouble("lat"), o.getDouble("lng"), o.getString("mcc"), o.getString("mnc"), o.getString("tech"), o.getString("band"), o.getInt("rsrp"), o.optLong("t", loadedAt), o.optBoolean("ca"), o.optBoolean("exact"))
            }.getOrNull()
        }
    }

    companion object {
        /** How many of [sent] measurements the server's answer says it did not take. */
        fun refusedIn(answer: String, sent: Int): Int =
            runCatching { (sent - JSONObject(answer).getInt("accepted")).coerceIn(0, sent) }.getOrDefault(0)

        /** Same grid as the server (~100 m). */
        const val GRID_LAT = 0.001
        const val GRID_LNG = 0.0016
        private const val MAX_ACCURACY_M = 50f
        private const val EXACT_ACCURACY_M = 15f
        private const val MAX_FIX_AGE_MS = 15_000L
        private const val MAX_SIGNAL_AGE_MS = 8_000L
        private const val REPEAT_MS = 10 * 60_000L
        /** Gaps up to this long (distance and time) are bridged; spacing of the bridging points. */
        private const val MAX_GAP_M = 800
        private const val MAX_GAP_MS = 90_000L
        private const val GAP_STEP_M = 50
        private const val MAX_QUEUE = 20_000
        private const val BATCH = 500
        /** Held back this long, a bit more than [PrivacyZones.STAY_MS], so a stop is recognised first. */
        const val HOLD_MS = 15 * 60_000L
    }
}
