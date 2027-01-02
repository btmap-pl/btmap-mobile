package pl.btmap.core.track

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.coverage.PrivacyZones
import pl.btmap.core.location.Geo
import pl.btmap.core.model.Rat
import java.io.File

class RouteUploaderTest {
    /** A drive north: a point every ~111 m, 10 s apart. */
    private fun drive(from: Long, n: Int, lat: Double = 52.0) = (0 until n).map { i ->
        TrackPoint(from + i * 10_000L, lat + i * 0.001, 21.0, Rat.LTE, -90, "1800", "LTE:1:2:3", rsrq = -11, snr = 7, plmn = "26006")
    }

    private fun temp(name: String) = File.createTempFile(name, ".json").apply { delete(); deleteOnExit() }

    @Test
    fun `start, end and private places are cut out`() {
        val trip = drive(0, 30)
        val zones = PrivacyZones(null)
        zones.onFix(trip[15].lat, 21.0, 0) // a place that is private
        val sent = RouteUploader.trim(trip, zones, 300)
        listOf(trip.first(), trip.last(), trip[15]).forEach { place ->
            assertTrue(sent.all { Geo.distanceMeters(it.lat, it.lng, place.lat, place.lng) > 300 })
        }
        assertTrue(sent.size in 10..22)
        // A stroll around the block stays on the phone.
        assertTrue(RouteUploader.trim(drive(0, 4), zones, 300).isEmpty())
    }

    @Test
    fun `only finished routes recorded after turning it on are due`() {
        val track = TrackRecorder(temp("track"))
        val hour = 3_600_000L
        drive(hour, 20).forEach(track::add)
        drive(5 * hour, 20, 53.0).forEach(track::add)
        val end = 5 * hour + 19 * 10_000L
        var now = end + 60_000
        val uploader = RouteUploader(temp("sent"), track, PrivacyZones(null)) { now }
        assertEquals(listOf(hour), uploader.due(0).map { it.first().timeMillis }) // the second still goes on
        now = end + RouteUploader.FINISHED_MS
        assertEquals(2, uploader.due(0).size)
        assertEquals(listOf(5 * hour), uploader.due(4 * hour).map { it.first().timeMillis })
    }

    @Test
    fun `the second SIM is kept and sent with the point`() {
        val file = temp("track")
        val second = SimReading(Rat.NR, -88, "3500", "NR:5:6:7", null, 9, "26001")
        TrackRecorder(file).apply { drive(1_000, 20).forEach { add(it.copy(others = listOf(second))) }; flush() }
        val point = TrackRecorder(file).trips().single().first()
        assertEquals(listOf(second), point.others)
        val encoded = RouteUploader.encode(listOf(point)).getJSONArray("trips").getJSONObject(0).getJSONArray("points").getJSONArray(0)
        assertEquals("""[["NR",-88,"3500","NR:5:6:7",null,9,"26001"]]""", encoded.getJSONArray(10).toString())
    }

    @Test
    fun `distances by timing advance survive a restart and reach the server format`() {
        val file = temp("track")
        val second = SimReading(Rat.LTE, -88, "800", "LTE:5:6:7", null, 9, "26001", 390)
        TrackRecorder(file).apply { drive(1_000, 20).forEachIndexed { i, p -> add(if (i == 0) p.copy(taM = 624) else p.copy(others = listOf(second))) }; flush() }
        val (first, next) = TrackRecorder(file).trips().single()
        assertEquals(624, first.taM)
        assertEquals(624, first.readings.first().taM)
        assertEquals(null to listOf(second), next.taM to next.others)
        val encoded = RouteUploader.encode(listOf(first, next)).getJSONArray("trips").getJSONObject(0).getJSONArray("points")
        assertEquals("[null,624]", "[${encoded.getJSONArray(0).get(10)},${encoded.getJSONArray(0).get(11)}]")
        assertEquals(390, encoded.getJSONArray(1).getJSONArray(10).getJSONArray(0).getInt(7))
        assertEquals(11, encoded.getJSONArray(1).length())
    }

    @Test
    fun `the TAC of both SIMs survives a restart and reaches the server format`() {
        val file = temp("area")
        val second = SimReading(Rat.NR, -88, "3500", "NR:5:6:7", null, 9, "26001", area = 7_340_033)
        TrackRecorder(file).apply {
            drive(1_000, 20).forEachIndexed { i, p -> add(when (i) { 0 -> p.copy(area = 42501); 1 -> p.copy(taM = 624, area = 42501, others = listOf(second)); else -> p }) }
            flush()
        }
        val (own, both, none) = TrackRecorder(file).trips().single()
        assertEquals(listOf<Any?>(null, 42501, emptyList<SimReading>()), listOf(own.taM, own.area, own.others))
        assertEquals(listOf<Any?>(624, 42501, listOf(second)), listOf(both.taM, both.area, both.others))
        assertEquals(null, none.area)
        assertEquals(listOf(42501, 7_340_033), both.readings.map { it.identity?.areaCode })
        val sent = RouteUploader.encode(listOf(own, both, none)).getJSONArray("trips").getJSONObject(0).getJSONArray("points")
        assertEquals("[null,null,42501]", JSONArray((10..12).map { sent.getJSONArray(0).get(it) }).toString())
        assertEquals("[624,42501]", JSONArray((11..12).map { sent.getJSONArray(1).get(it) }).toString())
        assertEquals("[null,7340033]", JSONArray((7..8).map { sent.getJSONArray(1).getJSONArray(10).getJSONArray(0).get(it) }).toString())
        assertEquals("a point without them stays as short as before", 10, sent.getJSONArray(2).length())
    }

    @Test
    fun `quality and network survive a restart and reach the server format`() {
        val file = temp("track")
        TrackRecorder(file).apply { drive(1_000, 20).forEach(::add); flush() }
        val point = TrackRecorder(file).trips().single().first()
        assertEquals(emptyList<SimReading>(), point.others)
        assertEquals(Triple(-11, 7, "26006"), Triple(point.rsrq, point.snr, point.plmn))
        val encoded = RouteUploader.encode(listOf(point)).getJSONArray("trips").getJSONObject(0).getJSONArray("points").getJSONArray(0)
        assertEquals("""[1000,52,21,"LTE",-90,"1800","LTE:1:2:3",-11,7,"26006"]""", encoded.toString().replace(".0", ""))
    }
}
