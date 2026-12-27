package pl.btmap.mobile.ui.nova

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.Plmn
import pl.btmap.core.radio.Operator
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationName
import pl.btmap.mobile.i18n.Lang
import pl.btmap.mobile.i18n.plural
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.MapStation
import pl.btmap.mobile.ui.formatDistance
import pl.btmap.mobile.ui.navigateTo
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.theme.Palette
import pl.btmap.mobile.ui.theme.Palettes

/** A floating button over the map; [on] fills it with [fill]. */
@Composable
internal fun MapChip(
    onClick: (() -> Unit)?, on: Boolean = false, fill: Color = tones.base, onFill: Color = tones.on, square: Boolean = false, description: String? = null,
    content: @Composable RowScope.(Color) -> Unit,
) {
    val bg by animateColorAsState(if (on) fill else nova.floating, tween(250), label = "chip")
    val fg by animateColorAsState(if (on) onFill else nova.text, tween(250), label = "chipText")
    Row(
        Modifier.height(44.dp).then(if (square) Modifier.width(44.dp) else Modifier)
            .then(if (onClick != null) Modifier.tap(CircleShape, onClick = onClick) else Modifier.clip(CircleShape)).background(bg)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = if (square) 0.dp else 15.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) { content(fg) }
}

@Composable
internal fun ChipText(label: String, color: Color, bold: Boolean = true) =
    Text(label, style = text(14.5, if (bold) FontWeight.Bold else FontWeight.Medium), color = color, maxLines = 1)

@Composable
internal fun ChipIcon(icon: ImageVector, color: Color) = Icon(icon, null, Modifier.size(20.dp), tint = color)

/** The route shown on the map, with the older and newer one a tap away; opens the list of all. */
@Composable
internal fun RouteChips(
    shown: Boolean, km: Double?, index: Int, count: Int,
    onShow: () -> Unit, onHide: () -> Unit, onOlder: () -> Unit, onNewer: () -> Unit, onMenu: () -> Unit, end: @Composable RowScope.() -> Unit,
) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!shown) {
            MapChip(onShow) { c -> ChipIcon(NovaIcons.Route, c); Spacer(Modifier.width(9.dp)); ChipText(tr("Trasa", "Route"), c) }
        } else {
            MapChip(onMenu) { c ->
                ChipIcon(NovaIcons.Route, c)
                Spacer(Modifier.width(9.dp))
                ChipText(
                    when { km == null -> tr("Brak trasy", "No route yet"); index == 0 -> tr("Ostatnia trasa", "Latest route"); else -> tr("Trasa ${index + 1} wstecz", "Route ${index + 1} back", "Маршрут ${index + 1} назад") }, c,
                )
                km?.let { ChipText("  %.1f km".format(Lang.locale, it), nova.muted, false) }
            }
            if (index < count - 1) MapChip(onOlder, square = true, description = tr("Starsza trasa", "Older route")) { ChipIcon(NovaIcons.ChevronLeft, it) }
            if (index > 0) MapChip(onNewer, square = true, description = tr("Nowsza trasa", "Newer route")) { ChipIcon(NovaIcons.ChevronRight, it) }
            MapChip(onHide, square = true, description = tr("Ukryj trasę", "Hide the route")) { ChipIcon(NovaIcons.X, it) }
        }
        end()
    }
}

/** What the colours of the coverage map mean; [id] as btmap.pl knows it. */
enum class CoverageStyle(val id: String, private val pl: String, private val en: String) {
    NETWORK("network", "Sieć", "Network"), SIGNAL("signal", "Sygnał", "Signal"), TECH("tech", "Technologia", "Technology");

    val label: String get() = tr(pl, en)
}

class CoverageStep(val label: String, val color: Int)

/** The colours of the map with what each stands for. */
@Composable
internal fun CoverageScale(steps: List<CoverageStep>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        steps.forEach { step ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(3.dp)).background(Color(step.color)))
                Text(step.label, Modifier.padding(top = 3.dp), style = text(12.0, FontWeight.SemiBold), color = MaterialTheme.colorScheme.onSurface, maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Which network's coverage is on the map, of which band, and what it is coloured by. */
@Composable
internal fun CoverageChips(networks: List<Operator>, operator: String, onOperator: (String) -> Unit, bands: List<Pair<String, String>>, band: String, styles: Set<CoverageStyle>, style: CoverageStyle, onStyle: (CoverageStyle) -> Unit, onBand: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            networks.forEach { op ->
                val p = Palettes.of(op)
                MapChip({ onOperator(op.btmapName) }, op.btmapName == operator, p.base, p.on) { ChipText(op.btmapName, it) }
            }
        }
        if (styles.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CoverageStyle.entries.forEach { s -> MapChip({ onStyle(s) }, s == style, nova.text, nova.background) { ChipText(s.label, it) } }
        }
        if (bands.isNotEmpty() && (style != CoverageStyle.TECH || styles.isEmpty())) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (listOf("" to tr("Wszystkie", "All")) + bands).forEach { (key, label) ->
                MapChip({ onBand(key) }, key == band, nova.text, nova.background) { ChipText(label, it) }
            }
        }
    }
}

/** What the coloured area is, as on btmap.pl. */
@Composable
internal fun CoverageLegend(operator: Operator?, squares: Int?, note: String?, modifier: Modifier = Modifier, steps: List<CoverageStep> = emptyList(), hint: String? = null) {
    val color = operator?.let { Color(it.color) } ?: tones.base
    Row(modifier.clip(RoundedCornerShape(20.dp)).background(nova.floating).padding(start = 12.dp, end = 18.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) {
            Icon(NovaIcons.Signal, null, Modifier.size(22.dp), tint = Palettes.of(operator).on)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(tr("Zasięg od użytkowników", "Coverage from users"), style = text(14.5, FontWeight.Bold))
            Text(
                when {
                    squares == null -> tr("Wczytuję…", "Loading…")
                    squares == 0 -> tr("Brak jeszcze pomiarów tej sieci", "No measurements of this network yet")
                    else -> "%,d ".format(Lang.locale, squares).replace(',', ' ') + plural(squares, "kwadrat po 100 m", "kwadraty po 100 m", "kwadratów po 100 m", "square of 100 m", "squares of 100 m")
                },
                style = text(13.0), color = nova.muted,
            )
            note?.let { Text(it, style = text(12.0), color = nova.muted) }
            if (steps.isNotEmpty()) CoverageScale(steps, Modifier.padding(top = 9.dp))
            hint?.let { Text(it, Modifier.padding(top = 5.dp), style = text(12.0), color = nova.muted) }
        }
    }
}

@Composable
internal fun MapNote(text: String) {
    Text(text, Modifier.clip(RoundedCornerShape(18.dp)).background(nova.floating).padding(horizontal = 15.dp, vertical = 10.dp), style = text(13.5), color = nova.muted)
}

@Composable
internal fun AddStationButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(58.dp).tap(RoundedCornerShape(20.dp), onClick = onClick).background(tones.base).padding(start = 17.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(NovaIcons.Plus, null, Modifier.size(24.dp), tint = tones.on)
        Text(tr("Dodaj stację", "Add station"), style = text(16.0, FontWeight.Bold), color = tones.on)
    }
}

private data class StationCard(val title: String, val subtitle: String, val palette: Palette, val bands: List<String>)

private fun cardOf(st: MapStation, fix: GeoFix?): StationCard {
    val away = fix?.let { formatDistance(Geo.distanceMeters(it.lat, it.lng, st.lat, st.lng)) }?.let { tr("$it stąd", "$it away", "$it звідси") }
    val tower = st.towers.firstOrNull()
    if (tower != null) {
        val operators = st.towers.flatMap { it.operators }.distinctBy { it.name }
        val op = operators.firstOrNull()
        val bands = st.towers.flatMap { t -> t.operators.flatMap { it.bands } }.map { it.band }.distinct()
        return StationCard(
            StationName.of(tower.address).title.ifEmpty { tower.stationId ?: tr("Stacja", "Station") },
            listOfNotNull(operators.joinToString(" + ") { it.name }.ifEmpty { null }, (tower.stationId ?: op?.stationIds?.firstOrNull()).takeIf { st.towers.size == 1 }, away).joinToString(", "),
            Palettes.of(op?.name, op?.color), bands.sortedBy { it.filter(Char::isDigit).toIntOrNull() ?: 0 },
        )
    }
    val site = st.site
    val operators = site?.mncs.orEmpty().sorted().mapNotNull { Operators.byPlmn(Plmn("260", "%02d".format(it))) }
    return StationCard(
        site?.let { StationName.of(it.name).title } ?: tr("Stacja", "Station"),
        listOfNotNull(operators.joinToString(" + ") { it.displayName }.ifEmpty { null }, site?.stationId, away).joinToString(", "), Palettes.of(operators.firstOrNull()), emptyList(),
    )
}

/** The touched station in short, over the map; the whole of it one tap further. */
@Composable
internal fun StationPreview(station: MapStation?, fix: GeoFix?, modifier: Modifier = Modifier, onClose: () -> Unit, onDetails: () -> Unit) {
    // Stays drawn while it slides away.
    var last by remember { mutableStateOf(station) }
    if (station != null) last = station
    AnimatedVisibility(
        station != null, modifier,
        enter = slideInVertically(tween(450, easing = NovaEase)) { it } + fadeIn(tween(200)), exit = slideOutVertically(tween(300, easing = NovaEase)) { it } + fadeOut(tween(250)),
    ) {
        val st = last ?: return@AnimatedVisibility
        val card = remember(st, fix) { cardOf(st, fix) }
        val context: Context = LocalContext.current
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp)).background(nova.card).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(19.dp)).background(card.palette.base), contentAlignment = Alignment.Center) {
                    Icon(NovaIcons.RadioTower, null, Modifier.size(27.dp), tint = card.palette.on)
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(card.title, style = text(20.0, FontWeight.Bold, -0.4, 1.2), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(card.subtitle, style = text(14.0), color = nova.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                RoundButton(NovaIcons.X, tr("Zamknij", "Close"), Modifier.align(Alignment.Top), 44.dp, nova.raised, onClick = onClose)
            }
            if (card.bands.isNotEmpty()) Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val shown = card.bands.take(6)
                shown.forEachIndexed { i, b ->
                    Box(Modifier.weight(1f).height(38.dp).clip(rowShape(i, shown.size, 19.dp, 9.dp)).background(nova.raised), contentAlignment = Alignment.Center) {
                        Text(b, style = text(if (shown.size > 5) 13.0 else 14.5, FontWeight.Bold), textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NovaButton(tr("Prowadź", "Directions"), Modifier.weight(1f), NovaIcons.Navigation, primary = true) { navigateTo(context, st.lat, st.lng) }
                NovaButton(tr("Szczegóły", "Details"), Modifier.weight(1f), onClick = onDetails)
            }
        }
    }
}
