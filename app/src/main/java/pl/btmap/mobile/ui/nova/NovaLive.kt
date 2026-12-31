package pl.btmap.mobile.ui.nova

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.btmap.core.LiveState
import pl.btmap.core.api.NodeKey
import pl.btmap.core.api.Station
import pl.btmap.core.location.Geo
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationName
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.i18n.translateMessage
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.ui.DbChanges
import pl.btmap.mobile.ui.FineSignals
import pl.btmap.mobile.ui.IssueList
import pl.btmap.mobile.ui.carrierCell
import pl.btmap.mobile.ui.carrierKey
import pl.btmap.mobile.ui.channelLabel
import pl.btmap.mobile.ui.fineOf
import pl.btmap.mobile.ui.formatDistance
import pl.btmap.mobile.ui.matchNote
import pl.btmap.mobile.ui.mimoRows
import pl.btmap.mobile.ui.physicalLabel
import pl.btmap.mobile.ui.text as issueText
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.theme.Palette
import pl.btmap.mobile.ui.theme.Palettes
import pl.btmap.mobile.ui.wholeDbm
import pl.btmap.modem.qualcomm.FineSignal

/** [Settings.liveSlot]: both SIMs side by side. */
internal const val BOTH = -1

/** What the Live screen shows: a slot, or [BOTH]. */
internal fun liveView(liveSlot: Int?, sims: List<SimState>): Int = when {
    sims.size < 2 -> sims.firstOrNull()?.slotIndex ?: 0
    liveSlot == BOTH || sims.any { it.slotIndex == liveSlot } -> liveSlot!!
    else -> (sims.firstOrNull { it.isDataSim } ?: sims.first()).slotIndex
}

/** The colour stays when the network is lost: the SIM still belongs to its operator. */
internal val SimState.palette: Palette get() = Palettes.of(operator ?: simPlmn?.let(Operators::byPlmn))
internal val SimState.networkName: String get() = Operators.displayName(registeredPlmn ?: simPlmn, networkOperatorName ?: simName)

/** The colour of the whole app: the chosen SIM's network, none for both. */
internal fun appPalette(liveSlot: Int?, sims: List<SimState>): Palette {
    val view = liveView(liveSlot, sims)
    return if (view == BOTH) Palettes.NEUTRAL else sims.firstOrNull { it.slotIndex == view }?.palette ?: Palettes.NEUTRAL
}

internal fun mhz(khz: Int): String = (if (khz % 1000 == 0) "${khz / 1000}" else "%.1f".format(khz / 1000.0)) + " MHz"

/** The station of a cell as the big card names it, or what is known instead. */
internal data class Place(val title: String, val town: String?, val meters: Int?, val note: String?, val station: Station?, val bearing: Float?) {
    /** "Warszawa, 650 m stąd" */
    val subtitle: String get() = listOfNotNull(town, meters?.let(::away), note).joinToString(", ")
}

private fun away(m: Int) = formatDistance(m).let { tr("$it stąd", "$it away", "$it звідси") }

internal fun placeOf(cell: Cell, sim: SimState, state: LiveState): Place {
    // A 5G leg without a gNB number is matched by its channel, PCI and place.
    val match = if (NodeKey.of(cell) != null) null
        else state.neighbourOf(cell, sim.registeredPlmn ?: sim.simPlmn, sim.primary.takeIf { cell.role == CellRole.SECONDARY })?.takeIf { it.likely }
    val station = match?.station ?: state.stationOf(cell)
    if (station == null) {
        val id = cell.identity
        val title = id.nodeId?.let { nodeLabel(id.rat) + " $it" } ?: id.physicalId?.let { "${physicalLabel(id.rat)} $it" } ?: id.cid?.let { "CI $it" } ?: sim.networkName
        val why = when {
            NodeKey.of(cell) == null -> null
            state.isLookedUp(cell) -> tr("Nie ma jej jeszcze w bazie", "Not in the database yet")
            state.lookupFailed(cell) -> tr("Brak połączenia z btmap.pl", "No connection to btmap.pl")
            else -> tr("Szukam stacji…", "Looking up the station…")
        }
        return Place(title, null, null, why, null, null)
    }
    val name = StationName.of(station.address)
    val fix = state.fix
    return Place(
        name.title, name.town, fix?.let { Geo.distanceMeters(it.lat, it.lng, station.lat, station.lng) }, matchNote(match), station,
        fix?.let { Geo.bearing(it.lat, it.lng, station.lat, station.lng).toFloat() },
    )
}

internal fun nodeLabel(rat: Rat) = when (rat) { Rat.NR -> "gNB"; Rat.LTE -> "eNB"; Rat.WCDMA -> "RNC"; Rat.GSM -> "BTS" }

@Composable
internal fun NovaLive(live: LiveState, settings: Settings, onSettingsChange: ((Settings) -> Settings) -> Unit, stationUrl: (Station) -> String, showModem: Boolean) {
    // Paused: the picture of the moment, while measuring goes on underneath.
    var frozen by remember { mutableStateOf<LiveState?>(null) }
    FineSignals(paused = frozen != null) {
        LiveSheet(live, frozen, { frozen = if (frozen == null) live else null }, settings, onSettingsChange, stationUrl, showModem)
    }
}

@Composable
private fun LiveSheet(
    live: LiveState, frozen: LiveState?, onPause: () -> Unit, settings: Settings, onSettingsChange: ((Settings) -> Settings) -> Unit, stationUrl: (Station) -> String, showModem: Boolean,
) {
    val state = frozen ?: live
    val sims = state.snapshot.sims
    val view = liveView(settings.liveSlot, sims)
    val shown = if (view == BOTH) sims else sims.filter { it.slotIndex == view }
    val context = LocalContext.current
    val open: (Station) -> Unit = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stationUrl(it)))) }

    val bar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val top = bar + 8.dp
    val sheet = top + 56.dp + 164.dp
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    val threshold = with(density) { (if (view == BOTH) 175 else 215).dp.toPx() }
    val compact by remember(threshold) { derivedStateOf { scroll.value > threshold } }

    // Figures this large need no further enlarging; the rest of the text still grows a little.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Box(Modifier.fillMaxSize()) {
            val served = shown.mapNotNull { sim ->
                val cell = sim.primary ?: return@mapNotNull null
                placeOf(cell, sim, state).station?.let { Served(it.lat, it.lng, cell.taDistanceMeters, sim.palette) }
            }
            val heard = shown.flatMap { sim ->
                sim.neighbours.mapNotNull { n ->
                    val dbm = n.signal.mainDbm ?: return@mapNotNull null
                    val station = placeOf(n, sim, state).station ?: return@mapNotNull null
                    if (served.any { it.lat == station.lat && it.lng == station.lng }) null else HeardAt(station.lat, station.lng, signalColor(dbm).toArgb())
                }
            }.distinctBy { it.lat to it.lng }
            LiveMap(state.fix, served, heard, top + 56.dp, sheet, Modifier.fillMaxWidth().height(sheet + 60.dp))
            Text(
                "© OpenStreetMap", Modifier.align(Alignment.TopEnd).offset(y = sheet - 20.dp).padding(end = 16.dp),
                style = text(9.5).copy(shadow = Shadow(nova.background, Offset.Zero, 8f)), color = nova.muted,
            )
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                // The controls stay in place while the sheet slides over them. They are in here all the same:
                // the scrolling column covers the screen and would take every touch meant for them.
                Box(Modifier.fillMaxWidth().height(sheet - 6.dp)) {
                    TopControls(
                        sims, view, frozen != null,
                        Modifier.graphicsLayer { translationY = scroll.value.toFloat() }.padding(start = 12.dp, end = 12.dp, top = top),
                        onView = { slot -> onSettingsChange { it.copy(liveSlot = slot) } }, onPause = onPause,
                    )
                }
                AnimatedContent(
                    view,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp)).background(nova.background)
                        // A touch on the sheet does not reach the controls it covers.
                        .pointerInput(Unit) {}
                        // Never shorter than the screen, so the map does not show below a short sheet.
                        .heightIn(min = with(density) { context.resources.displayMetrics.heightPixels.toDp() }),
                    transitionSpec = { (fadeIn(tween(300)) + slideInVertically(tween(450, easing = NovaEase)) { it / 40 }) togetherWith fadeOut(tween(120)) },
                    label = "sims",
                ) { target ->
                    Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 20.dp)) {
                        val those = if (target == BOTH) sims else sims.filter { it.slotIndex == target }
                        when {
                            those.isEmpty() -> Waiting(state.running)
                            those.size == 1 -> OneSim(those[0], state, settings, open, showModem, frozen != null)
                            else -> BothSims(those, state, settings, open, showModem)
                        }
                    }
                }
            }
            AnimatedVisibility(
                compact && shown.isNotEmpty(), enter = slideInVertically(tween(450, easing = NovaEase)) { -it }, exit = slideOutVertically(tween(350, easing = NovaEase)) { -it },
            ) { CompactHeader(shown, state, bar, open) }
        }
    }
    StatusBarIcons(onColour = if (compact && shown.isNotEmpty()) shown.last().palette.on else null)
}

@Composable
private fun Waiting(running: Boolean) {
    Box(Modifier.fillMaxWidth().height(264.dp).clip(RoundedCornerShape(38.dp)).background(nova.card).padding(24.dp)) {
        Text(
            if (running) tr("Czekam na dane z modemu…", "Waiting for modem data…") else tr("Monitor zatrzymany", "Monitor stopped"),
            style = text(23.0, FontWeight.Bold, -0.4),
        )
    }
}

// ---- SIM switch ----------------------------------------------------------------------------

private val SimShape by lazy {
    androidx.compose.ui.graphics.vector.ImageVector.Builder(defaultWidth = 19.dp, defaultHeight = 23.dp, viewportWidth = 19f, viewportHeight = 23f)
        .addPath(
            androidx.compose.ui.graphics.vector.addPathNodes("M4 1h7.5a3 3 0 0 1 2.1.9l3.5 3.5a3 3 0 0 1 .9 2.1V19a3 3 0 0 1-3 3H4a3 3 0 0 1-3-3V4a3 3 0 0 1 3-3z"),
            fill = SolidColor(Color.Black),
        ).build()
}

/** A SIM card with its number. */
@Composable
private fun SimBadge(number: Int, card: Color, digit: Color) {
    Box(contentAlignment = Alignment.Center) {
        Icon(SimShape, null, Modifier.size(19.dp, 23.dp), tint = card)
        Text("$number", Modifier.padding(top = 1.dp), style = text(12.5, FontWeight.Bold), color = digit)
    }
}

@Composable
private fun BothBadge(first: Color, second: Color, gap: Color) {
    Box(Modifier.size(29.dp, 23.dp)) {
        Box(Modifier.padding(top = 1.dp).size(16.dp, 21.dp).clip(RoundedCornerShape(4.dp)).background(first))
        Box(Modifier.offset(x = 9.5.dp).size(19.5.dp, 23.dp).clip(RoundedCornerShape(6.dp)).background(gap))
        Box(Modifier.offset(x = 12.dp, y = 1.dp).size(16.dp, 21.dp).clip(RoundedCornerShape(4.dp)).background(second))
    }
}

@Composable
private fun TopControls(sims: List<SimState>, view: Int, paused: Boolean, modifier: Modifier, onView: (Int) -> Unit, onPause: () -> Unit) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val dark = Btmap.colors.isDark
        if (sims.size > 1) {
            val a = sims[0].palette
            val b = sims[1].palette
            NovaSwitch(
                options = sims.take(2).map { it.slotIndex to it.networkName } + (BOTH to tr("Obie", "Both")),
                selected = view, onSelect = onView, modifier = Modifier.weight(1f), background = nova.floating,
                indicator = { v ->
                    if (v == BOTH) Brush.linearGradient(0f to a.base, 0.495f to a.base, 0.505f to b.base, 1f to b.base, start = Offset(0f, 0f), end = Offset(260f, 70f))
                    else SolidColor(sims.first { it.slotIndex == v }.palette.base)
                },
                onIndicator = if (view == BOTH) b.on else sims.firstOrNull { it.slotIndex == view }?.palette?.on ?: Color.White,
                icon = { v, on ->
                    if (v == BOTH) BothBadge(if (on) a.on else if (dark) a.light else a.base, if (on) b.on else if (dark) b.light else b.base, if (on) a.base else nova.card)
                    else sims.first { it.slotIndex == v }.let { s ->
                        val p = s.palette
                        SimBadge(s.slotIndex + 1, if (on) p.on else if (dark) p.light else p.base, if (on) p.base else if (dark) p.dark else p.on)
                    }
                },
            )
        } else {
            sims.firstOrNull()?.let { sim ->
                Row(
                    Modifier.height(56.dp).clip(CircleShape).background(nova.floating).padding(5.dp).clip(CircleShape).background(sim.palette.base).padding(horizontal = 20.dp).height(46.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { Text(sim.networkName, style = text(15.5, FontWeight.Bold), color = sim.palette.on, maxLines = 1) }
            }
            Spacer(Modifier.weight(1f))
        }
        RoundButton(
            if (paused) NovaIcons.Play else NovaIcons.Pause, if (paused) tr("Wznów", "Resume") else tr("Wstrzymaj", "Pause"),
            background = if (paused) nova.text else nova.floating, tint = if (paused) nova.background else nova.text, onClick = onPause,
        )
    }
}

// ---- The large card ------------------------------------------------------------------------

@Composable
private fun GoButton(bearing: Float, palette: Palette, size: Dp) {
    // The short way round, also across north.
    var turn by remember { mutableStateOf(bearing) }
    val step = ((bearing - turn) % 360 + 540) % 360 - 180
    if (step != 0f) turn += step
    val angle by animateFloatAsState(turn, tween(500, easing = NovaEase), label = "bearing")
    Box(Modifier.size(size).clip(CircleShape).background(palette.on), contentAlignment = Alignment.Center) {
        Icon(NovaIcons.Arrow, tr("Kierunek do stacji", "Direction to the station"), Modifier.size(24.dp).rotate(angle), tint = palette.base)
    }
}

/** "−92": counts to the new value instead of swapping digits. */
@Composable
private fun Dbm(value: Int?, size: Double, spacing: Double, color: Color, modifier: Modifier = Modifier, tenths: Int? = null) {
    val shown by animateIntAsState(value ?: 0, tween(500, easing = NovaEase), label = "dbm")
    val whole = text(size, FontWeight.SemiBold, spacing, 1.0)
    // Tenths are small: the whole number is what is read from afar.
    val full = tenths?.let { signed(value, it) }
    Text(
        if (value == null) AnnotatedString("—") else if (full == null) AnnotatedString(signed(shown)) else buildAnnotatedString {
            append(full.dropLast(2))
            withStyle(SpanStyle(fontSize = whole.fontSize * 0.42f, letterSpacing = 0.sp)) { append(full.takeLast(2)) }
        },
        modifier, style = whole, color = color, maxLines = 1, softWrap = false,
    )
}

@Composable
private fun Hero(sim: SimState, state: LiveState, shape: Shape, modifier: Modifier, duo: Boolean, paused: Boolean, open: (Station) -> Unit) {
    val p = sim.palette
    val cell = sim.primary
    val place = cell?.let { placeOf(it, sim, state) }
        ?: Place(sim.issues.maxByOrNull { it.kind.severe }?.issueText() ?: tr("Brak zasięgu", "No service"), sim.networkName, null, null, null, null)
    val fine = cell?.let { fineOf(sim, it) }
    val dbm = wholeDbm(cell, fine)
    val tenths = fine?.rsrp
    val station = place.station
    BoxWithConstraints(
        modifier.height(if (duo) 248.dp else 264.dp).then(if (station != null) Modifier.tap(shape) { open(station) } else Modifier.clip(shape)).background(p.base),
    ) {
        // Drawn for a 374 dp card (185 dp for one of two); narrower screens get smaller figures.
        val k = (maxWidth / (if (duo) 185.dp else 374.dp)).coerceIn(0.7f, 1f).toDouble()
        val long = dbm != null && dbm <= -100
        SignalChart(
            SignalHistory.of(sim.subscriptionId).filter { it.first <= sim.updatedAtMillis }, sim.updatedAtMillis, p.on,
            // Low enough for its line never to cross the number.
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(84.dp), if (duo) 30.dp else 40.dp,
        )
        Row(Modifier.padding(start = if (duo) 18.dp else 24.dp, end = if (duo) 14.dp else 18.dp, top = 20.dp)) {
            Column(Modifier.weight(1f)) {
                Text(place.title, style = text(if (duo) 17.5 else 23.0, FontWeight.Bold, -0.4, 1.2), color = p.on, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (duo) place.meters?.let(::away) ?: place.note ?: place.town.orEmpty() else place.subtitle,
                    Modifier.padding(top = 3.dp), style = text(if (duo) 14.0 else 15.0), color = p.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!duo && place.bearing != null) { Spacer(Modifier.width(12.dp)); GoButton(place.bearing, p, 50.dp) }
        }
        Row(Modifier.padding(start = if (duo) 15.dp else 20.dp, top = if (duo) 74.dp else 72.dp)) {
            if (duo) Dbm(dbm, (if (tenths == null) (if (long) 56.0 else 68.0) else if (long) 42.0 else 58.0) * k, if (long) -3.6 else -4.5, p.on, Modifier.alignByBaseline(), tenths)
            else Dbm(dbm, (if (long) 86.0 else 104.0) * k, if (long) -5.6 else -7.0, p.on, Modifier.alignByBaseline(), tenths)
            Text("dBm", Modifier.alignByBaseline().padding(start = if (duo) 7.dp else 13.dp), style = text(if (duo) 14.0 else 19.0, FontWeight.SemiBold), color = p.soft, maxLines = 1, softWrap = false)
        }
        val net = sim.mode.label
        val width = sim.totalBandwidthKhz.takeIf { it > 0 }?.let(::mhz)
        if (duo) {
            Row(Modifier.padding(start = 18.dp, top = 146.dp)) {
                Text(net, style = text(15.0, FontWeight.Bold), color = p.on)
                width?.let { Text(" $it", style = text(15.0), color = p.soft, maxLines = 1) }
            }
        } else {
            Column(Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 106.dp), horizontalAlignment = Alignment.End) {
                Text(net, style = text((if (net.length > 4) 20.0 else 26.0) * k, FontWeight.Bold, -0.5, 1.1), color = p.on)
                width?.let { Text(it, style = text(15.0), color = p.soft) }
            }
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(tr("minutę temu", "a minute ago"), style = text(13.0, FontWeight.SemiBold), color = p.on)
                Text(if (paused) tr("wstrzymane", "paused") else tr("teraz", "now"), style = text(13.0, FontWeight.SemiBold), color = p.on)
            }
        }
    }
}

/** Shown once the large card has scrolled away: the signal and its station, over the status bar. */
@Composable
private fun CompactHeader(sims: List<SimState>, state: LiveState, bar: Dp, open: (Station) -> Unit) {
    val duo = sims.size > 1
    val outer = RoundedCornerShape(bottomStart = 34.dp, bottomEnd = 34.dp)
    Row(Modifier.fillMaxWidth().background(nova.background, outer).padding(bottom = 6.dp).clip(outer).background(nova.background), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        sims.forEach { sim ->
            val p = sim.palette
            val place = sim.primary?.let { placeOf(it, sim, state) }
            Row(
                Modifier.weight(1f).height(bar + 76.dp).tap(androidx.compose.ui.graphics.RectangleShape, enabled = place?.station != null) { place?.station?.let(open) }
                    .background(p.base).padding(top = bar, start = if (duo) 16.dp else 24.dp, end = if (duo) 8.dp else 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dbm = sim.primary?.let { wholeDbm(it, fineOf(sim, it)) }
                Dbm(dbm, if (duo) (if ((dbm ?: 0) <= -100) 27.0 else 32.0) else 44.0, if (duo) -1.6 else -2.5, p.on)
                Column(Modifier.weight(1f).padding(horizontal = if (duo) 9.dp else 16.dp)) {
                    Text(place?.title ?: sim.networkName, style = text(if (duo) 13.5 else 17.0, FontWeight.Bold), color = p.on, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(sim.mode.label, sim.totalBandwidthKhz.takeIf { it > 0 }?.let(::mhz)).joinToString(", "),
                        style = text(if (duo) 12.5 else 14.0), color = p.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!duo) place?.bearing?.let { GoButton(it, p, 46.dp) }
            }
        }
    }
}

// ---- One SIM -------------------------------------------------------------------------------

private data class Measure(val label: String, val value: String, val unit: String)

/** Quality figures of the serving cell beside its power. */
private fun measuresOf(cell: Cell, fine: FineSignal?): List<Measure> {
    val s = cell.signal
    fun m(label: String, v: Int?, unit: String, tenths: Int? = null) = Measure(label, signed(v, tenths), if (v == null && tenths == null) "" else unit)
    val ta = s.timingAdvance ?: s.timingAdvanceMicros
    val taRow = Measure("TA", ta?.toString() ?: cell.taDistanceMeters?.let(::formatDistance) ?: "—", if (ta != null) cell.taDistanceMeters?.let(::formatDistance).orEmpty() else "")
    return when (cell.rat) {
        Rat.NR -> listOf(m("SINR", s.ssSinr, "dB", fine?.sinr), m("RSRQ", s.ssRsrq, "dB", fine?.rsrq), taRow)
        Rat.LTE -> listOf(m("SINR", s.snr, "dB", fine?.sinr), m("RSRQ", s.rsrq, "dB", fine?.rsrq), taRow)
        Rat.WCDMA -> listOf(m("Ec/No", s.ecno, "dB"), taRow)
        Rat.GSM -> listOf(m("BER", s.ber, ""), taRow)
    }
}

@Composable
private fun OneSim(sim: SimState, state: LiveState, settings: Settings, open: (Station) -> Unit, showModem: Boolean, paused: Boolean) {
    Hero(sim, state, RoundedCornerShape(38.dp), Modifier.fillMaxWidth(), false, paused, open)
    Troubles(sim)
    val primary = sim.primary ?: return
    val measures = measuresOf(primary, fineOf(sim, primary))
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        measures.forEachIndexed { i, (label, value, unit) ->
            Column(Modifier.weight(1f).clip(rowShape(i, measures.size, small = 10.dp)).background(nova.card).padding(start = if (i == 0) 20.dp else 14.dp, end = 8.dp, top = 10.dp, bottom = 11.dp)) {
                Text(label, style = text(13.0), color = nova.muted)
                Row {
                    Text(value, Modifier.alignByBaseline(), style = text(26.0, FontWeight.Bold, -0.6, 1.15), maxLines = 1)
                    if (unit.isNotEmpty()) Text(unit, Modifier.alignByBaseline().padding(start = 4.dp), style = text(13.0), color = nova.muted, maxLines = 1, softWrap = false)
                }
            }
        }
    }

    val carriers = state.carriersOf(sim)
    // The selected carrier follows its band (channel), so it stays selected when PCell and SCell swap.
    var selectedKey by rememberSaveable(sim.subscriptionId) { mutableStateOf<String?>(null) }
    val selected = carriers.firstOrNull { carrierKey(it) == selectedKey } ?: carriers.firstOrNull()
    if (carriers.isNotEmpty()) {
        Row(verticalAlignment = Alignment.Bottom) {
            NovaTitle(tr("Pasma", "Bands"), Modifier.weight(1f))
            if (carriers.size > 1) Text(
                if (sim.carriersFromModem) tr("z modemu", "from the modem") else tr("szacunek", "estimate"),
                Modifier.padding(end = 14.dp, bottom = 10.dp), style = text(13.0), color = nova.muted,
            )
        }
        Bands(carriers, selected) { selectedKey = carrierKey(it) }
    }
    CellDetails(sim, selected, primary, state, open)
    Neighbours(listOf(sim), state, settings)
    if (showModem && sim.isDataSim) ModemSection()
}

@Composable
private fun Troubles(sim: SimState) {
    sim.error?.let { Text(translateMessage(it), Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), style = text(14.0), color = Btmap.colors.bad) }
    if (sim.issues.isNotEmpty()) IssueList(sim.issues, Modifier.padding(top = 8.dp))
}

private fun bandName(c: Carrier): String = c.band?.label ?: c.range?.label ?: "?"

/** One button per carrier, as wide as its share of the spectrum. */
@Composable
private fun Bands(carriers: List<Carrier>, selected: Carrier?, onSelect: (Carrier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 4.dp
        val floor = 98.dp
        val room = maxWidth - gap * (carriers.size - 1)
        val scrolls = floor * carriers.size > room
        val total = carriers.sumOf { maxOf(it.bandwidthKhz ?: 0, 1_000) }.toFloat()
        val spare = (room - floor * carriers.size).coerceAtLeast(0.dp)
        Row(if (scrolls) Modifier.horizontalScroll(rememberScrollState()) else Modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
            carriers.forEachIndexed { i, c ->
                val on = c === selected
                val width by animateDpAsState(if (scrolls) 100.dp else floor + spare * (maxOf(c.bandwidthKhz ?: 0, 1_000) / total), tween(450, easing = NovaEase), label = "bandWidth")
                val bg by animateColorAsState(if (on) tones.light else nova.card, tween(300), label = "bandBg")
                val fg by animateColorAsState(if (on) tones.dark else nova.text, tween(300), label = "bandFg")
                val start by animateDpAsState(if (on) 35.dp else if (i == 0) 26.dp else 12.dp, tween(400, easing = NovaEase), label = "bandStart")
                val end by animateDpAsState(if (on) 35.dp else if (i == carriers.lastIndex) 26.dp else 12.dp, tween(400, easing = NovaEase), label = "bandEnd")
                Column(
                    Modifier.width(width).height(70.dp).tap(RoundedCornerShape(topStart = start, bottomStart = start, topEnd = end, bottomEnd = end)) { onSelect(c) }
                        .background(bg).padding(start = if (on) 21.dp else 17.dp, end = 6.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row {
                        Text(bandName(c), Modifier.alignByBaseline(), style = text(if (bandName(c).length > 4) 15.0 else 19.0, FontWeight.Bold, -0.3, 1.2), color = fg, maxLines = 1, softWrap = false)
                        bandNumber(c.band)?.let { Text(it, Modifier.alignByBaseline().padding(start = 4.dp), style = text(12.5, FontWeight.Bold), color = if (on) fg else nova.muted, maxLines = 1, softWrap = false) }
                    }
                    Text(
                        listOfNotNull("5G".takeIf { c.rat == Rat.NR }, c.bandwidthLabel?.let { "$it MHz" }).joinToString(" "),
                        style = text(13.0), color = if (on) fg else nova.muted, maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

private data class Detail(val label: String, val value: String, val old: String? = null)

/** Everything that names the cell, MIMO and modulation right after its PCI. */
@Composable
private fun detailsOf(sim: SimState, carrier: Carrier?, cell: Cell, state: LiveState): List<Detail> {
    // The phone may name the channel and band in its list of carriers and not with the cell.
    val id = cell.identity.let { i ->
        if (carrier == null || carrier.rat != i.rat) i
        else i.copy(band = i.band ?: carrier.band, channel = i.channel ?: carrier.channel, physicalId = i.physicalId ?: carrier.physicalId)
    }
    val changed = DbChanges.of(id, state.dbCellOf(id))
    val s = cell.signal
    fun MutableList<Detail>.row(label: String, value: String?, old: String? = null) { if (value != null) add(Detail(label, value, old)) }
    val radio = mimoRows(sim, carrier)
    val rssi = fineOf(sim, cell)?.rssi
    return buildList {
        row(nodeLabel(id.rat), id.nodeId?.toString())
        row(tr("Komórka", "Cell"), id.localCellId?.toString() ?: id.cid?.takeIf { id.nodeId == null }?.toString())
        row(physicalLabel(id.rat), id.physicalId?.toString(), changed.pci)
        radio.forEach { (label, value) -> row(label, value) }
        row(if (id.rat == Rat.LTE || id.rat == Rat.NR) "TAC" else "LAC", id.areaCode?.toString(), changed.area)
        row(tr("Pasmo", "Band"), id.band?.shortName ?: carrier?.range?.label)
        row(channelLabel(id.rat), id.channel?.toString(), changed.channel)
        row(tr("Szerokość", "Width"), carrier?.bandwidthLabel?.let { "$it MHz" } ?: id.bandwidthKhz?.let(::mhz))
        row(tr("Pobieranie", "Downlink"), id.band?.downlinkMhz?.let { "%.1f MHz".format(it) })
        // Of an aggregated carrier the phone often only receives; the modem says so.
        row(tr("Wysyłanie", "Uplink"), if (carrier?.uplinkKhz == 0) tr("nie używa", "not used") else id.band?.uplinkMhz?.takeIf { it != id.band?.downlinkMhz }?.let { "%.1f MHz".format(it) })
        if (id.nodeId != null) row(if (id.rat == Rat.NR) "NCI" else "CI", id.cid?.toString())
        if (id.rat == Rat.LTE) row("RSSI", (s.rssi ?: rssi)?.let { signed(s.rssi, rssi) + " dBm" })
        if (id.rat == Rat.LTE) row("CQI", s.cqi?.takeIf { it > 0 }?.toString())
        if (id.rat == Rat.NR) row("CSI-RSRP", s.csiRsrp?.let { signed(it) + " dBm" })
    }
}

@Composable
private fun CellDetails(sim: SimState, carrier: Carrier?, primary: Cell, state: LiveState, open: (Station) -> Unit) {
    val cell = carrier?.let { carrierCell(it, primary) } ?: primary
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(nova.card)
            .animateContentSize(tween(350, easing = NovaEase)).padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(17.dp),
    ) {
        if (carrier != null && !carrier.isPrimary) SecondarySignal(carrier, cell, fineOf(sim, cell))
        detailsOf(sim, carrier, cell, state).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { d ->
                    Column(Modifier.weight(1f)) {
                        Row {
                            Text(d.label, style = text(13.0), color = nova.muted, maxLines = 1)
                            // The network now reports something else than the station database.
                            d.old?.let { Text(" $it", style = text(13.0).copy(textDecoration = TextDecoration.LineThrough), color = Btmap.colors.bad, maxLines = 1) }
                        }
                        FigureText(d.value)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val place = placeOf(cell, sim, state)
        place.station?.let { station ->
            Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(12.dp)) { open(station) }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Stacja", "Station"), style = text(13.0), color = nova.muted)
                    Text(station.address, style = text(15.5, FontWeight.Bold, -0.1, 1.3))
                    val more = listOfNotNull(station.stationId, station.bands.takeIf { it.isNotEmpty() }?.joinToString(" "), place.meters?.let(::formatDistance), place.note)
                    if (more.isNotEmpty()) Text(more.joinToString(", "), style = text(13.5), color = nova.muted)
                }
                Spacer(Modifier.width(10.dp))
                Icon(NovaIcons.ChevronRight, null, Modifier.size(20.dp), tint = nova.muted)
            }
        }
    }
}

/** Signal of a band other than the serving one; the modem measures these only now and then. */
@Composable
private fun SecondarySignal(carrier: Carrier, cell: Cell, fine: FineSignal?) {
    val dbm = wholeDbm(cell, fine)
    if (dbm == null) {
        val unnamed = carrier.band == null && carrier.source == CarrierSource.REPORTED
        Text(
            if (unnamed) tr("Ten telefon podaje dla tej nośnej tylko PCI, szerokość i zakres częstotliwości.", "For this carrier the phone gives only the PCI, bandwidth and frequency range.")
            else tr("Modem mierzy to pasmo co kilka sekund, wynik pojawi się tutaj.", "The modem measures this band every few seconds, the result will appear here."),
            style = text(14.0), color = nova.muted,
        )
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SignalBars(dbm)
        Text(signed(dbm, fine?.rsrp), Modifier.padding(start = 10.dp), style = text(26.0, FontWeight.Bold, -0.6, 1.1))
        Text(" dBm", style = text(13.0), color = nova.muted)
        Spacer(Modifier.weight(1f))
        val sinr = if (cell.rat == Rat.NR) cell.signal.ssSinr else cell.signal.snr
        val rsrq = if (cell.rat == Rat.NR) cell.signal.ssRsrq else cell.signal.rsrq
        val age = carrier.signalAgeMs?.takeIf { it >= 3_000 && fine?.rsrp == null }?.let { it / 1000 }
        Text(
            listOfNotNull((fine?.sinr ?: sinr)?.let { "SINR ${signed(sinr, fine?.sinr)}" }, (fine?.rsrq ?: rsrq)?.let { "RSRQ ${signed(rsrq, fine?.rsrq)}" }, age?.let { tr("$it s temu", "$it s ago", "$it с тому") }).joinToString(", "),
            style = text(13.5), color = nova.muted, maxLines = 1,
        )
    }
}

// ---- Neighbours ----------------------------------------------------------------------------

@Composable
private fun Neighbours(sims: List<SimState>, state: LiveState, settings: Settings) {
    if (!settings.showNeighbours) return
    val rows = sims.flatMap { sim ->
        val carriers = state.carriersOf(sim).filter { !it.isPrimary }.mapNotNull { it.cell }.toSet()
        sim.neighbours.filter { it !in carriers }.map { sim to it }
    }.let { all -> if (sims.size > 1) all.sortedByDescending { it.second.signal.mainDbm ?: -200 } else all }
    if (rows.isEmpty()) return
    NovaTitle(tr("Sąsiednie komórki", "Neighbour cells"))
    var opened by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { i, (sim, cell) ->
            val id = cell.identity
            val key = "${sim.subscriptionId}:${id.rat}:${id.channel}:${id.physicalId}"
            // Neighbours come without a cell id; the station database names them by channel + PCI. When no
            // station is likelier than all others, none is named: a guess in a city is mostly a wrong one.
            val place = placeOf(cell, sim, state)
            val pci = id.physicalId?.let { "${physicalLabel(id.rat)} $it" }
            val named = place.station != null
            val match = state.neighbourOf(cell, sim.registeredPlmn ?: sim.simPlmn)?.takeIf { it.likely }
            val node = id.nodeLabel ?: match?.nodeId?.let { n -> match.localCellId?.let { "$n:$it" } ?: "$n" }
            val generation = when (id.rat) { Rat.LTE -> null; Rat.NR -> "5G"; else -> id.rat.generation }
            val open = opened == key
            val channel = id.channel?.let { "${channelLabel(id.rat)} $it" }
            val subtitle = if (named) listOfNotNull(pci, place.meters?.let(::formatDistance), place.note) else listOfNotNull(channel)
            NovaRow(
                i, rows.size, if (named) place.title else pci ?: "—",
                subtitle.joinToString(", ") + if (!open) "" else listOfNotNull(
                    place.station?.address, listOfNotNull(node?.let { "${nodeLabel(id.rat)} $it" }, channel.takeIf { named }, id.band?.shortName).joinToString(", ").ifEmpty { null },
                ).joinToString("") { "\n$it" },
                Modifier.animateContentSize(tween(300, easing = NovaEase)),
                tile = { BandTile(id.band?.label ?: "?", sim.palette.takeIf { sims.size > 1 }, listOfNotNull(generation, bandNumber(id.band)).joinToString(" ").ifEmpty { null }) },
                subtitleLines = if (open) 6 else 1, titleLines = if (open) 2 else 1,
                onClick = { opened = if (open) null else key },
            ) {
                val fine = fineOf(sim, cell)
                val dbm = wholeDbm(cell, fine)
                SignalBars(dbm, Modifier.padding(start = 10.dp))
                Text(signed(dbm, fine?.rsrp), Modifier.padding(start = 8.dp).widthIn(min = 50.dp), style = text(21.0, FontWeight.Bold, -0.5), textAlign = TextAlign.End, maxLines = 1)
            }
        }
    }
}

// ---- Both SIMs -----------------------------------------------------------------------------

@Composable
private fun BothSims(sims: List<SimState>, state: LiveState, settings: Settings, open: (Station) -> Unit, showModem: Boolean) {
    fun side(i: Int, large: Dp, small: Dp) = rowShape(i, 2, large, small)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        sims.forEachIndexed { i, sim -> Hero(sim, state, side(i, 38.dp, 14.dp), Modifier.weight(1f), true, false, open) }
    }
    // The same figures in both columns, MIMO and modulation with the cell they belong to.
    val columns = sims.map { sim ->
        val cell = sim.primary ?: return@map emptyList()
        val radio = mimoRows(sim, state.carriersOf(sim).firstOrNull { it.isPrimary }).take(2)
        measuresOf(cell, fineOf(sim, cell)) + listOfNotNull(
            cell.identity.nodeId?.let { Measure(nodeLabel(cell.rat), "$it", "") }, cell.identity.physicalId?.let { Measure(physicalLabel(cell.rat), "$it", "") },
        ) + radio.map { (label, value) -> Measure(label, value ?: "—", "") }
    }
    val rows = columns.maxOf { it.size }
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        columns.forEachIndexed { i, figures ->
            Column(Modifier.weight(1f).clip(side(i, 26.dp, 12.dp)).background(nova.card).padding(horizontal = 17.dp, vertical = 8.dp)) {
                repeat(rows) { r ->
                    val m = figures.getOrNull(r)
                    Row(Modifier.height(33.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(m?.label.orEmpty(), Modifier.weight(1f), style = text(14.0), color = nova.muted, maxLines = 1)
                        m?.let {
                            Text(it.value, style = text(if (it.value.length > 6) 15.0 else 18.0, FontWeight.Bold, -0.3), maxLines = 1, softWrap = false)
                            if (it.unit == "dB") Text(" dB", style = text(12.5), color = nova.muted)
                        }
                    }
                }
            }
        }
    }
    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        sims.forEach { sim ->
            val p = sim.palette
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.carriersOf(sim).forEach { c ->
                    val (bg, fg) = if (c.isPrimary) p.light to p.dark else nova.card to nova.text
                    Row(
                        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(if (c.isPrimary) 23.dp else 12.dp)).background(bg).padding(horizontal = 17.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(bandName(c), style = text(16.5, FontWeight.Bold, -0.2), color = fg, maxLines = 1)
                        bandNumber(c.band)?.let { Text(it, Modifier.padding(start = 5.dp), style = text(12.5, FontWeight.Bold), color = if (c.isPrimary) fg else nova.muted, maxLines = 1) }
                        Spacer(Modifier.weight(1f))
                        Text(
                            listOfNotNull("5G".takeIf { c.rat == Rat.NR && c.band == null }, c.bandwidthLabel?.let { "$it MHz" }).joinToString(" "),
                            style = text(13.0), color = if (c.isPrimary) fg else nova.muted, maxLines = 1,
                        )
                    }
                }
            }
        }
    }
    sims.forEach { Troubles(it) }
    Neighbours(sims, state, settings)
    if (showModem) ModemSection()
}
