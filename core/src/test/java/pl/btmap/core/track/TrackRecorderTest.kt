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
        val trip = r.trips().single()
        assertEquals(2, trip.size)
        assertEquals(1, TrackRecorder.cellChanges(trip))
    }

    @Test
    fun `a trip can be deleted and cells survive saving`() {
        val file = java.io.File.createTempFile("track", ".json").apply { delete(); deleteOnExit() }
        val r = TrackRecorder(file)
        val minute = 60_000L
        r.add(p(0, 52.0, "a")); r.add(p(minute, 52.001, "a")); r.add(p(30 * minute, 52.1, "b")); r.add(p(31 * minute, 52.101, "c"))
        r.flush()
        val loaded = TrackRecorder(file)
        assertEquals(2, loaded.trips().size)
        assertEquals("c", loaded.trips().last().last().cell)
        val first = loaded.trips().first()
        loaded.deleteTrip(first.first().timeMillis, first.last().timeMillis)
        assertEquals(1, TrackRecorder(file).trips().size)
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
    fun `trip length adds up the steps`() {
        val trip = listOf(p(0, 52.0), p(1, 52.001), p(2, 52.002))
        assertEquals(222.0, TrackRecorder.lengthMeters(trip), 3.0)
    }
}
