package pl.btmap.core.stations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Rat
import pl.btmap.core.stations.StationLocator.Heard
import pl.btmap.core.stations.StationLocator.Place
import pl.btmap.core.track.SimReading
import pl.btmap.core.track.TrackPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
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
        assertEquals(
            listOf(Heard(52.1, 21.1, -90, 1, 624, 5), Heard(52.2, 21.2, -95, 21, null, 5), Heard(52.4, 21.4, -101, 2, 78, 5)),
            StationLocator.heard(points, id),
        )
        assertEquals(listOf(StationLocator.Elsewhere(52.3, 21.3, -99)), StationLocator.elsewhere(points, id))
    }

    @Test
    fun `not offered in Poland, where the UKE registry has the places`() {
        fun id(plmn: String) = TrackPoint(1, 50.4, 30.5, Rat.LTE, -90, "1800", "LTE:${24102 * 256L + 1}:5:1300", plmn = plmn).readings.first().identity
        assertTrue(StationLocator.canLocate(id("25503")))
        assertTrue(StationLocator.canLocate(id("22610")))
        for (plmn in listOf("26001", "26002", "26003", "26006")) assertFalse(StationLocator.canLocate(id(plmn)))
    }

    /** Three sectors at 30, 150 and 270 degrees: every place is served by the one that points to it best, on two bands. */
    private fun sectored(x0: Double, y0: Double, x1: Double, y1: Double, distance: Boolean = true): List<Heard> =
        drive(x0, y0, x1, y1, 50.0, distance).mapIndexed { i, h ->
            val bearing = (Math.toDegrees(atan2((h.lng - 21) * kx, (h.lat - 52) * m)) + 360) % 360
            val off = listOf(30, 150, 270).map { val d = abs(it - bearing) % 360; min(d, 360 - d) }
            val sector = off.indexOf(off.min())
            h.copy(dbm = (h.dbm - 12 * (off[sector] / 70) * (off[sector] / 70)).roundToInt(), cell = sector + 1 + if (i % 4 == 0) 10 else 0, pci = 100 + sector)
        }

    @Test
    fun `sectors come out of the directions their cells served in`() {
        val heard = { d: Boolean -> sectored(-1500.0, 400.0, 1500.0, 400.0, d) + sectored(600.0, -1500.0, 600.0, 1500.0, d) + sectored(-1200.0, -700.0, 1200.0, -700.0, d) }
        val e = StationLocator.estimate(heard(true))!!
        assertTrue("${away(e.place, 0.0, 0.0)}", away(e.place, 0.0, 0.0) < 150)
        assertEquals("${e.sectors}", 3, e.sectors.size)
        e.sectors.forEachIndexed { i, s ->
            assertTrue("${e.sectors}", abs(s.azimuth - listOf(30, 150, 270)[i]) <= 25)
            assertEquals(listOf(i + 1, i + 11), s.cells.sorted())
        }
        assertEquals(emptyList<StationLocator.Sector>(), StationLocator.estimate(heard(false))!!.sectors)
    }

    @Test
    fun `a few distances from different places are enough`() {
        fun d(x: Double, y: Double) = Heard(52 + y / m, 21 + x / kx, -95, 1, (floor(hypot(x, y) / 78.12) * 78.12).roundToInt())
        val four = listOf(d(-900.0, 300.0), d(700.0, 500.0), d(300.0, -1000.0), d(-200.0, 1200.0))
        val e = StationLocator.estimate(four)!!
        assertTrue("${away(e.place, 0.0, 0.0)} ${e.place.radiusM}", away(e.place, 0.0, 0.0) < 200 && away(e.place, 0.0, 0.0) <= e.place.radiusM)
        assertNull(StationLocator.estimate(four.take(2)))
    }

    @Test
    fun `places where another station served keep the estimate away from them`() {
        val road = drive(-1500.0, 700.0, 1500.0, 700.0, 60.0)
        val other = List(60) { StationLocator.Elsewhere(52 + (1100 + it / 12 * 300) / m, 21 + (-1500 + it % 12 * 270) / kx, -85) }
        val told = StationLocator.estimate(road, other)!!
        assertNull(told.other)
        assertTrue(away(told.place, 0.0, 0.0) < away(told.place, 0.0, 1400.0))
    }
}
