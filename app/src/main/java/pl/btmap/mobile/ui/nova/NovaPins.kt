package pl.btmap.mobile.ui.nova

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.PathParser
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import pl.btmap.core.location.Geo
import pl.btmap.mobile.ui.theme.Palette

/** Pins, dots and beams the new look draws on its maps. */
internal class PinPainter(private val density: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val shape = PathParser.createPathFromPathData("M25 59C25 59 3.5 42 3.5 24.5a21.5 21.5 0 1 1 43 0C46.5 42 25 59 25 59Z")
    private val mast = PathParser.createPathFromPathData(
        "M4.9 16.1C1 12.2 1 5.8 4.9 1.9M7.8 4.7a6.14 6.14 0 0 0-.8 7.5M16.2 4.8c2 2 2.26 5.11.8 7.47M19.1 1.9a9.96 9.96 0 0 1 0 14.1M9.5 18h5M8 22l4-11 4 11M10 9a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
    )
    private val matrix = Matrix()
    private val path = Path()
    private val box = RectF()

    private fun at(source: Path, x: Float, y: Float, scale: Float): Path {
        matrix.setScale(scale, scale)
        matrix.postTranslate(x, y)
        source.transform(matrix, path)
        return path
    }

    /** Large pin with a mast on it; its point is at [x], [y]. */
    fun pin(c: Canvas, x: Float, y: Float, base: Int, on: Int, scale: Float = 1f) {
        val k = density * scale
        fill.shader = null
        fill.color = 0x90000000.toInt()
        box.set(x - 9 * k, y - 4 * k, x + 9 * k, y + 4 * k)
        c.drawOval(box, fill)
        val left = x - 25 * k
        val top = y - 60 * k
        val body = at(shape, left, top, k)
        fill.color = base
        c.drawPath(body, fill)
        stroke.pathEffect = null
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 3 * k
        c.drawPath(body, stroke)
        stroke.color = on
        stroke.strokeWidth = 2 * k * 25 / 24
        c.drawPath(at(mast, left + 12.5f * k, top + 11 * k, k * 25 / 24), stroke)
    }

    /** Small pin of a station on the map tab; [colors] share it when operators share the site. */
    fun small(c: Canvas, x: Float, y: Float, colors: List<Int>, outline: Int, scale: Float = 1f, border: Float = 5f) {
        val k = density * 0.52f * scale
        val left = x - 25 * k
        val top = y - 59 * k
        val body = at(shape, left, top, k)
        stroke.pathEffect = null
        stroke.color = outline
        stroke.strokeWidth = border * k
        c.drawPath(body, stroke)
        fill.shader = null
        if (colors.size == 1) {
            fill.color = colors[0]
            c.drawPath(body, fill)
        } else {
            val width = 43 * k / colors.size
            c.save()
            c.clipPath(body)
            colors.forEachIndexed { i, color ->
                fill.color = color
                c.drawRect(left + 3.5f * k + i * width, top, left + 3.5f * k + (i + 1) * width + 1, y, fill)
            }
            c.restore()
        }
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x, top + 24.5f * k, 8 * k, fill)
    }

    fun me(c: Canvas, x: Float, y: Float) {
        fill.shader = null
        fill.color = 0x404C9BFF
        c.drawCircle(x, y, 23 * density, fill)
        fill.color = 0xFFFFFFFF.toInt()
        c.drawCircle(x, y, 12 * density, fill)
        fill.color = 0xFF4C9BFF.toInt()
        c.drawCircle(x, y, 8 * density, fill)
    }

    fun dot(c: Canvas, x: Float, y: Float, color: Int, outline: Int) {
        fill.shader = null
        fill.color = outline
        c.drawCircle(x, y, 7.5f * density, fill)
        fill.color = color
        c.drawCircle(x, y, 4.8f * density, fill)
    }

    /**
     * From the station at ([sx], [sy]) towards the phone at ([mx], [my]): a beam in the operator's colour,
     * the distance the network measured (timing advance) as a dotted arc, and a line between them.
     */
    fun beam(c: Canvas, sx: Float, sy: Float, mx: Float, my: Float, taPx: Float?, base: Int, light: Int) {
        val r = Math.hypot((mx - sx).toDouble(), (my - sy).toDouble()).toFloat()
        if (r < 4 * density) return
        val reach = maxOf(r, taPx ?: 0f) * 1.24f
        val angle = Math.toDegrees(Math.atan2((my - sy).toDouble(), (mx - sx).toDouble())).toFloat()
        val half = 28.65f
        box.set(sx - reach, sy - reach, sx + reach, sy + reach)
        fill.shader = RadialGradient(sx, sy, reach, (base and 0xFFFFFF) or (0xD9 shl 24), (base and 0xFFFFFF) or (0x47 shl 24), Shader.TileMode.CLAMP)
        fill.color = 0xFF000000.toInt()
        c.drawArc(box, angle - half, 2 * half, true, fill)
        fill.shader = null
        stroke.pathEffect = null
        stroke.color = (light and 0xFFFFFF) or (0x80 shl 24)
        stroke.strokeWidth = 1.2f * density
        c.drawArc(box, angle - half, 2 * half, true, stroke)
        taPx?.let {
            box.set(sx - it, sy - it, sx + it, sy + it)
            stroke.color = light
            stroke.strokeWidth = 2.5f * density
            stroke.pathEffect = DashPathEffect(floatArrayOf(1f, 7 * density), 0f)
            c.drawArc(box, angle - half, 2 * half, false, stroke)
            stroke.pathEffect = null
        }
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = 2.5f * density
        c.drawLine(sx, sy, mx, my, stroke)
    }
}

/** A station a SIM is served by, as the live map shows it. */
internal data class Served(val lat: Double, val lng: Double, val taMeters: Int?, val palette: Palette)

/** A neighbour with a known place, coloured by its signal. */
internal data class HeardAt(val lat: Double, val lng: Double, val color: Int)

/** The phone, the stations serving it and the neighbours it hears. */
internal class LiveOverlay(density: Float) : Overlay() {
    private val painter = PinPainter(density)
    var me: GeoPoint? = null
    var served: List<Served> = emptyList()
    var heard: List<HeardAt> = emptyList()
    var outline = 0
    private val p = Point()
    private val q = Point()

    override fun draw(canvas: Canvas, map: MapView, shadow: Boolean) {
        if (shadow) return
        val proj = map.projection
        val mine = me?.let { proj.toPixels(it, q); q }
        if (mine != null) for (s in served) {
            proj.toPixels(GeoPoint(s.lat, s.lng), p)
            val ta = s.taMeters?.let { proj.metersToPixels(it.toFloat(), s.lat, map.zoomLevelDouble) }
            painter.beam(canvas, p.x.toFloat(), p.y.toFloat(), mine.x.toFloat(), mine.y.toFloat(), ta, s.palette.base.toArgb(), s.palette.light.toArgb())
        }
        for (h in heard) {
            proj.toPixels(GeoPoint(h.lat, h.lng), p)
            painter.dot(canvas, p.x.toFloat(), p.y.toFloat(), h.color, outline)
        }
        mine?.let { painter.me(canvas, it.x.toFloat(), it.y.toFloat()) }
        for (s in served) {
            proj.toPixels(GeoPoint(s.lat, s.lng), p)
            painter.pin(canvas, p.x.toFloat(), p.y.toFloat(), s.palette.base.toArgb(), s.palette.on.toArgb())
        }
    }
}

/** Degrees to turn an arrow that points north, so it points from ([lat], [lng]) to the station. */
internal fun bearingTo(lat: Double, lng: Double, toLat: Double, toLng: Double): Float = Geo.bearing(lat, lng, toLat, toLng).toFloat()
