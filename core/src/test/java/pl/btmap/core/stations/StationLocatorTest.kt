package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Rat
import pl.btmap.core.stations.StationLocator.Heard
import pl.btmap.core.stations.StationLocator.Place
import pl.btmap.core.track.SimReading
import pl.btmap.core.track.TrackPoint
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** The same cases as tests/locate.test.ts of btmap.pl. */
class StationLocatorTest {
    private val m = 111_195.0
    private val kx = m * Math.cos(Math.toRadians(52.0))

    private fun away(p: Place, x: Double, y: Double) = hypot((p.lng - 21) * kx - x, (p.lat - 52) * m - y)

    /** A mast at (0, 0) heard along a line, 3 dB of repeatable noise. */
    private fun drive(x0: Double, y0: Double, x1: Double, y1: Double, step: Double, distance: Boolean = false): List<Heard> {
        val length = hypot(x1 - x0, y1 - y0)
        return generateSequence(0.0) { it + step }.takeWhile { it <= length }.map { s ->
            val x = x0 + (x1 - x0) * s / length
            val y = y0 + (y1 - y0) * s / length
            val d = hypot(x, y)
            Heard(52 + y / m, 21 + x / kx, (-95 - 30 * log10(max(40.0, d) / 500) + 3 * sin(s)).roundToInt(), 1, if (distance) ((d / 78.12).roundToInt() * 78.12).roundToInt() else null)
        }.toList()
    }

    private fun roads(distance: Boolean) = drive(-1500.0, 400.0, 1500.0, 400.0, 60.0, distance) + drive(600.0, -1500.0, 600.0, 1500.0, 60.0, distance)

    @Test
    fun `a station heard from two roads is inside the circle, timing advance makes it smaller`() {
        val without = StationLocator.estimate(roads(false))!!
        val with = StationLocator.estimate(roads(true))!!
        assertTrue("${away(without.place, 0.0, 0.0)}", away(without.place, 0.0, 0.0) < 400)
        assertTrue(away(without.place, 0.0, 0.0) <= without.place.radiusM)
        assertTrue("${away(with.place, 0.0, 0.0)}", away(with.place, 0.0, 0.0) < 120)
        assertTrue(with.place.radiusM < without.place.radiusM)
        assertEquals(0, without.withDistance)
    }

    @Test
    fun `one straight road leaves a place on each side of it`() {
        val e = StationLocator.estimate(drive(-1500.0, 700.0, 1500.0, 700.0, 60.0, true))!!
        assertNotNull(e.other)
        val both = listOf(e.place, e.other!!)
        assertTrue(both.minOf { away(it, 0.0, 0.0) } < 200)
        assertTrue(both.minOf { away(it, 0.0, 1400.0) } < 200)
    }

    @Test
    fun `no estimate from a parked phone or a few places`() {
        assertNull(StationLocator.estimate(emptyList()))
        assertNull(StationLocator.estimate(List(200) { Heard(52.0, 21.0073, -90, 1) }))
        assertNull(StationLocator.estimate(drive(400.0, 0.0, 800.0, 0.0, 100.0)))
    }

    @Test
    fun `measurements are taken from every SIM on the same network and station`() {
        fun eci(enb: Int, cell: Int) = "LTE:${enb * 256L + cell}:5:1300"
        val point = TrackPoint(1, 52.1, 21.1, Rat.LTE, -90, "1800", eci(24102, 1), plmn = "26001", taM = 624)
        val points = listOf(
            point,
            TrackPoint(2, 52.2, 21.2, Rat.LTE, -95, "1800", eci(24102, 21), plmn = "26001", others = listOf(SimReading(Rat.LTE, -80, "1800", eci(24102, 1), null, null, "26002"))),
            TrackPoint(3, 52.3, 21.3, Rat.LTE, -99, "1800", eci(24103, 1), plmn = "26001"),
            TrackPoint(4, 52.4, 21.4, Rat.GSM, -70, "900", "GSM:24102:5:20", plmn = "26002", others = listOf(SimReading(Rat.LTE, -101, "1800", eci(24102, 2), null, null, "26001", 78))),
        )
        val id = point.readings.first().identity!!
        assertTrue(StationLocator.canLocate(id))
        assertEquals(
            listOf(Heard(52.1, 21.1, -90, 1, 624), Heard(52.2, 21.2, -95, 21), Heard(52.4, 21.4, -101, 2, 78)),
            StationLocator.heard(points, id),
        )
    }
}
