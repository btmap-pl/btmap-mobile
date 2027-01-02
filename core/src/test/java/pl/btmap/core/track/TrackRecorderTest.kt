package pl.btmap.core.track

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.btmap.core.model.Rat

class TrackRecorderTest {
    private fun p(t: Long, lat: Double, cell: String? = null) = TrackPoint(t, lat, 16.0, Rat.LTE, -90, "1800", cell)

    private fun recorder() = TrackRecorder(java.io.File.createTempFile("track", ".json").apply { delete(); deleteOnExit() })

    @Test
    fun `a new serving cell is recorded at once`() {
        val r = recorder()
        assertEquals(false, r.add(p(0, 52.0, "LTE:1:1:1")))
        // Same cell, 5 m and 2 s later: not due yet.
        assertEquals(false, r.add(p(2_000, 52.00005, "LTE:1:1:1")))
        // Another cell right away: recorded and reported as a change.
        assertEquals(true, r.add(p(3_000, 52.00006, "LTE:2:7:1")))
        val trip = r.trips(minMeters = 0.0).single()
        assertEquals(2, trip.size)
        assertEquals(1, TrackRecorder.cellChanges(trip))
    }

    @Test
    fun `a trip can be deleted and cells survive saving`() {
        val file = java.io.File.createTempFile("track", ".json").apply { delete(); deleteOnExit() }
        val r = TrackRecorder(file)
        val minute = 60_000L
        r.add(p(0, 52.0, "a")); r.add(p(minute, 52.003, "a")); r.add(p(30 * minute, 52.1, "b")); r.add(p(31 * minute, 52.103, "c"))
        r.flush()
        val loaded = TrackRecorder(file)
        assertEquals(2, loaded.trips().size)
        assertEquals("c", loaded.trips().last().last().cell)
        val first = loaded.trips().first()
        loaded.deleteTrip(first.first().timeMillis, first.last().timeMillis)
        assertEquals(1, TrackRecorder(file).trips().size)
    }

    @Test
    fun `aggregated bands survive saving and stay on the phone`() {
        val file = java.io.File.createTempFile("track", ".json").apply { delete(); deleteOnExit() }
        val minute = 60_000L
        fun other(aggregated: Boolean) = SimReading(Rat.LTE, -95, "1800", "LTE:1:2:1300", -11, 8, "26002", aggregated = aggregated)
        val saved = listOf(
            p(0, 52.0).copy(rat = Rat.LTE, aggregated = true),
            p(minute, 52.003).copy(rat = Rat.LTE, others = listOf(other(false), other(true)), taM = 400, area = 77),
            p(2 * minute, 52.006).copy(rat = Rat.LTE, area = 78),
        )
        TrackRecorder(file).apply { saved.forEach(::add); flush() }
        val read = TrackRecorder(file).trips().single()
        assertEquals(saved, read)
        assertEquals(listOf("4G+"), read[0].readings.map { it.generation })
        assertEquals(listOf("4G", "4G", "4G+"), read[1].readings.map { it.generation })
        // btmap.pl gets the same points as before.
        assertEquals(RouteUploader.encode(saved.map { q -> q.copy(aggregated = false, others = q.others.map { it.copy(aggregated = false) }) }).toString(), RouteUploader.encode(read).toString())
    }

    @Test
    fun `a long pause starts a new trip`() {
        val minute = 60_000L
        val points = listOf(p(0, 52.0), p(minute, 52.001), p(2 * minute, 52.002), p(30 * minute, 52.1), p(31 * minute, 52.101), p(90 * minute, 53.0))
        val trips = TrackRecorder.split(points)
        assertEquals(2, trips.size) // the lone last point is not a trip
        assertEquals(3, trips[0].size)
        assertEquals(2, trips[1].size)
    }

    @Test
    fun `staying in one place ends the trip even while points keep coming`() {
        val minute = 60_000L
        // Drive (~220 m per minute), then 30 minutes at home with GPS drifting ~40 m, then drive on.
        val drive = (0..5).map { p(it * minute, 52.0 + it * 0.002) }
        val home = (6..35).map { p(it * minute, 52.0105 + (if (it % 2 == 0) 0.0003 else -0.0003), cell = if (it % 3 == 0) "900" else "1800") }
        val again = (36..40).map { p(it * minute, 52.0105 + (it - 35) * 0.002) }
        val trips = TrackRecorder.split(drive + home + again)
        assertEquals(2, trips.size)
        // The first trip ends where the stop began, without the drifting points of the stop.
        assertEquals(5 * minute, trips[0].last().timeMillis)
        // The next trip starts from that place when the phone leaves.
        assertEquals(5 * minute, trips[1].first().timeMillis)
        assertEquals(36 * minute, trips[1][1].timeMillis)
    }

    @Test
    fun `a short stop does not end the trip`() {
        val minute = 60_000L
        val points = listOf(p(0, 52.0), p(minute, 52.002), p(4 * minute, 52.0021), p(8 * minute, 52.0022), p(9 * minute, 52.005))
        assertEquals(1, TrackRecorder.split(points).size)
    }

    @Test
    fun `trip length adds up the steps`() {
        val trip = listOf(p(0, 52.0), p(1, 52.001), p(2, 52.002))
        assertEquals(222.0, TrackRecorder.lengthMeters(trip), 3.0)
    }

    @Test
    fun `touching the route finds the nearest point, also between two far apart`() {
        fun at(lat: Double, t: Long) = TrackPoint(t, lat, 21.0, pl.btmap.core.model.Rat.LTE, -90, "1800")
        val trip = listOf(at(52.0, 0), at(52.01, 1), at(52.02, 2)) // ~1.1 km apart
        val (i, metres) = TrackRecorder.nearest(trip, 52.013, 21.0003)!!
        assertEquals(1, i)
        assertEquals(20.0, metres, 2.0) // to the line, not to the point 330 m away
        assertEquals(2, TrackRecorder.nearest(trip, 52.03, 21.0)!!.first)
        assertEquals(null, TrackRecorder.nearest(emptyList(), 52.0, 21.0))
    }

    @Test
    fun `the serving cell is read back from a route point`() {
        val p = TrackPoint(
            0, 52.0, 21.0, pl.btmap.core.model.Rat.LTE, -105, "900", "LTE:${281993L * 256 + 73}:167:3764", -12, 4, "26003",
            others = listOf(SimReading(pl.btmap.core.model.Rat.NR, -99, "3500", "NR::55:640704", -11, 9, "26006")),
        )
        val (own, other) = p.readings.map { it.identity!! }
        assertEquals("281993:73", own.nodeLabel)
        assertEquals(listOf(167, 3764, 8), listOf(own.physicalId, own.channel, own.band!!.number))
        assertEquals("26003", own.plmn!!.numeric)
        assertEquals(null, other.nodeLabel) // the 5G leg has no cell number
        assertEquals(listOf(55, 78), listOf(other.physicalId, other.band!!.number))
        assertEquals(null, TrackPoint(0, 52.0, 21.0, null, null, null).readings.single().identity)
    }
}
