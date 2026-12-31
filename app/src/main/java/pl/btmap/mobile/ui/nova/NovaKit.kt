package pl.btmap.mobile.ui.nova

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.btmap.core.model.Band
import pl.btmap.core.model.Rat
import pl.btmap.mobile.ui.figure
import pl.btmap.mobile.ui.pressScale
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.theme.Manrope
import pl.btmap.mobile.ui.theme.NovaSurfaces
import pl.btmap.mobile.ui.theme.Palette

/** Building blocks of the new look. Only used while it is on, so palette and surfaces are there. */
internal val nova: NovaSurfaces @Composable get() = Btmap.colors.surfaces!!
internal val tones: Palette @Composable get() = Btmap.colors.palette!!

internal val NovaEase = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

/** "−92": a real minus sign, as wide as a digit. */
internal fun signed(v: Int?, tenths: Int? = null): String = figure(v, tenths)?.replace('-', '−') ?: "—"

/** Tile on a dark surface tinted with a network's colour, and its text. */
@Composable
internal fun Palette.tile(): Pair<Color, Color> = if (Btmap.colors.isDark) container to light else light to dark

internal fun text(size: Double, weight: FontWeight = FontWeight.Medium, spacing: Double = 0.0, line: Double = 1.25) = TextStyle(
    fontFamily = Manrope, fontSize = size.sp, fontWeight = weight, letterSpacing = spacing.sp, lineHeight = (size * line).sp,
    fontFeatureSettings = "tnum",
)

/** Corners of a row in a stack of rows: large at the ends, small between them. */
internal fun stackShape(index: Int, count: Int, large: Dp = 26.dp, small: Dp = 10.dp): Shape {
    val top = if (index == 0) large else small
    val bottom = if (index == count - 1) large else small
    return RoundedCornerShape(top, top, bottom, bottom)
}

internal fun rowShape(index: Int, count: Int, large: Dp = 26.dp, small: Dp = 12.dp): Shape {
    val start = if (index == 0) large else small
    val end = if (index == count - 1) large else small
    return RoundedCornerShape(topStart = start, topEnd = end, bottomEnd = end, bottomStart = start)
}

@Composable
internal fun Modifier.tap(shape: Shape? = null, enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return pressScale(interaction).then(if (shape != null) Modifier.clip(shape) else Modifier)
        .clickable(interaction, LocalIndication.current, enabled = enabled, onClick = onClick)
}

/** Choice with a pill that slides to the selected option. */
@Composable
internal fun <T> NovaSwitch(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    background: Color = nova.card,
    indicator: (T) -> Brush? = { null },
    onIndicator: Color = tones.on,
    icon: (@Composable (T, Boolean) -> Unit)? = null,
) {
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val inset = 5.dp
    BoxWithConstraints(modifier.fillMaxWidth().height(height).clip(CircleShape).background(background).padding(inset)) {
        val cell = maxWidth / options.size
        val x by animateDpAsState(cell * index, tween(500, easing = NovaEase), label = "switch")
        Box(Modifier.offset(x = x).width(cell).fillMaxHeight().clip(CircleShape).background(tones.base)) {
            // An option with its own colour fades over the previous one while the pill slides.
            options.forEach { (value, _) ->
                indicator(value)?.let { brush ->
                    val alpha by animateFloatAsState(if (value == selected) 1f else 0f, tween(350), label = "indicator")
                    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }.background(brush))
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, (value, label) ->
                val on = i == index
                val color by animateColorAsState(if (on) onIndicator else nova.text, tween(300), label = "switchText")
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .clickable(remember { MutableInteractionSource() }, null) { onSelect(value) }
                        .semantics { role = Role.Tab; this.selected = on },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    icon?.let { it(value, on); Spacer(Modifier.width(7.dp)) }
                    Text(label, style = text(if (height > 52.dp) 15.0 else 14.0, FontWeight.Bold), color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** On/off mark; the row around it takes the touch. */
@Composable
internal fun NovaToggle(on: Boolean, modifier: Modifier = Modifier) {
    val x by animateDpAsState(if (on) 27.dp else 5.dp, tween(350, easing = NovaEase), label = "toggle")
    val track by animateColorAsState(if (on) tones.base else nova.off, tween(300), label = "toggleTrack")
    val thumb by animateColorAsState(if (on) tones.on else Color.White, tween(300), label = "toggleThumb")
    Box(modifier.size(56.dp, 34.dp).clip(CircleShape).background(track).semantics { toggleableState = ToggleableState(on) }) {
        Box(Modifier.offset(x = x, y = 5.dp).size(24.dp).clip(CircleShape).background(thumb))
    }
}

@Composable
internal fun RoundButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, size: Dp = 56.dp, background: Color = nova.card, tint: Color = nova.text, shape: Shape = CircleShape, onClick: () -> Unit) {
    Box(
        modifier.size(size).tap(shape, onClick = onClick).background(background).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(if (size > 48.dp) 24.dp else 21.dp)) }
}

/** Row of a list: a tile, two lines of text and something at the end. */
@Composable
internal fun NovaRow(
    index: Int,
    count: Int,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    tile: (@Composable () -> Unit)? = null,
    titleLines: Int = 1,
    subtitleLines: Int = 1,
    onClick: (() -> Unit)? = null,
    end: @Composable RowScope.() -> Unit = {},
) {
    val shape = stackShape(index, count)
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.tap(shape, onClick = onClick) else Modifier.clip(shape))
            .background(nova.card)
            .heightIn(min = 70.dp)
            .padding(start = if (tile == null) 20.dp else 11.dp, end = 18.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tile?.let { it(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = text(16.0, FontWeight.Bold, -0.1), maxLines = titleLines, overflow = TextOverflow.Ellipsis)
            subtitle?.takeIf { it.isNotEmpty() }?.let {
                Text(it, style = text(13.5), color = nova.muted, maxLines = subtitleLines, overflow = TextOverflow.Ellipsis)
            }
        }
        end()
    }
}

/** Band in a list row, in the colour of its network when that matters. */
@Composable
internal fun BandTile(label: String, palette: Palette? = null, note: String? = null) {
    val (bg, fg) = palette?.tile() ?: (nova.raised to nova.text)
    Column(
        Modifier.size(58.dp, 48.dp).clip(RoundedCornerShape(17.dp)).background(bg),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        note?.let { Text(it, style = text(10.5, FontWeight.SemiBold, line = 1.1), color = fg.copy(alpha = 0.8f)) }
        Text(label, style = text(if (label.length > 4) 12.0 else 16.0, FontWeight.Bold, line = 1.15), color = fg, maxLines = 1)
    }
}

/** "B3", "n78" beside the megahertz; 2G has only those. */
internal fun bandNumber(band: Band?): String? = band?.takeIf { it.rat != Rat.GSM }?.shortName

@Composable
internal fun IconTile(icon: ImageVector) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(17.dp)).background(nova.raised), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = nova.text, modifier = Modifier.size(23.dp))
    }
}

@Composable
internal fun NovaTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 14.dp, end = 14.dp, top = 18.dp, bottom = 9.dp), style = text(19.0, FontWeight.Bold, -0.3))
}

/** Signal colours of the bars: the same in both themes, the number beside them carries the value. */
internal fun signalColor(dbm: Int): Color = when {
    dbm >= -95 -> Color(0xFF58DCA4)
    dbm >= -105 -> Color(0xFFF0D75C)
    dbm >= -112 -> Color(0xFFFFA95A)
    else -> Color(0xFFFF7A72)
}

internal fun signalLevel(dbm: Int): Int = when { dbm >= -85 -> 4; dbm >= -95 -> 3; dbm >= -105 -> 2; else -> 1 }

@Composable
internal fun SignalBars(dbm: Int?, modifier: Modifier = Modifier) {
    val off = nova.off
    Canvas(modifier.size(22.dp, 18.dp)) {
        val k = size.width / 22f
        for (i in 0..3) {
            val h = (5f + i * 4.2f) * k
            drawRoundRect(
                if (dbm != null && i < signalLevel(dbm)) signalColor(dbm) else off,
                Offset(i * 5.8f * k, size.height - h), Size(4f * k, h), CornerRadius(2f * k),
            )
        }
    }
}

/** The signal of the last minute: a smooth line on a tinted area, the present as a dot at its end. */
@Composable
internal fun SignalChart(points: List<Pair<Long, Int>>, now: Long, color: Color, modifier: Modifier = Modifier, spread: Dp = 52.dp) {
    val end by animateFloatAsState(points.lastOrNull()?.second?.toFloat() ?: 0f, tween(600, easing = NovaEase), label = "chartEnd")
    Canvas(modifier) {
        if (points.isEmpty()) return@Canvas
        val values = points.mapIndexed { i, p -> if (i == points.lastIndex) end else p.second.toFloat() }
        // At least 12 dB of height, so a steady signal does not look like a storm.
        val mid = (values.max() + values.min()) / 2
        val half = maxOf(6f, (values.max() - values.min()) / 2)
        val right = size.width - 28.dp.toPx()
        val top = 10.dp.toPx()
        fun at(i: Int) = Offset(
            right * (1f - (now - points[i].first).coerceIn(0, SignalHistory.WINDOW_MS) / SignalHistory.WINDOW_MS.toFloat()),
            top + (mid + half - values[i]) / (2 * half) * spread.toPx(),
        )
        val pts = points.indices.map(::at).toMutableList()
        pts[pts.lastIndex] = pts.last().copy(x = right)
        // Before the first sample the line stays level.
        if (pts.first().x > 0f) pts.add(0, Offset(0f, pts.first().y))
        val line = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val a = pts.getOrElse(i - 2) { pts[i - 1] }; val b = pts[i - 1]; val c = pts[i]; val d = pts.getOrElse(i + 1) { c }
                // Control points kept between their ends: samples are unevenly spaced in time.
                val c1 = Offset((b.x + (c.x - a.x) / 6).coerceIn(b.x, c.x), b.y + (c.y - a.y) / 6)
                val c2 = Offset((c.x - (d.x - b.x) / 6).coerceIn(b.x, c.x), c.y - (d.y - b.y) / 6)
                cubicTo(c1.x, c1.y, c2.x, c2.y, c.x, c.y)
            }
        }
        val area = Path().apply { addPath(line); lineTo(size.width, pts.last().y); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, color.copy(alpha = 0.16f))
        drawPath(line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(color.copy(alpha = 0.25f), 11.dp.toPx(), pts.last())
        drawCircle(color, 5.5.dp.toPx(), pts.last())
    }
}

/** Label over a value, for grids of figures. */
@Composable
internal fun Figure(label: String, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
    Column(modifier) {
        Text(label, style = text(13.0), color = nova.muted, maxLines = 1)
        value()
    }
}

@Composable
internal fun FigureText(value: String, size: Double = 17.0) {
    Text(
        value, style = text(if (value.length > 9) size - 2.5 else size, FontWeight.Bold, -0.2), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun NovaButton(label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, onClick: () -> Unit) {
    val bg = if (primary) (if (Btmap.colors.isDark) tones.light else tones.base) else nova.raised
    val fg = if (primary) (if (Btmap.colors.isDark) tones.dark else tones.on) else nova.text
    Row(
        modifier.height(52.dp).tap(CircleShape, onClick = onClick).background(bg).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(9.dp)) }
        Text(label, style = text(15.5, FontWeight.Bold), color = fg, maxLines = 1)
    }
}

/** Button inside a card of the settings. */
@Composable
internal fun NovaAction(label: String, enabled: Boolean = true, primary: Boolean = false, danger: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val dark = Btmap.colors.isDark
    val bg = if (primary && enabled) (if (dark) tones.light else tones.base) else nova.raised
    val fg = when {
        !enabled -> nova.muted
        danger -> Btmap.colors.bad
        primary -> if (dark) tones.dark else tones.on
        else -> nova.text
    }
    Box(
        modifier.heightIn(min = 46.dp).tap(CircleShape, enabled = enabled, onClick = onClick).background(bg).padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = text(14.5, FontWeight.Bold), color = fg, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
}
