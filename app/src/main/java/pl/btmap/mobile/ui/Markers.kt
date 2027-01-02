package pl.btmap.mobile.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.PathParser
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.model.Plmn
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.settings.MarkerShape
import pl.btmap.mobile.settings.MarkerStyle
import pl.btmap.mobile.settings.MarkerText
import pl.btmap.mobile.ui.nova.PinPainter
import pl.btmap.mobile.ui.theme.Btmap
import java.util.IdentityHashMap

/** One network on a mast, as its row on a sign. */
internal class MarkerCarrier(val name: String, val color: Int, @DrawableRes val logo: Int?, val number: String, val bands: List<String>)

/** What is drawn for a place on the map. */
internal class Marker(
    /** One colour per network. */
    val colors: List<Int>,
    /** The station's own number. */
    val id: String,
    /** Checked by people on btmap.pl, not only listed in a registry. */
    val confirmed: Boolean,
    val carriers: List<MarkerCarrier>,
)

private fun orderOf(sign: String) = (if (sign[0] == 'n') 1000 else 0) + (sign.drop(1).toIntOrNull() ?: 0)

/** The networks of a station with the number their cells carry (eNB, gNB), or the station's own number when nobody has given one. */
private fun carriersOf(t: BtmapTower): List<MarkerCarrier> = t.operators.map { op ->
    // 4G numbers first: they name the mast, while 5G may have its own.
    val nodes = op.bands.filter { it.nodeId != null && (it.tech == "LTE" || it.tech == "5G") }
        .groupingBy { it.nodeId }.fold(0) { sum, b -> sum + if (b.tech == "LTE") 1000 else 1 }
    MarkerCarrier(
        op.name, operatorArgb(op.name, op.color).toInt(), logoOf(op.name),
        number = nodes.maxByOrNull { it.value }?.key?.toString() ?: op.stationIds.firstOrNull() ?: t.stationId.orEmpty(),
        bands = op.bands.mapNotNull { it.sign }.distinct().sortedBy(::orderOf),
    )
}

internal fun markerOf(s: MapStation): Marker {
    val unknown = UNKNOWN_OPERATOR_COLOR.toInt()
    val colors = s.colors.ifEmpty { listOf(unknown) }
    val site = s.site
    if (site != null) return Marker(
        colors, site.stationId ?: site.name, confirmed = false,
        site.mncs.sorted().map { mnc ->
            val op = Operators.byPlmn(Plmn("260", "%02d".format(mnc)))
            MarkerCarrier(op?.btmapName ?: "?", (op?.color ?: UNKNOWN_OPERATOR_COLOR).toInt(), logoOf(op?.btmapName), site.stationId.orEmpty(), site.bands[mnc].orEmpty().sortedBy(::orderOf))
        },
    )
    val first = s.towers.firstOrNull()
    return Marker(
        colors, first?.stationId ?: first?.mainOperator?.stationIds?.firstOrNull() ?: first?.id?.take(10).orEmpty(), first?.isCommunity == true,
        s.towers.flatMap(::carriersOf).distinctBy { it.name to it.number }.ifEmpty { listOf(MarkerCarrier("?", unknown, null, first?.stationId.orEmpty(), emptyList())) },
    )
}

/** Dots shrink with the map, as on btmap.pl: from far away full-size ones would cover it. 1 from zoom 13 on. */
internal fun dotScale(zoom: Double): Float {
    val next = DOT_SIZES.indexOfFirst { zoom <= it.first }
    if (next == -1) return 1f
    if (next == 0) return DOT_SIZES[0].second
    val (z0, s0) = DOT_SIZES[next - 1]
    val (z1, s1) = DOT_SIZES[next]
    return s0 + ((zoom - z0) / (z1 - z0)).toFloat() * (s1 - s0)
}

private val DOT_SIZES = listOf(6.0 to 0.4f, 8.0 to 0.48f, 10.0 to 0.62f, 12.0 to 0.84f, 13.0 to 1f)

/** Labels and signs are drawn from this zoom on, the plates of signs one level closer; dots stand in for them from farther away. */
private const val SIGN_ZOOM = 12.0
/** With more stations on the screen than this, texts would cover everything. */
private const val MAX_TEXTS = 400

/** Colours of the theme the markers are drawn with. */
internal data class MarkerInk(val surface: Int, val text: Int, val line: Int, val outline: Int, val dark: Boolean)

@Composable
internal fun markerInk(): MarkerInk {
    val colors = Btmap.colors
    val text = MaterialTheme.colorScheme.onSurface
    return MarkerInk(colors.card.toArgb(), text.toArgb(), lerp(colors.card, text, 0.17f).toArgb(), (colors.surfaces?.background ?: MaterialTheme.colorScheme.background).toArgb(), colors.isDark)
}

/**
 * Draws the stations in the look the user chose. Texts and plates that would cover another station
 * are left out, the chosen and the confirmed stations first.
 */
internal class MarkerPainter(private val resources: Resources, bold: Typeface?) {
    private val density = resources.displayMetrics.density
    private val type = density * resources.configuration.fontScale.coerceIn(0.85f, 1.3f)
    private val pins = PinPainter(density)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = bold ?: Typeface.DEFAULT_BOLD; fontFeatureSettings = "tnum" }
    private val picture = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()
    private val path = Path()
    private val matrix = Matrix()
    private val logos = HashMap<Pair<Int, Int>, Bitmap>()
    private val plates = IdentityHashMap<Marker, Plate>()
    private var platesOf: MarkerStyle? = null

    /** A marker at its place on the screen. */
    class Spot(val marker: Marker, val x: Float, val y: Float, val selected: Boolean, val tag: Any? = null) {
        /** What a touch hits, filled in while drawing. */
        val touch = RectF()
    }

    /** The marker under a touch at ([x], [y]), of those drawn last. */
    fun hit(x: Float, y: Float): Spot? = drawn.filter { it.touch.contains(x, y) }
        .minByOrNull { Math.hypot((it.touch.centerX() - x).toDouble(), (it.touch.centerY() - y).toDouble()) }
    private var drawn: List<Spot> = emptyList()

    fun draw(c: Canvas, spots: List<Spot>, style: MarkerStyle, shape: MarkerShape, zoom: Double, ink: MarkerInk) {
        // The most important last, so that they lie on top.
        val order = spots.sortedBy { (if (it.selected) 2 else 0) + if (it.marker.confirmed) 1 else 0 }
        drawn = order
        when {
            shape == MarkerShape.PINS -> { order.forEach { pin(c, it, style, ink) }; texts(c, order, style, zoom, ink) }
            shape == MarkerShape.DOTS || zoom < SIGN_ZOOM -> { order.forEach { dot(c, it, style, zoom, ink) }; if (shape == MarkerShape.DOTS) texts(c, order, style, zoom, ink) }
            shape == MarkerShape.LABELS -> labels(c, order, style, zoom, ink)
            else -> signs(c, order, style, zoom, ink)
        }
    }

    // ---- Dots and pins ----

    private fun dot(c: Canvas, s: Spot, style: MarkerStyle, zoom: Double, ink: MarkerInk) {
        val r = 5.5f * density * style.size.scale * dotScale(zoom) * if (s.selected) 1.35f else 1f
        val ring = (if (style.contrast) 2.6f else 1.5f) * density * dotScale(zoom)
        box.set(s.x - r, s.y - r, s.x + r, s.y + r)
        val colors = s.marker.colors
        if (colors.size == 1) { fill.color = colors[0]; c.drawCircle(s.x, s.y, r, fill) }
        // A shared mast: one slice per network.
        else colors.forEachIndexed { i, color -> fill.color = color; c.drawArc(box, -90f + i * 360f / colors.size, 360f / colors.size, true, fill) }
        stroke.color = if (style.contrast && !ink.dark) 0xFF09090B.toInt() else 0xFFFFFFFF.toInt()
        stroke.strokeWidth = ring
        c.drawCircle(s.x, s.y, r, stroke)
        if (s.selected) {
            stroke.color = ink.text; stroke.strokeWidth = 3f * density
            c.drawCircle(s.x, s.y, r + 5 * density, stroke)
        }
        val reach = maxOf(r + ring, 14 * density)
        s.touch.set(s.x - reach, s.y - reach, s.x + reach, s.y + reach)
    }

    private fun pin(c: Canvas, s: Spot, style: MarkerStyle, ink: MarkerInk) {
        val scale = style.size.scale * if (s.selected) 1.9f else 1f
        val contrast = if (ink.dark) 0xFFFFFFFF.toInt() else 0xFF09090B.toInt()
        pins.small(c, s.x, s.y, s.marker.colors, if (style.contrast) contrast else ink.outline, scale, if (style.contrast) 8f else 5f)
        val k = density * 0.52f * scale
        s.touch.set(s.x - maxOf(25 * k, 14 * density), s.y - 62 * k, s.x + maxOf(25 * k, 14 * density), s.y + 8 * density)
    }

    /** The number, or the number and the network, under dots and pins. */
    private fun texts(c: Canvas, order: List<Spot>, style: MarkerStyle, zoom: Double, ink: MarkerInk) {
        if (style.text == MarkerText.NONE || zoom < SIGN_ZOOM || order.size > MAX_TEXTS) return
        val taken = ArrayList<RectF>()
        val marks = order.map { RectF(it.touch).apply { inset(5 * density, 5 * density) } }
        words.textSize = 11f * type * style.size.scale.coerceAtMost(1.15f)
        for (i in order.indices.reversed()) {
            val s = order[i]
            val text = textOf(s.marker, style.text)
            if (text.isEmpty()) continue
            val w = words.measureText(text) + 10 * density
            val h = words.textSize + 6 * density
            val top = maxOf(s.y + 4 * density, marks[i].bottom + 3 * density)
            val at = RectF(s.x - w / 2, top, s.x + w / 2, top + h)
            if (!s.selected && (taken.any { RectF.intersects(it, at) } || marks.indices.any { it != i && RectF.intersects(marks[it], at) })) continue
            taken += at
            fill.color = ink.surface
            c.drawRoundRect(at, 6 * density, 6 * density, fill)
            if (style.contrast || s.selected) { stroke.color = ink.text; stroke.strokeWidth = 1.2f * density; c.drawRoundRect(at, 6 * density, 6 * density, stroke) }
            write(c, text, s.x, at.centerY(), ink.text, center = true)
        }
    }

    private fun textOf(m: Marker, text: MarkerText): String =
        if (text == MarkerText.FULL) listOf(m.id, m.carriers.joinToString(", ") { it.name }).filter(String::isNotEmpty).joinToString(" · ") else m.id

    // ---- Labels ----

    /** A pill with a dot per network and the number. One that would cover another is drawn as a dot. */
    private fun labels(c: Canvas, order: List<Spot>, style: MarkerStyle, zoom: Double, ink: MarkerInk) {
        val k = style.size.scale
        words.textSize = 11.5f * type * k
        val r = 4 * density * k
        val h = words.textSize + 9 * density * k
        val taken = ArrayList<RectF>()
        val pills = ArrayList<Pair<Spot, String>>()
        for (s in order.asReversed()) {
            val text = textOf(s.marker, if (style.text == MarkerText.FULL) MarkerText.FULL else MarkerText.ID)
            val w = words.measureText(text) + 2 * r * s.marker.colors.size + 2 * density * (s.marker.colors.size - 1) + 20 * density * k
            s.touch.set(s.x - w / 2, s.y - h / 2, s.x + w / 2, s.y + h / 2)
            box.set(s.touch); box.inset(-2 * density, -2 * density)
            if (text.isNotEmpty() && (s.selected || taken.none { RectF.intersects(it, box) })) { taken += RectF(s.touch); pills += s to text } else dot(c, s, style, zoom, ink)
        }
        for ((s, text) in pills.asReversed()) {
            val at = s.touch
            fill.color = ink.surface
            c.drawRoundRect(at, h / 2, h / 2, fill)
            stroke.color = if (s.selected || style.contrast) ink.text else ink.line
            stroke.strokeWidth = (if (s.selected) 2.4f else if (style.contrast) 1.8f else 1f) * density
            c.drawRoundRect(at, h / 2, h / 2, stroke)
            var x = at.left + 7.5f * density * k + r
            s.marker.colors.forEach { color -> fill.color = color; c.drawCircle(x, s.y, r, fill); x += 2 * r + 2 * density }
            words.textSize = 11.5f * type * k
            write(c, text, x - r + 3 * density * k, s.y, ink.text, center = false)
        }
    }

    // ---- Signs ----

    /** A text, a logo or a band on a plate, placed from its top left corner. */
    private class Piece(val x: Float, val y: Float, val w: Float, val h: Float, val text: String = "", val size: Float = 0f, val carrier: MarkerCarrier? = null, val band: Boolean = false)
    private class Plate(val w: Float, val h: Float, val pieces: List<Piece>)

    /**
     * The network's logo on a pointed tile whose tip is the mast, and below it a plate with the number
     * and the bands. Several networks on one mast share the sign, each with its own row.
     */
    private fun signs(c: Canvas, order: List<Spot>, style: MarkerStyle, zoom: Double, ink: MarkerInk) {
        if (platesOf != style || plates.size > 3000) { plates.clear(); platesOf = style }
        val base = 30 * density * style.size.scale * if (zoom < SIGN_ZOOM + 2) 0.72f else 1f
        val pad = 3 * density
        val tip = 7 * density
        val heads = ArrayList<Spot>()
        val cores = ArrayList<RectF>()
        for (s in order.asReversed()) {
            val side = if (s.selected) base * 1.18f else base
            val n = if (style.signState) 1 else s.marker.carriers.size
            val w = n * side + (n - 1) * pad + 2 * pad
            s.touch.set(s.x - w / 2, s.y - tip - side - 2 * pad, s.x + w / 2, s.y - tip)
            // Tiles may overlap a little; one that would hide another is drawn as a dot.
            val core = RectF(s.touch).apply { inset(w * 0.16f, height() * 0.16f) }
            if (s.selected || cores.none { RectF.intersects(it, core) }) { heads += s; cores += core } else dot(c, s, style, zoom, ink)
        }
        if (zoom > SIGN_ZOOM + 1) {
            val taken = ArrayList<RectF>()
            for (s in heads) {
                val plate = plates.getOrPut(s.marker) { plateOf(s.marker, style) }
                if (plate.pieces.isEmpty()) continue
                val at = RectF(s.x - plate.w / 2, s.y + 5 * density, s.x + plate.w / 2, s.y + 5 * density + plate.h)
                val gap = RectF(at).apply { inset(-3 * density, -3 * density) }
                if (!s.selected && (taken.any { RectF.intersects(it, gap) } || heads.any { it !== s && RectF.intersects(it.touch, gap) })) continue
                taken += at
                drawPlate(c, plate, at, style.contrast || s.selected, ink)
            }
        }
        heads.asReversed().forEach { head(c, it, style, if (it.selected) base * 1.18f else base, pad, tip) }
    }

    private fun head(c: Canvas, s: Spot, style: MarkerStyle, side: Float, pad: Float, tip: Float) {
        val m = s.marker
        val at = s.touch
        val frame = when {
            style.signState -> if (m.confirmed) 0xFF2FAE66.toInt() else 0xFFD8D9DE.toInt()
            m.carriers.size > 1 -> 0xFFE9E9EC.toInt()
            else -> m.carriers[0].color
        }
        val corner = side * 0.38f
        path.rewind()
        path.addRoundRect(at, corner, corner, Path.Direction.CW)
        path.moveTo(s.x - tip, at.bottom - density)
        path.lineTo(s.x + tip, at.bottom - density)
        path.lineTo(s.x, s.y)
        path.close()
        stroke.color = 0xFF08090B.toInt()
        stroke.strokeWidth = (if (style.contrast || s.selected) 3.4f else 1.6f) * density
        c.drawPath(path, stroke)
        fill.color = frame
        c.drawPath(path, fill)
        if (style.signState) {
            val k = side * 0.78f / 24
            matrix.setScale(k, k)
            matrix.postTranslate(s.x - 12 * k, at.centerY() - 12 * k)
            MAST.transform(matrix, path)
            stroke.color = if (m.confirmed) 0xFFFFFFFF.toInt() else 0xFF17181B.toInt()
            stroke.strokeWidth = 2.1f * k
            stroke.strokeCap = Paint.Cap.ROUND
            c.drawPath(path, stroke)
            if (m.carriers.size > 1) {
                val r = 8 * density
                fill.color = 0xFFF4F4F5.toInt()
                c.drawCircle(at.right - 2 * density, at.top + 2 * density, r, fill)
                stroke.color = 0xFF08090B.toInt(); stroke.strokeWidth = density
                c.drawCircle(at.right - 2 * density, at.top + 2 * density, r, stroke)
                words.textSize = 10.5f * density
                write(c, m.carriers.size.toString(), at.right - 2 * density, at.top + 2 * density, 0xFF121315.toInt(), center = true)
            }
        } else {
            m.carriers.forEachIndexed { i, carrier -> logo(c, carrier, at.left + pad + i * (side + pad), at.top + pad, side) }
        }
        // The tip belongs to the sign too.
        s.touch.set(at.left, at.top, at.right, s.y + 4 * density)
    }

    private fun plateOf(m: Marker, style: MarkerStyle): Plate {
        val pieces = ArrayList<Piece>()
        val many = m.carriers.size > 1
        val padX = 8 * density
        val padY = 6 * density
        val gap = 3 * density
        val numberSize = 13f * type
        val bandSize = 10.5f * type
        val bandH = bandSize + 5 * density
        fun bandW(b: String): Float { words.textSize = bandSize; return words.measureText(b) + 10 * density }
        fun numberW(n: String): Float { words.textSize = numberSize; return words.measureText(n) }

        if (many) {
            val logo = 16 * density
            val numbers = if (style.signNumber) m.carriers.maxOf { numberW(it.number) } else 0f
            val rowH = maxOf(logo, numberSize * 1.15f, bandH)
            var width = 0f
            var y = padY
            if (!style.signNumber && !style.signBands) return Plate(0f, 0f, emptyList())
            for (carrier in m.carriers) {
                var x = padX
                pieces += Piece(x, y + (rowH - logo) / 2, logo, logo, carrier = carrier)
                x += logo + 6 * density
                if (style.signNumber) { pieces += Piece(x, y, numbers, rowH, carrier.number, numberSize); x += numbers + 6 * density }
                if (style.signBands) for (b in carrier.bands) { val w = bandW(b); pieces += Piece(x, y + (rowH - bandH) / 2, w, bandH, b, bandSize, band = true); x += w + gap }
                width = maxOf(width, x)
                y += rowH + 4 * density
            }
            return Plate(width + padX - gap, y - 4 * density + padY, pieces)
        }
        val carrier = m.carriers[0]
        val lines = ArrayList<List<String>>()
        if (style.signBands) {
            var line = ArrayList<String>()
            var x = 0f
            for (b in carrier.bands) {
                val w = bandW(b) + gap
                if (x + w > 168 * density && line.isNotEmpty()) { lines += line; line = ArrayList(); x = 0f }
                line += b; x += w
            }
            if (line.isNotEmpty()) lines += line
        }
        val number = carrier.number.takeIf { style.signNumber }.orEmpty()
        if (number.isEmpty() && lines.isEmpty()) return Plate(0f, 0f, emptyList())
        val widths = lines.map { l -> l.sumOf { bandW(it).toDouble() }.toFloat() + gap * (l.size - 1) }
        val inner = maxOf(if (number.isEmpty()) 0f else numberW(number), widths.maxOrNull() ?: 0f)
        var y = padY
        if (number.isNotEmpty()) { pieces += Piece(padX + (inner - numberW(number)) / 2, y, numberW(number), numberSize * 1.15f, number, numberSize); y += numberSize * 1.15f + 4 * density }
        lines.forEachIndexed { i, line ->
            var x = padX + (inner - widths[i]) / 2
            for (b in line) { val w = bandW(b); pieces += Piece(x, y, w, bandH, b, bandSize, band = true); x += w + gap }
            y += bandH + gap
        }
        return Plate(inner + 2 * padX, y - (if (lines.isEmpty()) 4 * density else gap) + padY, pieces)
    }

    private fun drawPlate(c: Canvas, plate: Plate, at: RectF, strong: Boolean, ink: MarkerInk) {
        val corner = 10 * density
        fill.color = ink.surface
        c.drawRoundRect(at, corner, corner, fill)
        stroke.color = if (strong) ink.text else ink.line
        stroke.strokeWidth = (if (strong) 1.6f else 1f) * density
        c.drawRoundRect(at, corner, corner, stroke)
        for (p in plate.pieces) {
            val x = at.left + p.x
            val y = at.top + p.y
            if (p.carrier != null) { logo(c, p.carrier, x, y, p.w); continue }
            words.textSize = p.size
            if (p.band) {
                val nr = p.text[0] == 'n'
                box.set(x, y, x + p.w, y + p.h)
                fill.color = if (nr) ink.text else ink.line
                c.drawRoundRect(box, 5 * density, 5 * density, fill)
                write(c, p.text, box.centerX(), box.centerY(), if (nr) ink.surface else ink.text, center = true)
            } else write(c, p.text, x, y + p.h / 2, ink.text, center = false)
        }
    }

    /** The network's logo, or its initial on its colour. */
    private fun logo(c: Canvas, carrier: MarkerCarrier, x: Float, y: Float, side: Float) {
        val px = Math.round(side)
        val corner = side * 0.28f
        if (carrier.logo != null) {
            val round = logos.getOrPut(carrier.logo to px) {
                val source = BitmapFactory.decodeResource(resources, carrier.logo)
                Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { made ->
                    val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    shader.setLocalMatrix(Matrix().apply { setScale(px / source.width.toFloat(), px / source.height.toFloat()) })
                    picture.shader = shader
                    Canvas(made).drawRoundRect(RectF(0f, 0f, px.toFloat(), px.toFloat()), corner, corner, picture)
                    picture.shader = null
                }
            }
            c.drawBitmap(round, x, y, picture)
            return
        }
        box.set(x, y, x + side, y + side)
        fill.color = carrier.color
        c.drawRoundRect(box, corner, corner, fill)
        // A name of two letters (WE) is its own sign.
        val sign = carrier.name.takeIf { it.length == 2 } ?: carrier.name.firstOrNull { it.isLetter() }?.uppercase() ?: "?"
        words.textSize = side * if (sign.length == 2) 0.4f else 0.54f
        val light = 0.2126f * (carrier.color shr 16 and 0xFF) + 0.7152f * (carrier.color shr 8 and 0xFF) + 0.0722f * (carrier.color and 0xFF) > 0.55f * 255
        write(c, sign, box.centerX(), box.centerY(), if (light) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), center = true)
    }

    /** Text with its middle at the height [y], in the size already set. */
    private fun write(c: Canvas, text: String, x: Float, y: Float, color: Int, center: Boolean) {
        words.color = color
        words.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
        c.drawText(text, x, y - (words.ascent() + words.descent()) / 2, words)
    }

    private companion object {
        val MAST: Path = PathParser.createPathFromPathData(
            "M4.9 16.1C1 12.2 1 5.8 4.9 1.9M7.8 4.7a6.14 6.14 0 0 0-.8 7.5M16.2 4.8c2 2 2.26 5.11.8 7.47M19.1 1.9a9.96 9.96 0 0 1 0 14.1M9.5 18h5M8 22l4-11 4 11M10 9a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        )
    }
}
