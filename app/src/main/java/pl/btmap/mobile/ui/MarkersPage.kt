package pl.btmap.mobile.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import pl.btmap.mobile.R
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.settings.MarkerShape
import pl.btmap.mobile.settings.MarkerSize
import pl.btmap.mobile.settings.MarkerStyle
import pl.btmap.mobile.settings.MarkerText
import pl.btmap.mobile.ui.nova.Choice
import pl.btmap.mobile.ui.nova.Setting
import pl.btmap.mobile.ui.nova.SettingsStack
import pl.btmap.mobile.ui.nova.SwitchRow
import pl.btmap.mobile.ui.theme.Btmap

internal fun nameOf(shape: MarkerShape): String = when (shape) {
    MarkerShape.DOTS -> tr("Kropki", "Dots", "Точки")
    MarkerShape.PINS -> tr("Pinezki", "Pins", "Шпильки")
    MarkerShape.LABELS -> tr("Etykiety", "Labels", "Мітки")
    MarkerShape.SIGNS -> tr("Tabliczki", "Signs", "Таблички")
}

private fun hintOf(shape: MarkerShape): String = when (shape) {
    MarkerShape.DOTS -> tr("Kolor sieci", "Network colour", "Колір мережі")
    MarkerShape.PINS -> tr("Czubek wskazuje maszt", "The tip is the mast", "Вістря вказує щоглу")
    MarkerShape.LABELS -> tr("Numer stacji", "Station number", "Номер станції")
    MarkerShape.SIGNS -> tr("Logo, numer i pasma", "Logo, number, bands", "Логотип, номер, діапазони")
}

internal fun markersSummary(style: MarkerStyle, nova: Boolean): String {
    val shape = style.shapeIn(nova)
    return if (shape == MarkerShape.SIGNS) listOfNotNull(nameOf(shape), tr("numer", "number", "номер").takeIf { style.signNumber }, tr("pasma", "bands", "діапазони").takeIf { style.signBands }).joinToString(", ")
    else nameOf(shape) + if (shape == MarkerShape.LABELS || style.text == MarkerText.NONE) "" else tr(", z podpisem", ", with text", ", з підписом")
}

/** How stations look on the map: the same choices as in the settings of btmap.pl. */
@Composable
internal fun MarkersPage(style: MarkerStyle, onChange: ((MarkerStyle) -> MarkerStyle) -> Unit) {
    val shape = style.shapeIn(Btmap.colors.nova)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MarkerShape.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { s -> ShapeCard(s, style, s == shape, Modifier.weight(1f)) { onChange { it.copy(shape = s) } } }
            }
        }
        val rows = buildList<@Composable () -> Unit> {
            add {
                Pick(tr("Rozmiar", "Size", "Розмір"), MarkerSize.entries.map { it to when (it) { MarkerSize.SMALL -> tr("Małe", "Small", "Малі"); MarkerSize.NORMAL -> tr("Zwykłe", "Normal", "Звичайні"); MarkerSize.LARGE -> tr("Duże", "Large", "Великі") } }, style.size) { v -> onChange { it.copy(size = v) } }
            }
            val number = tr("Numer", "Number", "Номер")
            val full = tr("Numer i sieć", "With network", "Номер і мережа")
            when (shape) {
                MarkerShape.DOTS, MarkerShape.PINS -> add {
                    Pick(tr("Podpis pod stacją", "Text under the station", "Підпис під станцією"), listOf(MarkerText.NONE to tr("Brak", "None", "Немає"), MarkerText.ID to number, MarkerText.FULL to full), style.text) { v -> onChange { it.copy(text = v) } }
                }
                MarkerShape.LABELS -> add {
                    Pick(tr("Na etykiecie", "On the label", "На мітці"), listOf(MarkerText.ID to number, MarkerText.FULL to full), if (style.text == MarkerText.FULL) MarkerText.FULL else MarkerText.ID) { v -> onChange { it.copy(text = v) } }
                }
                MarkerShape.SIGNS -> {
                    add {
                        Pick(
                            tr("Ikona na tabliczce", "Icon on the sign", "Іконка на табличці"),
                            listOf(false to tr("Logo sieci", "Network logo", "Логотип мережі"), true to tr("Kolor statusu", "Status colour", "Колір статусу")), style.signState,
                            tr("Zielony: stacja potwierdzona w BTMap. Szary: tylko z rejestru lub pobranej bazy.", "Green: confirmed in BTMap. Grey: only from a registry or a downloaded database.", "Зелений: станцію підтверджено в BTMap. Сірий: лише з реєстру або завантаженої бази.").takeIf { style.signState },
                        ) { v -> onChange { it.copy(signState = v) } }
                    }
                    add { Toggle(tr("Numer stacji", "Station number", "Номер станції"), tr("eNB, a gdy go brak, kod stacji", "eNB, or the station's code when there is none", "eNB, а якщо його немає, код станції"), style.signNumber) { on -> onChange { it.copy(signNumber = on) } } }
                    add { Toggle(tr("Pasma", "Bands", "Діапазони"), "B3, B7, n78", style.signBands) { on -> onChange { it.copy(signBands = on) } } }
                }
            }
            add { Toggle(tr("Wysoki kontrast", "High contrast", "Високий контраст"), tr("Grubszy obrys, lepiej widoczny na mapie", "A thicker outline, easier to see on the map", "Товстіший контур, краще видно на карті"), style.contrast) { on -> onChange { it.copy(contrast = on) } } }
        }
        if (Btmap.colors.nova) SettingsStack(*rows.toTypedArray()) else Card { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { rows.forEach { it() } } }
        Text(
            tr("Podpisy, etykiety i tabliczki widać po przybliżeniu mapy. Z daleka zastępują je kropki.", "Texts, labels and signs show when the map is zoomed in. From far away dots stand in for them.", "Підписи, мітки й таблички видно, коли карту наближено. Здалеку їх замінюють точки."),
            Modifier.padding(horizontal = 20.dp, vertical = 2.dp), style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
        )
    }
}

@Composable
private fun <T> Pick(label: String, options: List<Pair<T, String>>, selected: T, hint: String? = null, onSelect: (T) -> Unit) {
    if (Btmap.colors.nova) Setting(label, hint) { Choice(options, selected, onSelect) }
    else Column { Label(label); Segmented(options, selected, onSelect); hint?.let { Hint(it) } }
}

@Composable
private fun Toggle(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) =
    if (Btmap.colors.nova) SwitchRow(title, hint, on, onChange = onChange) else ToggleRow(title, hint, on, onChange)

/** One look of the stations, drawn with the other choices the way the map draws it. */
@Composable
private fun ShapeCard(shape: MarkerShape, style: MarkerStyle, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Btmap.colors
    val ring by animateColorAsState(if (selected) colors.palette?.let { if (colors.isDark) it.light else it.base } ?: colors.accent else Color.Transparent, tween(300), label = "shape")
    val corner = RoundedCornerShape(26.dp)
    Column(
        modifier.clip(corner).selectable(selected, role = Role.RadioButton, onClick = onClick).background(colors.card).border(2.5.dp, ring, corner)
            .padding(start = 9.dp, end = 9.dp, top = 9.dp, bottom = 12.dp),
    ) {
        Preview(shape, style, Modifier.fillMaxWidth().height(118.dp).clip(RoundedCornerShape(18.dp)))
        Text(nameOf(shape), Modifier.padding(start = 6.dp, top = 9.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(hintOf(shape), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1)
    }
}

/** Made-up stations for the previews. */
private object Samples {
    private fun on(name: String, number: String, vararg bands: String) = MarkerCarrier(name, operatorArgb(name).toInt(), logoOf(name), number, bands.toList())
    private fun of(confirmed: Boolean, id: String, vararg carriers: MarkerCarrier) = Marker(carriers.map { it.color }, id, confirmed, carriers.toList())
    val orange = of(true, "45120", on("Orange", "45120", "B3", "B7", "n78"))
    val play = of(true, "3107", on("Play", "3107", "B3"))
    val shared = of(false, "20418", on("Plus", "20418", "B1"), on("T-Mobile", "45121", "B20"))
}

@Composable
private fun Preview(shape: MarkerShape, style: MarkerStyle, modifier: Modifier) {
    val context = LocalContext.current
    val painter = remember { MarkerPainter(context.resources, ResourcesCompat.getFont(context, R.font.manrope_bold)) }
    val ink = markerInk()
    val colors = Btmap.colors
    val ground = if (colors.isDark) Color(0xFF111116) else Color(0xFFECEAF2)
    val road = if (colors.isDark) Color(0xFF2A2A33) else Color.White
    Canvas(modifier) {
        roads(ground, road)
        fun spot(m: Marker, x: Float, y: Float) = MarkerPainter.Spot(m, size.width * x, size.height * y, selected = false)
        val spots = when (shape) {
            MarkerShape.DOTS, MarkerShape.PINS -> listOf(spot(Samples.orange, 0.24f, 0.42f), spot(Samples.shared, 0.55f, 0.68f), spot(Samples.play, 0.8f, 0.4f))
            MarkerShape.LABELS -> listOf(spot(Samples.orange, 0.36f, 0.3f), spot(Samples.shared, 0.56f, 0.7f))
            MarkerShape.SIGNS -> listOf(spot(Samples.orange, 0.5f, 0.5f))
        }
        drawIntoCanvas { painter.draw(it.nativeCanvas, spots, style, shape, 16.0, ink) }
    }
}

/** A piece of a map for the markers to stand on. */
private fun DrawScope.roads(ground: Color, road: Color) {
    drawRect(ground, size = Size(size.width, size.height))
    val w = 7.dp.toPx()
    drawLine(road, Offset(-w, size.height * 0.84f), Offset(size.width + w, size.height * 0.5f), w, StrokeCap.Round)
    drawLine(road, Offset(size.width * 0.3f, -w), Offset(size.width * 0.44f, size.height + w), w, StrokeCap.Round)
    drawLine(road, Offset(size.width * 0.72f, -w), Offset(size.width * 0.66f, size.height * 0.62f), w * 0.6f, StrokeCap.Round)
}
