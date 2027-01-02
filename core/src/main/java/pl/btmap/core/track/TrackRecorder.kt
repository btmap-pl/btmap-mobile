package pl.btmap.core.track

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.LiveState
import pl.btmap.core.location.Geo
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Bands
import pl.btmap.core.radio.CellMath
import java.io.File

/** What another SIM of the phone measured at a point of the route. */
data class SimReading(
    val rat: Rat?, val dbm: Int?, val band: String?, val cell: String?, val rsrq: Int?, val snr: Int?, val plmn: String,
    /** Distance from the mast by timing advance, metres; helps to find stations missing from the database. */
    val taM: Int? = null,
    /** TAC of the serving cell, LAC in 2G and 3G. */
    val area: Int? = null,
    /** LTE bands were aggregated (4G+). Kept on the phone only. */
    val aggregated: Boolean = false,
) {
    /** "5G", "4G+", "4G", "3G" or "2G"; null without service. */
    val generation: String? get() = if (aggregated && rat == Rat.LTE) "4G+" else rat?.generation

    /** The serving cell, read back from [cell] ("RAT:cell id:PCI:channel"); null without service. */
    val identity: CellIdentity?
        get() {
            val rat = rat ?: return null
            val parts = cell?.split(':') ?: return null
            val network = Plmn.parse(plmn)
            val cid = parts.getOrNull(1)?.toLongOrNull()
            val channel = parts.getOrNull(3)?.toIntOrNull()
            val split = cid?.let {
                when (rat) {
                    Rat.LTE -> CellMath.splitEci(it)
                    Rat.NR -> CellMath.splitNci(it, network)
                    Rat.WCDMA -> CellMath.splitUmtsCi(it)
                    Rat.GSM -> null
                }
            }
            return CellIdentity(
                rat = rat, plmn = network, cid = cid, nodeId = split?.first, localCellId = split?.second, areaCode = area,
                physicalId = parts.getOrNull(2)?.toIntOrNull(), channel = channel,
                band = when (rat) { Rat.LTE -> Bands.lte(channel); Rat.NR -> Bands.nr(channel); Rat.WCDMA -> Bands.umts(channel); Rat.GSM -> Bands.gsm(channel) },
            )
        }
}

/** One point of a route: where the phone was and the signal of the data SIM's serving cell there. */
data class TrackPoint(
    val timeMillis: Long,
    val lat: Double,
    val lng: Double,
    val rat: Rat?,
    /** RSRP (LTE), SS-RSRP (NR), RSCP (UMTS) or RSSI (GSM); null with no service. */
    val dbm: Int?,
    /** Band label, e.g. "1800". */
    val band: String?,
    /** Serving cell of the data SIM (RAT, cell ID, PCI, channel), to mark where it changed. */
    val cell: String? = null,
    /** Quality of the serving cell in dB: RSRQ / SS-RSRQ and SNR / SS-SINR. */
    val rsrq: Int? = null,
    val snr: Int? = null,
    /** Network the phone was registered on, e.g. "26006". */
    val plmn: String? = null,
    /** The other SIMs, on their own networks, so one drive compares two operators. */
    val others: List<SimReading> = emptyList(),
    /** Distance of the data SIM from its mast by timing advance, metres. */
    val taM: Int? = null,
    /** TAC of the data SIM's serving cell, LAC in 2G and 3G. */
    val area: Int? = null,
    /** LTE bands of the data SIM were aggregated (4G+). */
    val aggregated: Boolean = false,
) {
    /** What every SIM measured here, the data SIM first. */
    val readings: List<SimReading> get() = listOf(SimReading(rat, dbm, band, cell, rsrq, snr, plmn.orEmpty(), taM, area, aggregated)) + others
}

/**
 * The routes the phone travelled, with the signal along the way, kept on the phone (see
 * [RouteUploader] for the user's choice to also send them to their account). A point
 * is added after moving [MIN_STEP_M] (or a minute standing), and at once whenever the data SIM's
 * serving cell changes, so every handover is on the route where it happened. A pause longer than
 * [TRIP_GAP_MS], or staying in one place that long, ends a trip (see [split]).
 */
class TrackRecorder(private val file: File) {
    private val lock = Any()
    private val points = ArrayList<TrackPoint>()
    private var dirty = false
    private val _version = MutableStateFlow(0)
    /** Bumped whenever points are added or removed, so a map can redraw at once. */
    val version: StateFlow<Int> = _version.asStateFlow()

    init {
        load()
    }

    /**
     * Adds the current position and signal if due. Returns true when the point marks a change of
     * the serving cell, so the caller can save it to disk straight away.
     */
    fun record(state: LiveState): Boolean {
        val fix = state.fix ?: return false
        if ((fix.accuracyMeters ?: Float.MAX_VALUE) > MAX_ACCURACY_M) return false
        val now = System.currentTimeMillis()
        if (now - fix.timeMillis > MAX_FIX_AGE_MS) return false
        val sim = state.snapshot.sims.firstOrNull { it.isDataSim } ?: state.snapshot.sims.firstOrNull() ?: return false
        val own = reading(sim)
        val others = state.snapshot.sims.filter { it !== sim && it.registeredPlmn != null && it.registeredPlmn != sim.registeredPlmn && it.primary != null }
        return add(
            TrackPoint(
                now, fix.lat, fix.lng, own.rat, own.dbm, own.band, own.cell, own.rsrq, own.snr,
                plmn = sim.registeredPlmn?.numeric, others = others.map(::reading), taM = own.taM, area = own.area, aggregated = own.aggregated,
            ),
        )
    }

    /** The serving cell of a SIM. */
    private fun reading(sim: SimState): SimReading {
        val cell = sim.primary
        val signal = cell?.signal
        val nr = cell?.rat == Rat.NR
        return SimReading(
            rat = cell?.rat,
            dbm = when (cell?.rat) {
                Rat.NR -> signal?.ssRsrp
                Rat.LTE -> signal?.rsrp
                Rat.WCDMA -> signal?.rscp
                Rat.GSM -> signal?.rssi
                null -> null
            },
            band = cell?.identity?.band?.label,
            cell = cell?.identity?.let { id -> "${id.rat}:${id.cid ?: ""}:${id.physicalId ?: ""}:${id.channel ?: ""}" },
            rsrq = if (nr) signal?.ssRsrq else signal?.rsrq,
            snr = if (nr) signal?.ssSinr else signal?.snr,
            plmn = sim.registeredPlmn?.numeric.orEmpty(),
            taM = cell?.taDistanceMeters,
            area = cell?.identity?.areaCode,
            aggregated = cell?.rat == Rat.LTE && sim.lteAggregated,
        )
    }

    /** Adds [point] if due (see the class); true when it marks a change of the serving cell. */
    fun add(point: TrackPoint): Boolean {
        val changed: Boolean
        synchronized(lock) {
            val last = points.lastOrNull()
            changed = last != null && point.cell != last.cell && point.timeMillis - last.timeMillis <= TRIP_GAP_MS
            if (last != null && !changed) {
                val moved = Geo.distanceMeters(last.lat, last.lng, point.lat, point.lng)
                val elapsed = point.timeMillis - last.timeMillis
                if (moved < MIN_STEP_M && elapsed < STILL_INTERVAL_MS) return false
                if (moved < 1.0 && elapsed < TRIP_GAP_MS) return false
            }
            points += point
            if (points.size > MAX_POINTS) points.subList(0, points.size - MAX_POINTS).clear()
            dirty = true
        }
        _version.value++
        return changed
    }

    /** Removes the trip that starts at [startMillis] and ends at [endMillis]. */
    fun deleteTrip(startMillis: Long, endMillis: Long) {
        synchronized(lock) {
            points.removeAll { it.timeMillis in startMillis..endMillis }
            dirty = true
        }
        flush()
        _version.value++
    }

    /** Trips, oldest first (see [split]); shorter than [minMeters] are left out (a few points of GPS drift at home). */
    fun trips(minMeters: Double = MIN_TRIP_M): List<List<TrackPoint>> =
        synchronized(lock) { split(points.toList()) }.filter { lengthMeters(it) >= minMeters }

    fun clear() {
        synchronized(lock) {
            points.clear()
            dirty = true
        }
        flush()
        _version.value++
    }

    @Synchronized
    fun flush() {
        val snapshot = synchronized(lock) {
            if (!dirty) return
            dirty = false
            points.toList()
        }
        val json = JSONArray()
        snapshot.forEach { p ->
            json.put(
                JSONArray().put(p.timeMillis).put(p.lat).put(p.lng).put(p.rat?.name ?: "")
                    .put(p.dbm ?: Int.MIN_VALUE).put(p.band ?: "").put(p.cell ?: "")
                    .put(p.rsrq ?: Int.MIN_VALUE).put(p.snr ?: Int.MIN_VALUE).put(p.plmn ?: "")
                    .putRest(p).putAggregated(p),
            )
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.toString())
        tmp.renameTo(file)
    }

    private fun load() {
        val text = runCatching { file.readText() }.getOrNull() ?: return
        runCatching {
            val json = JSONArray(text)
            for (i in 0 until json.length()) {
                val a = json.getJSONArray(i)
                // Older routes do not say whether bands were aggregated.
                val aggregated = a.optInt(AGGREGATED_AT)
                points += TrackPoint(
                    timeMillis = a.getLong(0), lat = a.getDouble(1), lng = a.getDouble(2),
                    rat = a.getString(3).takeIf { it.isNotEmpty() }?.let { runCatching { Rat.valueOf(it) }.getOrNull() },
                    dbm = a.getInt(4).takeIf { it != Int.MIN_VALUE },
                    band = a.getString(5).takeIf { it.isNotEmpty() },
                    cell = a.optString(6).takeIf { it.isNotEmpty() },
                    // Routes saved before beta.22 have no quality or network.
                    rsrq = a.optInt(7, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                    snr = a.optInt(8, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE },
                    plmn = a.optString(9).takeIf { it.isNotEmpty() },
                    others = a.optJSONArray(10)?.let { list -> (0 until list.length()).mapNotNull { k -> list.optJSONArray(k)?.let(::readingOf)?.copy(aggregated = aggregated shr (k + 1) and 1 == 1) } }.orEmpty(),
                    taM = if (a.isNull(11)) null else a.optInt(11),
                    // Routes saved before 2.1 have no TAC.
                    area = if (a.isNull(12)) null else a.optInt(12),
                    aggregated = aggregated and 1 == 1,
                )
            }
        }
    }

    companion object {
        /** RAT, dBm, band, cell, RSRQ, SNR, network, distance, TAC: the order the server uses too. What is missing at the end is left out. */
        internal fun SimReading.toJson(): JSONArray = JSONArray().put(rat?.name ?: JSONObject.NULL).put(dbm ?: JSONObject.NULL)
            .put(band ?: JSONObject.NULL).put(cell ?: JSONObject.NULL).put(rsrq ?: JSONObject.NULL).put(snr ?: JSONObject.NULL).put(plmn)
            .apply { if (taM != null || area != null) put(taM ?: JSONObject.NULL); area?.let { put(it) } }

        /** After the data SIM's reading: the other SIMs, then its distance from the mast and its TAC. */
        internal fun JSONArray.putRest(p: TrackPoint): JSONArray = apply {
            val rest = p.taM != null || p.area != null
            if (p.others.isNotEmpty()) put(JSONArray(p.others.map { it.toJson() })) else if (rest) put(JSONObject.NULL)
            if (rest) put(p.taM ?: JSONObject.NULL)
            p.area?.let { put(it) }
        }

        /** In the phone's own file only: one bit per SIM that had LTE bands aggregated, the data SIM first. */
        private fun JSONArray.putAggregated(p: TrackPoint): JSONArray = apply {
            val bits = p.readings.foldIndexed(0) { i, sum, r -> if (r.aggregated) sum or (1 shl i) else sum }
            if (bits == 0) return@apply
            while (length() < AGGREGATED_AT) put(JSONObject.NULL)
            put(bits)
        }
        private const val AGGREGATED_AT = 13

        private fun readingOf(a: JSONArray): SimReading? {
            fun text(i: Int) = if (a.isNull(i)) null else a.optString(i).takeIf { it.isNotEmpty() }
            fun number(i: Int) = if (a.isNull(i)) null else a.optInt(i)
            return SimReading(text(0)?.let { runCatching { Rat.valueOf(it) }.getOrNull() }, number(1), text(2), text(3), number(4), number(5), text(6) ?: return null, number(7), number(8))
        }

        const val MIN_STEP_M = 25.0
        const val STILL_INTERVAL_MS = 60_000L
        const val TRIP_GAP_MS = 10 * 60_000L
        /** Staying within this radius for [TRIP_GAP_MS] ends a trip (GPS drift indoors stays inside it). */
        const val STOP_RADIUS_M = 150.0
        /** Shorter trips are not listed: they are GPS drift, not a ride. */
        const val MIN_TRIP_M = 200.0
        const val MAX_ACCURACY_M = 50f
        const val MAX_FIX_AGE_MS = 20_000L
        const val MAX_POINTS = 60_000

        /**
         * Trips from the recorded points. A trip ends after a pause of [TRIP_GAP_MS] without points,
         * or when the phone stays within [STOP_RADIUS_M] for [TRIP_GAP_MS] (parked at home, GPS
         * drifting and cells switching still add points): it then ends where the stop began, the
         * points of the stop belong to no trip, and the next trip starts there once the phone leaves.
         */
        fun split(points: List<TrackPoint>): List<List<TrackPoint>> {
            val trips = mutableListOf<MutableList<TrackPoint>>()
            var last: TrackPoint? = null
            var stay: TrackPoint? = null // first point of the current stay
            var stayIndex = 0
            var stopped = false
            for (p in points) {
                val current = trips.lastOrNull()
                val previous = last
                last = p
                if (current == null || previous == null || p.timeMillis - previous.timeMillis > TRIP_GAP_MS) {
                    trips += mutableListOf(p)
                    stay = p; stayIndex = 0; stopped = false
                    continue
                }
                val anchor = stay!!
                if (Geo.distanceMeters(anchor.lat, anchor.lng, p.lat, p.lng) <= STOP_RADIUS_M) {
                    if (stopped) continue
                    if (p.timeMillis - anchor.timeMillis >= TRIP_GAP_MS) {
                        current.subList(stayIndex + 1, current.size).clear()
                        stopped = true
                    } else {
                        current += p
                    }
                } else if (stopped) {
                    trips += mutableListOf(anchor, p)
                    stay = p; stayIndex = 1; stopped = false
                } else {
                    current += p
                    stay = p; stayIndex = current.size - 1
                }
            }
            return trips.filter { it.size >= 2 }
        }

        /**
         * The point of [trip] nearest to a place touched on the map, and how far the route is from
         * there in metres. Measured to the line between points, which on a fast road are far apart.
         */
        fun nearest(trip: List<TrackPoint>, lat: Double, lng: Double): Pair<Int, Double>? {
            if (trip.isEmpty()) return null
            val perLat = 111_320.0
            val perLng = perLat * Math.cos(Math.toRadians(lat))
            fun x(i: Int) = (trip[i].lng - lng) * perLng
            fun y(i: Int) = (trip[i].lat - lat) * perLat
            var best = 0
            var bestD = Math.hypot(x(0), y(0))
            for (i in 1 until trip.size) {
                val dx = x(i) - x(i - 1)
                val dy = y(i) - y(i - 1)
                val length = dx * dx + dy * dy
                val t = if (length == 0.0) 0.0 else (-(x(i - 1) * dx + y(i - 1) * dy) / length).coerceIn(0.0, 1.0)
                val d = Math.hypot(x(i - 1) + t * dx, y(i - 1) + t * dy)
                if (d < bestD) { bestD = d; best = if (t < 0.5) i - 1 else i }
            }
            return best to bestD
        }

        /** Number of serving-cell changes along a trip. */
        fun cellChanges(trip: List<TrackPoint>): Int =
            trip.zipWithNext().count { (a, b) -> a.cell != null && b.cell != null && a.cell != b.cell }

        /** Average signal along a trip in dBm, over the points with service. */
        fun averageDbm(trip: List<TrackPoint>): Int? =
            trip.mapNotNull { it.dbm }.takeIf { it.isNotEmpty() }?.average()?.toInt()

        /** Length of a trip in metres. */
        fun lengthMeters(trip: List<TrackPoint>): Double =
            trip.zipWithNext { a, b -> Geo.distanceMeters(a.lat, a.lng, b.lat, b.lng).toDouble() }.sum()
    }
}
