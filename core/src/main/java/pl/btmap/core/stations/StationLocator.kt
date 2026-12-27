package pl.btmap.core.stations

import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Rat
import pl.btmap.core.track.TrackPoint
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Estimates where a station stands from the places its cells were heard at and how strongly: the
 * same calculation as on btmap.pl (shared/locate.ts), so both show the same circle.
 *
 * For every place on a grid the measurements are explained with a simple model: the signal of a
 * cell falls with the logarithm of the distance and is stronger to one side, where its antenna
 * points. How well that works gives each place a probability. The answer is a place with a radius,
 * never a bare point; from one straight road there are two places, one on each side of it.
 */
object StationLocator {
    /** [cell]: number of the cell within the station. [taM]: distance by timing advance, when known. */
    data class Heard(val lat: Double, val lng: Double, val dbm: Int, val cell: Int, val taM: Int? = null)

    /** The station, if it is at this place, is within [radiusM] about 8 times in 10. */
    data class Place(val lat: Double, val lng: Double, val radiusM: Int)

    /** [used]: measurements it rests on, after thinning; [withDistance]: how many of them had a timing advance. */
    data class Estimate(val place: Place, val other: Place?, val used: Int, val withDistance: Int)

    /** Whether the cell's number names its station, so that its place can be estimated. */
    fun canLocate(id: CellIdentity?): Boolean = id != null && (id.rat == Rat.LTE || id.rat == Rat.NR) && id.nodeId != null && id.plmn != null

    /** Where all the cells of the station of [id] were heard on [points]. */
    fun heard(points: List<TrackPoint>, id: CellIdentity): List<Heard> {
        val plmn = id.plmn?.numeric ?: return emptyList()
        val prefix = "${id.rat.name}:"
        return points.flatMap { p ->
            p.readings.mapNotNull { r ->
                if (r.plmn != plmn || r.dbm == null || r.cell?.startsWith(prefix) != true) return@mapNotNull null
                val cell = r.identity?.takeIf { it.nodeId == id.nodeId } ?: return@mapNotNull null
                Heard(p.lat, p.lng, r.dbm, cell.localCellId ?: 0, r.taM)
            }
        }
    }

    // See shared/locate.ts of btmap.pl for where these numbers come from.
    private const val THIN_M = 40.0
    private const val MAX_PLACES = 400
    private const val SIGMA = 8.0
    private const val INDEPENDENT = 0.35
    private const val LEVEL = -95.0
    private const val LEVEL_SD = 7.0
    private const val SLOPE = 3.0
    private const val SLOPE_SD = 0.5
    private const val PATTERN_SD = 6.0
    private const val TA_SD = 120.0
    private const val TA_WORST = 9.0
    private const val MIN_PLACES = 8
    private const val MIN_SPREAD_M = 150.0
    private const val TOO_WIDE_M = 4000.0
    private const val SHARE = 0.8
    private const val M = 111_195.0
    private const val N = 44

    private class Spot(val cell: Int, val x: Double, val y: Double, val v: Double, val ta: Double)
    private class Sum(val cell: Int) { var x = 0.0; var y = 0.0; var v = 0.0; var n = 0; var ta = 0.0; var tas = 0 }
    private class At(val x: Double, val y: Double, var p: Double)
    private class Patch(val x: Double, val y: Double, val radius: Double, val mass: Double)

    private fun square(m: Double) = Math.floor(m / THIN_M + 0.5).toInt()

    /** Null when there is too little to go by: few places, all of them close together, or a circle too wide to help. */
    fun estimate(heard: List<Heard>): Estimate? {
        if (heard.isEmpty()) return null
        val lat0 = heard.sumOf { it.lat } / heard.size
        val lng0 = heard.sumOf { it.lng } / heard.size
        val kx = M * cos(Math.toRadians(lat0))
        val squares = LinkedHashMap<Triple<Int, Int, Int>, Sum>()
        for (h in heard) {
            val x = (h.lng - lng0) * kx
            val y = (h.lat - lat0) * M
            val s = squares.getOrPut(Triple(h.cell, square(x), square(y))) { Sum(h.cell) }
            s.x += x; s.y += y; s.v += h.dbm; s.n++
            h.taM?.let { s.ta += it; s.tas++ }
        }
        val all = squares.values.map { Spot(it.cell, it.x / it.n, it.y / it.n, it.v / it.n, if (it.tas > 0) it.ta / it.tas else -1.0) }
        val every = max(1.0, all.size.toDouble() / MAX_PLACES)
        val spots = if (every > 1) List(MAX_PLACES) { all[(it * every).toInt()] } else all
        var west = spots.minOf { it.x }
        var east = spots.maxOf { it.x }
        var south = spots.minOf { it.y }
        var north = spots.maxOf { it.y }
        val spread = hypot(east - west, north - south)
        if (spots.distinctBy { square(it.x) to square(it.y) }.size < MIN_PLACES || spread < MIN_SPREAD_M) return null
        val cells = spots.groupBy { it.cell }.values.map { it.toTypedArray() }
        val margin = max(min(8000.0, max(3000.0, spread * 0.6)), spots.maxOf { min(20_000.0, it.ta + 500) })
        west -= margin; east += margin; south -= margin; north += margin

        var found = emptyList<Patch>()
        // Coarse first, then closer around what is likely.
        for (pass in 0 until 4) {
            val dx = (east - west) / N
            val dy = (north - south) / N
            val step = hypot(dx, dy) / 2
            val at = ArrayList<At>(N * N)
            for (j in 0 until N) for (i in 0 until N) {
                val x = west + (i + 0.5) * dx
                val y = south + (j + 0.5) * dy
                at += At(x, y, cells.sumOf { misfit(it, x, y) })
            }
            val low = at.minOf { it.p }
            at.forEach { it.p = exp(-(it.p - low) / 2) }
            val one = summarise(at, step)
            found = split(at, step) ?: listOf(one)
            val reach = one.radius * 1.6 + 2 * step
            if (reach * 2 > (east - west) * 0.8 && reach * 2 > (north - south) * 0.8) break
            west = max(west, one.x - reach); east = min(east, one.x + reach)
            south = max(south, one.y - reach); north = min(north, one.y + reach)
        }
        if (found[0].radius > TOO_WIDE_M) return null
        fun place(p: Patch) = Place(lat0 + p.y / M, lng0 + p.x / kx, (max(100.0, p.radius) / 10).roundToInt() * 10)
        return Estimate(place(found[0]), found.getOrNull(1)?.let(::place), spots.size, spots.count { it.ta >= 0 })
    }

    /** How badly the best model of one cell explains its measurements with the station at ([sx], [sy]). */
    private fun misfit(cell: Array<Spot>, sx: Double, sy: Double): Double {
        // Unknowns: level, slope around SLOPE, and the antenna's direction as two components.
        var a0 = 0.0; var a1 = 0.0; var a2 = 0.0; var a3 = 0.0; var a4 = 0.0
        var a5 = 0.0; var a6 = 0.0; var a7 = 0.0; var a8 = 0.0; var a9 = 0.0
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var yy = 0.0; var ring = 0.0
        for (s in cell) {
            val dx = s.x - sx
            val dy = s.y - sy
            val real = hypot(dx, dy)
            val d = max(40.0, real)
            val u = -10 * log10(d / 500)
            val ex = dx / d
            val ey = dy / d
            val v = s.v - SLOPE * u - LEVEL
            a0 += 1; a1 += u; a2 += ex; a3 += ey
            a4 += u * u; a5 += u * ex; a6 += u * ey
            a7 += ex * ex; a8 += ex * ey; a9 += ey * ey
            b0 += v; b1 += v * u; b2 += v * ex; b3 += v * ey; yy += v * v
            // Timing advance: a ring around each place; a reading far off is wrong, not more wrong the further it is.
            if (s.ta >= 0) { val off = (real - s.ta) / TA_SD; ring += min(TA_WORST, off * off) }
        }
        val w = INDEPENDENT / (SIGMA * SIGMA)
        val m = arrayOf(
            doubleArrayOf(a0 * w + 1 / (LEVEL_SD * LEVEL_SD), a1 * w, a2 * w, a3 * w, b0 * w),
            doubleArrayOf(a1 * w, a4 * w + 1 / (SLOPE_SD * SLOPE_SD), a5 * w, a6 * w, b1 * w),
            doubleArrayOf(a2 * w, a5 * w, a7 * w + 1 / (PATTERN_SD * PATTERN_SD), a8 * w, b2 * w),
            doubleArrayOf(a3 * w, a6 * w, a8 * w, a9 * w + 1 / (PATTERN_SD * PATTERN_SD), b3 * w),
        )
        var rest = yy * w
        var logDet = 0.0
        for (k in 0 until 4) {
            val p = m[k][k]
            logDet += ln(p)
            rest -= m[k][4] * m[k][4] / p
            for (r in k + 1 until 4) { val f = m[r][k] / p; for (q in k until 5) m[r][q] -= f * m[k][q] }
        }
        return rest + logDet + ring * INDEPENDENT
    }

    /** Mean of the likely places and the distance from it that holds [SHARE] of the probability. */
    private fun summarise(at: List<At>, step: Double): Patch {
        val mass = at.sumOf { it.p }
        val x = at.sumOf { it.p * it.x } / mass
        val y = at.sumOf { it.p * it.y } / mass
        var acc = 0.0
        for ((p, d) in at.map { it.p to hypot(it.x - x, it.y - y) }.sortedBy { it.second }) {
            acc += p
            if (acc >= SHARE * mass) return Patch(x, y, max(step, d), mass)
        }
        return Patch(x, y, step, mass)
    }

    /** The two places the probability gathers at, more likely first; null when it is one patch. */
    private fun split(at: List<At>, step: Double): List<Patch>? {
        val likely = at.filter { it.p > 0.01 }
        val first = likely.maxBy { it.p }
        val second = likely.maxBy { it.p * hypot(it.x - first.x, it.y - first.y) }
        var ax = first.x; var ay = first.y; var bx = second.x; var by = second.y
        var parts = emptyList<Patch>()
        repeat(8) {
            val (near, far) = likely.partition { hypot(it.x - ax, it.y - ay) <= hypot(it.x - bx, it.y - by) }
            if (near.isEmpty() || far.isEmpty()) return null
            parts = listOf(summarise(near, step), summarise(far, step))
            ax = parts[0].x; ay = parts[0].y; bx = parts[1].x; by = parts[1].y
        }
        val (p, q) = parts.sortedByDescending { it.mass }
        // Two places only when there is clear ground between them.
        return if (q.mass >= 0.2 * (p.mass + q.mass) && hypot(p.x - q.x, p.y - q.y) > 1.3 * (p.radius + q.radius)) listOf(p, q) else null
    }
}
