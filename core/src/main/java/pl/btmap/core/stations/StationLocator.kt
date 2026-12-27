package pl.btmap.core.stations

import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Rat
import pl.btmap.core.track.SimReading
import pl.btmap.core.track.TrackPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Estimates where a station stands and where its sectors point, from the places its cells were heard
 * at: the same calculation as on btmap.pl (shared/locate.ts), so both show the same.
 *
 * For every place on a grid the measurements are explained with a simple model: timing advance is a
 * ring around each of them, the signal of a cell falls with the logarithm of the distance and is
 * stronger to one side, and where the phone used another station this one was probably weaker. How
 * well that works gives each place a probability. The answer is a place with a radius, never a bare
 * point; from one straight road there are two places, one on each side of it. Once the place is
 * known well, the directions in which each cell served tell where its antenna points.
 */
object StationLocator {
    /**
     * [cell]: number of the cell within the station; cells with the same [pci] are the bands of one
     * sector. [taM]: distance by timing advance, when known.
     */
    data class Heard(val lat: Double, val lng: Double, val dbm: Int, val cell: Int, val taM: Int? = null, val pci: Int? = null)

    /** A place where the phone used another station of the same network. */
    data class Elsewhere(val lat: Double, val lng: Double, val dbm: Int)

    /** The station, if it is at this place, is within [radiusM] about 8 times in 10. */
    data class Place(val lat: Double, val lng: Double, val radiusM: Int)

    /** The real direction is within [within] degrees of [azimuth] about 7 times in 10. */
    data class Sector(val azimuth: Int, val within: Int, val cells: List<Int>)

    /**
     * [used]: measurements it rests on, after thinning; [withDistance]: how many of them had a timing
     * advance. [sectors] is empty while the place is not known well enough to tell.
     */
    data class Estimate(val place: Place, val other: Place?, val used: Int, val withDistance: Int, val sectors: List<Sector>)

    /**
     * Whether the cell's number names its station, so that its place can be estimated. Not in Poland:
     * the UKE registry lists the stations there with their coordinates.
     */
    fun canLocate(id: CellIdentity?): Boolean =
        id != null && (id.rat == Rat.LTE || id.rat == Rat.NR) && id.nodeId != null && id.plmn != null && id.plmn.mcc != "260"

    /** Where all the cells of the station of [id] were heard on [points]. */
    fun heard(points: List<TrackPoint>, id: CellIdentity): List<Heard> = sameNetwork(points, id) { p, r, cell ->
        if (cell.nodeId == id.nodeId) Heard(p.lat, p.lng, r.dbm!!, cell.localCellId ?: 0, r.taM, cell.physicalId) else null
    }

    /** Where the phone used other stations of the same network and technology. */
    fun elsewhere(points: List<TrackPoint>, id: CellIdentity): List<Elsewhere> = sameNetwork(points, id) { p, r, cell ->
        if (cell.nodeId != null && cell.nodeId != id.nodeId) Elsewhere(p.lat, p.lng, r.dbm!!) else null
    }

    private fun <T : Any> sameNetwork(points: List<TrackPoint>, id: CellIdentity, pick: (TrackPoint, SimReading, CellIdentity) -> T?): List<T> {
        val plmn = id.plmn?.numeric ?: return emptyList()
        val prefix = "${id.rat.name}:"
        return points.flatMap { p ->
            p.readings.mapNotNull { r ->
                if (r.plmn != plmn || r.dbm == null || r.cell?.startsWith(prefix) != true) null else r.identity?.let { pick(p, r, it) }
            }
        }
    }

    // See shared/locate.ts of btmap.pl for where these numbers come from.
    private const val THIN_M = 40.0
    private const val MAX_PLACES = 400
    private const val SIGMA = 8.0
    private const val INDEPENDENT = 0.2
    private const val LEVEL = -95.0
    private const val LEVEL_SD = 7.0
    private const val SLOPE = 3.0
    private const val SLOPE_SD = 0.5
    private const val PATTERN_SD = 6.0
    private const val TA_SD = 90.0
    private const val TA_WORST = 9.0
    private const val BIAS_SD = 80.0
    private const val MAX_ELSEWHERE = 200
    private const val STAYS = 4.0
    private const val ELSE_SD = 9.0
    private const val ELSE_WEIGHT = 0.3
    private const val NEAR_M = 4000.0
    private const val BEAM = 70.0
    private const val BACK = 15.0
    private const val SOFT = 4.0
    private const val SERVE_WEIGHT = 0.15
    private const val GAP_SD = 20.0
    private const val SECTORS_WITHIN_M = 300.0
    private const val SECTORS_TURN = 40.0
    private const val MIN_PLACES = 8
    private const val MIN_WITH_DISTANCE = 3
    private const val MIN_SPREAD_M = 150.0
    private const val TOO_WIDE_M = 4000.0
    private const val SHARE = 0.8
    private const val M = 111_195.0
    private const val N = 44

    private const val BINS = 72
    private const val DEG = 360.0 / BINS
    private val RAD = Math.PI / 180

    private class Spot(val cell: Int, val pci: Int?, val x: Double, val y: Double, val v: Double, val ta: Double)
    private class Sum(val cell: Int, val pci: Int?) { var x = 0.0; var y = 0.0; var v = 0.0; var n = 0; val ta = ArrayList<Int>() }
    private class At(val x: Double, val y: Double, var p: Double)
    private class Patch(val x: Double, val y: Double, val radius: Double, val mass: Double)

    private fun square(m: Double) = Math.floor(m / THIN_M + 0.5).toInt()

    /** Null when there is too little to go by: few places, all of them close together, or a circle too wide to help. */
    fun estimate(heard: List<Heard>, elsewhere: List<Elsewhere> = emptyList()): Estimate? {
        if (heard.isEmpty()) return null
        val lat0 = heard.sumOf { it.lat } / heard.size
        val lng0 = heard.sumOf { it.lng } / heard.size
        val kx = M * cos(Math.toRadians(lat0))
        val squares = LinkedHashMap<Triple<Int, Int, Int>, Sum>()
        for (h in heard) {
            val x = (h.lng - lng0) * kx
            val y = (h.lat - lat0) * M
            val s = squares.getOrPut(Triple(h.cell, square(x), square(y))) { Sum(h.cell, h.pci) }
            s.x += x; s.y += y; s.v += h.dbm; s.n++
            h.taM?.let { s.ta += it }
        }
        val all = squares.values.map { Spot(it.cell, it.pci, it.x / it.n, it.y / it.n, it.v / it.n, if (it.ta.isEmpty()) -1.0 else it.ta.sorted()[it.ta.size / 2].toDouble()) }
        val every = max(1.0, all.size.toDouble() / MAX_PLACES)
        val spots = if (every > 1) List(MAX_PLACES) { all[(it * every).toInt()] } else all
        var west = spots.minOf { it.x }
        var east = spots.maxOf { it.x }
        var south = spots.minOf { it.y }
        var north = spots.maxOf { it.y }
        val spread = hypot(east - west, north - south)
        fun places(l: List<Spot>) = l.distinctBy { square(it.x) to square(it.y) }.size
        val ranged = spots.filter { it.ta >= 0 }
        if ((places(spots) < MIN_PLACES && places(ranged) < MIN_WITH_DISTANCE) || spread < MIN_SPREAD_M) return null
        val cells = spots.groupBy { it.cell }.values.map { it.toTypedArray() }
        val others = thin(elsewhere.map { doubleArrayOf((it.lng - lng0) * kx, (it.lat - lat0) * M, it.dbm.toDouble()) }, spots)
        val fits = cells.map { DoubleArray(4) }
        val margin = max(min(8000.0, max(3000.0, spread * 0.6)), spots.maxOf { min(20_000.0, it.ta + 500) })
        west -= margin; east += margin; south -= margin; north += margin

        fun cost(x: Double, y: Double): Double {
            var s = 0.0
            for (i in cells.indices) s += misfit(cells[i], x, y, fits[i])
            if (ranged.isNotEmpty()) s += ring(ranged, x, y)
            for (o in others) {
                val dx = o[0] - x
                val dy = o[1] - y
                val d = max(40.0, sqrt(dx * dx + dy * dy))
                val u = -10 * log10(d / 500)
                var strongest = Double.NEGATIVE_INFINITY
                for (f in fits) strongest = max(strongest, LEVEL + f[0] + (SLOPE + f[1]) * u + (f[2] * dx + f[3] * dy) / d)
                val z = (strongest - o[2] - STAYS) / ELSE_SD
                if (z > -2.5) s -= 2 * ELSE_WEIGHT * ln(max(1e-4, above(z)))
            }
            return s
        }

        var found = emptyList<Patch>()
        var at = emptyList<At>()
        // Coarse first, then closer around what is likely.
        for (pass in 0 until 4) {
            val dx = (east - west) / N
            val dy = (north - south) / N
            val step = hypot(dx, dy) / 2
            val grid = ArrayList<At>(N * N)
            for (j in 0 until N) for (i in 0 until N) {
                val x = west + (i + 0.5) * dx
                val y = south + (j + 0.5) * dy
                grid += At(x, y, cost(x, y))
            }
            at = grid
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
        val sure = found.size == 1 && found[0].radius <= SECTORS_WITHIN_M && ranged.size >= MIN_WITH_DISTANCE
        return Estimate(place(found[0]), found.getOrNull(1)?.let(::place), spots.size, ranged.size, if (sure) directions(cells, at) else emptyList())
    }

    /** One place per 150 m where another station served, within reach of the measurements. */
    private fun thin(points: List<DoubleArray>, spots: List<Spot>): List<DoubleArray> {
        val squares = LinkedHashMap<Pair<Int, Int>, DoubleArray>()
        for (p in points) {
            val s = squares.getOrPut(Math.floor(p[0] / 150 + 0.5).toInt() to Math.floor(p[1] / 150 + 0.5).toInt()) { DoubleArray(4) }
            s[0] += p[0]; s[1] += p[1]; s[2] += p[2]; s[3] += 1.0
        }
        val near = squares.values.map { doubleArrayOf(it[0] / it[3], it[1] / it[3], it[2] / it[3]) }.filter { p -> spots.any { hypot(it.x - p[0], it.y - p[1]) < NEAR_M } }
        val every = near.size.toDouble() / MAX_ELSEWHERE
        return if (every > 1) List(MAX_ELSEWHERE) { near[(it * every).toInt()] } else near
    }

    /** Probability that a normal variable is above [z]. */
    private fun above(z: Double): Double {
        val t = 1 / (1 + 0.2316419 * abs(z))
        val tail = 0.3989423 * exp(-z * z / 2) * t * (0.31938153 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
        return if (z > 0) tail else 1 - tail
    }

    /** Timing advance: a ring around each place. Phones and networks add a constant of up to a step or two, so it is looked for as well. */
    private fun ring(spots: List<Spot>, x: Double, y: Double): Double {
        // A few distances far apart each count in full, many along one road share their errors.
        val weight = (10.0 / spots.size).coerceIn(0.3, 0.8)
        var best = Double.POSITIVE_INFINITY
        for (bias in -80..240 step 80) {
            var s = (bias / BIAS_SD) * (bias / BIAS_SD)
            for (p in spots) {
                val dx = p.x - x
                val dy = p.y - y
                val off = (sqrt(dx * dx + dy * dy) + bias - p.ta) / TA_SD
                // A reading far off (a stale one, a reflection) is wrong, not more wrong the further it is.
                s += min(TA_WORST, off * off) * weight
            }
            best = min(best, s)
        }
        return best
    }

    private fun apart(a: Double, b: Double): Double { val d = abs(a - b) % 360; return min(d, 360 - d) }

    /** Antenna's gain by the angle from its front, dB. */
    private val GAIN = DoubleArray(BINS) { val a = apart(it * DEG, 0.0) / BEAM; -min(12 * a * a, BACK) }
    private fun strength(i: Int) = exp(GAIN[(i + BINS) % BINS] / SOFT)

    /** Chance (its logarithm) that a sector serves in a direction, against its neighbours at 120 degrees. */
    private val SERVE = DoubleArray(BINS) { ln(strength(it) / (strength(it) + strength(it + BINS / 3) + strength(it - BINS / 3))) }

    /** How usual an angle between two cells of a mast is. */
    private val GAP = DoubleArray(BINS) { i -> 0.15 + doubleArrayOf(0.0, 120.0, 240.0).maxOf { g -> val z = apart(i * DEG, g) / GAP_SD; exp(-0.5 * z * z) } }

    /**
     * Azimuths of the sectors heard, averaged over the likely places of the mast. Cells with the same
     * PCI are one sector; so are two that come out in one direction. A direction that stays vague is
     * left out.
     */
    private fun directions(cells: List<Array<Spot>>, at: List<At>): List<Sector> {
        val groups = cells.groupBy { c -> c[0].pci?.let { "p$it" } ?: "c${c[0].cell}" }.values.toList()
        val top = at.filter { it.p > 0.02 }.sortedByDescending { it.p }
        val likely = if (top.size > 60) List(60) { top[(it * (top.size / 60.0)).toInt()] } else top
        val sum = groups.map { DoubleArray(BINS) }
        for (a in likely) {
            val own = groups.map { served(it, a) }
            val told = own.map { p -> DoubleArray(BINS) { k -> var s = 0.0; for (j in 0 until BINS) s += p[j] * GAP[(k - j + BINS) % BINS]; s } }
            own.forEachIndexed { i, p ->
                val q = DoubleArray(BINS) { k -> var v = p[k]; for (j in told.indices) if (j != i) v *= told[j][k]; v }
                val t = q.sum()
                for (k in 0 until BINS) sum[i][k] += a.p * q[k] / t
            }
        }
        val mass = likely.sumOf { it.p }
        val found = groups.mapIndexed { i, group ->
            var c = 0.0
            var s = 0.0
            for (k in 0 until BINS) { c += sum[i][k] * cos(k * DEG * RAD); s += sum[i][k] * sin(k * DEG * RAD) }
            val mean = (atan2(s, c) / RAD + 360) % 360
            var within = DEG
            var acc = 0.0
            for ((p, d) in sum[i].mapIndexed { k, p -> p to apart(k * DEG, mean) }.sortedBy { it.second }) {
                acc += p
                if (acc >= 0.7 * mass) { within = max(DEG, d); break }
            }
            Triple(mean, within, group.map { it[0].cell })
        }.filter { it.second <= SECTORS_TURN }.sortedBy { it.second }
        val sectors = ArrayList<Sector>()
        for ((mean, within, own) in found) {
            val same = sectors.indexOfFirst { apart(it.azimuth.toDouble(), mean) < SECTORS_TURN }
            // Measured against known azimuths, the angle has to be half as wide again to hold what it says.
            if (same >= 0) sectors[same] = sectors[same].copy(cells = sectors[same].cells + own)
            else sectors += Sector((mean / 5).roundToInt() * 5 % 360, max(20, (within * 1.5 / 5).roundToInt() * 5), own)
        }
        return sectors.sortedBy { it.azimuth }
    }

    /** Probability of each direction of the antenna of [group] (the bands of a sector) with the mast at [a]. */
    private fun served(group: List<Array<Spot>>, a: At): DoubleArray {
        val log = DoubleArray(BINS)
        val w = INDEPENDENT / (SIGMA * SIGMA)
        for (cell in group) {
            val n = cell.size
            val bin = IntArray(n)
            val res = DoubleArray(n)
            val weight = DoubleArray(n)
            for (i in 0 until n) {
                val dx = cell[i].x - a.x
                val dy = cell[i].y - a.y
                val d = max(40.0, hypot(dx, dy))
                bin[i] = (((atan2(dx, dy) / RAD + 360) % 360) / DEG).roundToInt() % BINS
                res[i] = cell[i].v + SLOPE * 10 * log10(d / 500)
                weight[i] = d / (d + 200)
            }
            val all = weight.sum()
            for (k in 0 until BINS) {
                var s = 0.0
                var r1 = 0.0
                var r2 = 0.0
                for (i in 0 until n) {
                    val j = (bin[i] - k + BINS) % BINS
                    val r = res[i] - GAIN[j]
                    s += SERVE[j] * weight[i]; r1 += r * weight[i]; r2 += r * r * weight[i]
                }
                log[k] += SERVE_WEIGHT * s - 0.5 * w * (r2 - r1 * r1 / all)
            }
        }
        val high = log.max()
        val p = DoubleArray(BINS) { exp(log[it] - high) }
        val t = p.sum()
        return DoubleArray(BINS) { p[it] / t }
    }

    /** How badly the best model of one cell explains its measurements with the station at ([sx], [sy]); that model goes to [fit]. */
    private fun misfit(cell: Array<Spot>, sx: Double, sy: Double, fit: DoubleArray): Double {
        // Unknowns: level, slope around SLOPE, and the antenna's direction as two components.
        var a0 = 0.0; var a1 = 0.0; var a2 = 0.0; var a3 = 0.0; var a4 = 0.0
        var a5 = 0.0; var a6 = 0.0; var a7 = 0.0; var a8 = 0.0; var a9 = 0.0
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var yy = 0.0
        for (s in cell) {
            val dx = s.x - sx
            val dy = s.y - sy
            val d = max(40.0, sqrt(dx * dx + dy * dy))
            val u = -10 * log10(d / 500)
            val ex = dx / d
            val ey = dy / d
            val v = s.v - SLOPE * u - LEVEL
            a0 += 1; a1 += u; a2 += ex; a3 += ey
            a4 += u * u; a5 += u * ex; a6 += u * ey
            a7 += ex * ex; a8 += ex * ey; a9 += ey * ey
            b0 += v; b1 += v * u; b2 += v * ex; b3 += v * ey; yy += v * v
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
        for (k in 3 downTo 0) { var s = m[k][4]; for (q in k + 1 until 4) s -= m[k][q] * fit[q]; fit[k] = s / m[k][k] }
        return rest + logDet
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
