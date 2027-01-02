package pl.btmap.mobile.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt
import pl.btmap.core.api.Station
import pl.btmap.core.location.Geo
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationLocator
import pl.btmap.core.track.SimReading
import pl.btmap.core.track.TrackPoint
import pl.btmap.mobile.i18n.Lang
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap

/** What the phone measured at one point of a route: signal, cell and its station, with a slider along the route. */
@Composable
internal fun RoutePointCard(
    trip: List<TrackPoint>,
    index: Int,
    sim: Int,
    reading: SimReading,
    identity: CellIdentity?,
    station: Station?,
    /** Set when the station is a likely match, not one named by the cell number. */
    note: String?,
    onSim: (Int) -> Unit,
    onIndex: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** For a cell without a station: where it may stand. */
    locate: LocateState? = null,
) {
    val point = trip[index]
    val count = trip.size
    val colors = Btmap.colors
    val shape = RoundedCornerShape(20.dp)
    val rat = reading.rat
    val nr = rat == Rat.NR
    Column(
        modifier
            .fillMaxWidth()
            .shadow(12.dp, shape)
            .clip(shape)
            .background(colors.card)
            // Touches on the card must not reach the map below.
            .clickable(remember { MutableInteractionSource() }, indication = null) {}
            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                listOfNotNull(networkName(reading.plmn), reading.generation?.let { "$it ${reading.band.orEmpty()}".trim() }).joinToString(" · ")
                    .ifEmpty { tr("Brak zasięgu", "No service") },
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(SimpleDateFormat("HH:mm:ss", Lang.locale).format(Date(point.timeMillis)), style = MaterialTheme.typography.labelLarge, color = colors.muted)
            IconButton(onClose) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close"), tint = colors.muted) }
        }
        Column(Modifier.padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (point.readings.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    point.readings.forEachIndexed { i, r ->
                        val on = i == sim
                        Text(
                            networkName(r.plmn) ?: "SIM ${i + 1}",
                            Modifier.clip(RoundedCornerShape(10.dp))
                                .background(if (on) colors.accent.copy(alpha = 0.16f) else Color.Transparent)
                                .border(1.dp, if (on) colors.accent else colors.divider, RoundedCornerShape(10.dp))
                                .clickable { onSim(i) }.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.onSurface else colors.muted,
                        )
                    }
                }
            }
            Row {
                Metric(
                    when (rat) { Rat.NR -> "SS-RSRP"; Rat.WCDMA -> "RSCP"; Rat.GSM -> "RSSI"; else -> "RSRP" },
                    reading.dbm, "dBm", powerQuality(reading.dbm, rat ?: Rat.LTE).color(), Modifier.weight(1.2f),
                )
                if (rat == null || nr || rat == Rat.LTE) {
                    Metric(if (nr) "SS-RSRQ" else "RSRQ", reading.rsrq, "dB", rsrqQuality(reading.rsrq).color(), Modifier.weight(1f))
                    Metric(if (nr) "SS-SINR" else "SINR", reading.snr, "dB", sinrQuality(reading.snr).color(), Modifier.weight(1f))
                }
            }
            if (identity != null) {
                val node = identity.nodeLabel?.let {
                    when (identity.rat) { Rat.NR -> "gNB $it"; Rat.LTE -> "eNB $it"; Rat.WCDMA -> "RNC $it"; Rat.GSM -> "CI $it" }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        listOfNotNull(
                            node, identity.physicalId?.let { "${physicalLabel(identity.rat)} $it" }, identity.channel?.let { "${channelLabel(identity.rat)} $it" },
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    )
                    if (station != null) {
                        Text(
                            listOfNotNull(station.address, formatDistance(Geo.distanceMeters(point.lat, point.lng, station.lat, station.lng)), note).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (station == null && locate != null) LocateRow(locate)
            }
        }
        if (count > 1) {
            Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ onIndex(index - 1) }, enabled = index > 0) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, tr("Poprzedni punkt", "Previous point"))
                }
                RouteScrubber(trip, index, onIndex, Modifier.weight(1f))
                IconButton({ onIndex(index + 1) }, enabled = index < count - 1) {
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, tr("Następny punkt", "Next point"))
                }
            }
        }
    }
}

/** The estimate of a station's place from the phone's own routes; [result] is null until asked for. */
internal class LocateState(val busy: Boolean, val asked: Boolean, val result: StationLocator.Estimate?, val onAsk: () -> Unit, val onAdd: (StationLocator.Estimate) -> Unit)

@Composable
private fun LocateRow(state: LocateState) {
    val colors = Btmap.colors
    val e = state.result
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.asked) Text(
            when {
                state.busy -> tr("Liczę z Twoich tras…", "Working it out from your routes…")
                e == null -> tr("Za mało pomiarów, aby wskazać miejsce tej stacji. Przejedź obok niej jeszcze raz, najlepiej inną drogą.", "Too few measurements to point to this station's place. Drive past it again, best by another road.")
                else -> {
                    val within = formatDistance(e.place.radiusM)
                    if (e.other != null) tr("Stacja powinna być w jednym z okręgów na mapie, w promieniu $within.", "The station should be inside one of the circles on the map, within $within.", "Станція має бути в одному з кіл на мапі, у радіусі $within.") + " " +
                        tr("Z jednej drogi obie jej strony wyglądają tak samo.", "From one road both of its sides look the same.")
                    else tr("Stacja powinna być w okręgu na mapie, w promieniu $within.", "The station should be inside the circle on the map, within $within.", "Станція має бути в колі на мапі, у радіусі $within.") + " " +
                        tr("To szacunek z Twoich tras.", "This is an estimate from your routes.")
                }
            },
            style = MaterialTheme.typography.bodySmall, color = colors.muted,
        )
        if (e != null && e.sectors.isNotEmpty()) SectorDirections(e.sectors)
        else if (e != null && e.withDistance > 0) Text(
            if (e.other != null) tr("Przejedź obok tej stacji jeszcze inną ulicą, a zostanie jedno miejsce i policzymy kierunki sektorów.", "Drive past this station by another street too: one place will remain and the sector directions can be worked out.")
            else tr("Na kierunki sektorów pomiarów jest jeszcze za mało.", "There are too few measurements yet for the sector directions."),
            style = MaterialTheme.typography.bodySmall, color = colors.muted,
        )
        val label = if (!state.asked) tr("Oszacuj położenie stacji", "Estimate the station's place") else if (e != null) tr("Dodaj tę stację", "Add this station") else null
        if (label != null) Text(
            label,
            Modifier.clip(RoundedCornerShape(12.dp)).background(colors.accent.copy(alpha = 0.16f))
                .clickable { if (e != null) state.onAdd(e) else state.onAsk() }.padding(horizontal = 16.dp, vertical = 11.dp),
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Where the sectors of an estimated station point, how far off that may be, and their cells. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectorDirections(sectors: List<StationLocator.Sector>) {
    val muted = Btmap.colors.muted
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Kierunki sektorów", "Sector directions"), style = MaterialTheme.typography.labelMedium, color = muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (s in sectors) Column {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${s.azimuth}°", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("± ${s.within}°", Modifier.alignByBaseline(), style = MaterialTheme.typography.bodySmall, color = muted)
                }
                Text((if (s.cells.size > 1) tr("komórki", "cells") else tr("komórka", "cell")) + " " + s.cells.sorted().joinToString(), style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
    }
}

/** The whole route as a strip in the signal colours; touch or drag to move along it. */
@Composable
private fun RouteScrubber(trip: List<TrackPoint>, index: Int, onIndex: (Int) -> Unit, modifier: Modifier) {
    val move by rememberUpdatedState(onIndex)
    val last = trip.size - 1
    val label = tr("Miejsce na trasie", "Place on the route")
    val thumb = MaterialTheme.colorScheme.onSurface
    val gap = Btmap.colors.card
    Canvas(
        modifier
            .height(48.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..last.toFloat())
                setProgress { move(it.roundToInt().coerceIn(0, last)); true }
            }
            .pointerInput(last) {
                val inset = 10.dp.toPx()
                fun at(x: Float) = ((x - inset) / (size.width - 2 * inset) * last).roundToInt().coerceIn(0, last)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    move(at(down.position.x))
                    drag(down.id) { it.consume(); move(at(it.position.x)) }
                }
            },
    ) {
        val inset = 10.dp.toPx()
        val width = size.width - 2 * inset
        val thick = 6.dp.toPx()
        val y = size.height / 2
        val slices = 60.coerceAtMost(trip.size)
        val strip = Path().apply { addRoundRect(RoundRect(Rect(inset, y - thick / 2, inset + width, y + thick / 2), CornerRadius(thick / 2))) }
        clipPath(strip) {
            for (k in 0 until slices) {
                // A hair wider than a slice, so no gaps show between them.
                drawRect(Color(trackColor(trip[k * trip.size / slices])), Offset(inset + width * k / slices, y - thick / 2), Size(width / slices + 1f, thick))
            }
        }
        val x = inset + width * index / last
        drawCircle(gap, 11.dp.toPx(), Offset(x, y))
        drawCircle(thumb, 8.dp.toPx(), Offset(x, y))
    }
}

private fun networkName(plmn: String): String? = Plmn.parse(plmn)?.let { Operators.displayName(it, null) }

@Composable
private fun Metric(label: String, value: Int?, unit: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value?.toString() ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = if (value == null) Btmap.colors.faint else color)
            if (value != null) Text(" $unit", Modifier.padding(bottom = 3.dp), style = MaterialTheme.typography.labelMedium, color = Btmap.colors.muted)
        }
    }
}
