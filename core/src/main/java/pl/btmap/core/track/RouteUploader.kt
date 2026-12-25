package pl.btmap.core.track

import org.json.JSONArray
import org.json.JSONObject
import pl.btmap.core.api.BtmapAccount
import pl.btmap.core.coverage.PrivacyZones
import pl.btmap.core.location.Geo
import pl.btmap.core.track.TrackRecorder.Companion.toJson
import java.io.File

/**
 * Sends finished routes to the user's own btmap.pl account, where only they can open them. Used
 * only when the user turned it on. The start and end of every route (the privacy radius around
 * them) and known private places are cut out first.
 */
class RouteUploader(
    private val file: File,
    private val track: TrackRecorder,
    private val privacy: PrivacyZones,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** End times of routes already sent: a route's end never changes, its start may be trimmed from the recorder. */
    private val sent = LinkedHashSet<Long>()

    init {
        runCatching { if (file.exists()) JSONArray(file.readText()).let { a -> for (i in 0 until a.length()) sent += a.getLong(i) } }
    }

    /** Finished routes recorded after [sinceMillis] that were not sent yet. */
    fun due(sinceMillis: Long): List<List<TrackPoint>> {
        val now = clock()
        return track.trips().filter { trip ->
            val end = trip.last().timeMillis
            trip.first().timeMillis >= sinceMillis && now - end >= FINISHED_MS && synchronized(sent) { end !in sent }
        }
    }

    /** Sends what is [due]; returns how many routes were sent. Throws when the server cannot be reached. */
    suspend fun upload(account: BtmapAccount, sinceMillis: Long, radiusM: Int): Int {
        if (!account.isSignedIn) return 0
        privacy.settle(clock())
        var count = 0
        for (trip in due(sinceMillis)) {
            val points = trim(trip, privacy, radiusM)
            // A short trip may lie within the privacy radius completely: nothing to send, but it is done.
            if (points.size >= 2) {
                points.chunked(MAX_POINTS).filter { it.size >= 2 }.forEach { account.uploadTrip(encode(it)) }
                count++
            }
            markSent(trip.last().timeMillis)
        }
        return count
    }

    private fun markSent(end: Long) {
        val text = synchronized(sent) {
            sent += end
            while (sent.size > MAX_SENT) sent.remove(sent.first())
            JSONArray(sent.toList()).toString()
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }

    companion object {
        /** A pause this long ends a trip ([TrackRecorder.TRIP_GAP_MS]); a little more, so it is surely over. */
        const val FINISHED_MS = TrackRecorder.TRIP_GAP_MS + 2 * 60_000L
        /** The server's limit of points in one route. */
        const val MAX_POINTS = 20_000
        private const val MAX_SENT = 5_000

        /** The route without its start, its end and private places, each within [radiusM]. */
        fun trim(trip: List<TrackPoint>, privacy: PrivacyZones, radiusM: Int): List<TrackPoint> {
            val first = trip.firstOrNull() ?: return emptyList()
            val last = trip.last()
            fun near(a: TrackPoint, b: TrackPoint) = Geo.distanceMeters(a.lat, a.lng, b.lat, b.lng) <= radiusM
            return trip.filterNot { near(it, first) || near(it, last) || privacy.isPrivate(it.lat, it.lng, radiusM) }
        }

        /** Points as compact arrays: time, place, RAT, dBm, band, cell, RSRQ, SNR, network, then the other SIMs. */
        fun encode(points: List<TrackPoint>): JSONObject = JSONObject().put(
            "trips",
            JSONArray().put(
                JSONObject().put(
                    "points",
                    JSONArray().apply {
                        points.forEach { p ->
                            put(
                                JSONArray().put(p.timeMillis).put(Math.round(p.lat * 1e5) / 1e5).put(Math.round(p.lng * 1e5) / 1e5)
                                    .put(p.rat?.name ?: JSONObject.NULL).put(p.dbm ?: JSONObject.NULL).put(p.band ?: JSONObject.NULL)
                                    .put(p.cell ?: JSONObject.NULL).put(p.rsrq ?: JSONObject.NULL).put(p.snr ?: JSONObject.NULL)
                                    .put(p.plmn ?: JSONObject.NULL)
                                    .apply { if (p.others.isNotEmpty()) put(JSONArray(p.others.map { it.toJson() })) },
                            )
                        }
                    },
                ),
            ),
        )
    }
}
