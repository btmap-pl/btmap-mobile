package pl.btmap.mobile.ui.nova

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.btmap.core.CellEvent
import pl.btmap.core.LiveState
import pl.btmap.core.LogEntry
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationName
import pl.btmap.mobile.i18n.Lang
import pl.btmap.mobile.i18n.plural
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.i18n.translateChange
import pl.btmap.mobile.ui.DbChanges
import pl.btmap.mobile.ui.cellsWord
import pl.btmap.mobile.ui.dayLabel
import pl.btmap.mobile.ui.matchNote
import pl.btmap.mobile.ui.physicalLabel
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.theme.Palette
import pl.btmap.mobile.ui.theme.Palettes
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Large title of a tab, under the status bar. */
@Composable
internal fun PageTitle(title: String, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp, start = 14.dp, end = 6.dp, bottom = 12.dp).height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = text(34.0, FontWeight.Bold, -1.1, 1.1), maxLines = 1)
        end()
    }
}

/** A cell seen within these is seen now. */
private const val NOW_MS = 10_000L

/** Cells the phone has used, or the timeline of every change. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NovaLog(
    entries: List<LogEntry>, events: List<CellEvent>, state: LiveState, bottom: androidx.compose.ui.unit.Dp,
    onOpen: (LogEntry) -> Unit, onClear: () -> Unit, onNeedStation: (LogEntry) -> Unit,
) {
    var history by rememberSaveable { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val now = System.currentTimeMillis()
    val time = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val seconds = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val days = remember(entries, Lang.english, Lang.ukrainian) { entries.groupBy { dayLabel(it.firstSeenMillis) } }
    val eventDays = remember(events, Lang.english, Lang.ukrainian) { events.groupBy { dayLabel(it.timeMillis) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = bottom)) {
        item(key = "title") {
            PageTitle(tr("Log", "Log")) {
                if (entries.isNotEmpty()) RoundButton(NovaIcons.Trash2, tr("Wyczyść log", "Clear the log"), size = 50.dp) { confirmClear = true }
            }
        }
        item(key = "switch") {
            NovaSwitch(listOf(false to tr("Komórki", "Cells"), true to tr("Historia", "History")), history, { history = it }, Modifier.padding(bottom = 8.dp))
        }
        if (!history) {
            if (entries.isEmpty()) item(key = "empty") { Empty(tr("Log jest pusty", "The log is empty"), tr("Tu pojawi się każda komórka, z którą telefon był połączony.", "Every cell the phone has been connected to will appear here.")) }
            else item(key = "hero") { Today(entries, now) }
            days.forEach { (day, list) ->
                item(key = "day-$day") { NovaTitle(day) }
                itemsIndexed(list, key = { _, e -> e.key }) { i, e -> CellRow(i, list.size, e, state, now, time, Modifier.animateItemPlacement().padding(bottom = 4.dp), onOpen, onNeedStation) }
            }
        } else {
            if (events.isEmpty()) item(key = "empty") { Empty(tr("Brak zmian", "No changes"), tr("Tu pojawi się każda zmiana komórki: nowy PCI, pasmo, agregacja, utrata zasięgu.", "Every cell change will appear here: a new PCI, band, aggregation, loss of service.")) }
            eventDays.forEach { (day, list) ->
                item(key = "events-$day") { NovaTitle(day) }
                itemsIndexed(list, key = { i, e -> "e-${e.timeMillis}-${e.slot}-$i" }) { i, e -> EventRow(e, i == list.lastIndex, seconds) }
            }
        }
    }

    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(tr("Wyczyścić log?", "Clear the log?")) },
        text = { Text(tr("Usunie ${entries.size} ${cellsWord(entries.size)} z telefonu. Tego nie da się cofnąć.", "This removes ${entries.size} ${cellsWord(entries.size)} from the phone. It cannot be undone.", "Видалить ${entries.size} ${cellsWord(entries.size)} з телефону. Це не можна скасувати.")) },
        confirmButton = { TextButton(onClick = { confirmClear = false; onClear() }) { Text(tr("Wyczyść", "Clear"), color = Btmap.colors.bad) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(tr("Anuluj", "Cancel")) } },
        containerColor = nova.card,
    )
}

@Composable
private fun Empty(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(nova.card).padding(22.dp)) {
        Text(title, style = text(19.0, FontWeight.Bold, -0.3))
        Text(hint, Modifier.padding(top = 4.dp), style = text(15.0), color = nova.muted)
    }
}

/** How many cells today, and how many of them were met in each of the last hours. */
@Composable
private fun Today(entries: List<LogEntry>, now: Long) {
    val p = tones
    val hours = 11
    val (count, bars, from) = remember(entries, now / 60_000) {
        val midnight = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val thisHour = Calendar.getInstance().apply { set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val first = thisHour - (hours - 1) * 3_600_000L
        val perHour = IntArray(hours)
        entries.forEach { e -> if (e.lastSeenMillis >= first) perHour[((e.lastSeenMillis - first) / 3_600_000L).toInt().coerceIn(0, hours - 1)]++ }
        Triple(entries.count { it.lastSeenMillis >= midnight }, perHour, first)
    }
    Box(Modifier.fillMaxWidth().height(196.dp).clip(RoundedCornerShape(38.dp)).background(p.base)) {
        Row(Modifier.padding(start = 22.dp, top = 16.dp)) {
            Text("$count", Modifier.alignByBaseline(), style = text(84.0, FontWeight.SemiBold, -5.0, 1.0), color = p.on)
            Text(
                plural(count, "komórka dziś", "komórki dziś", "komórek dziś", "cell today", "cells today"),
                Modifier.alignByBaseline().padding(start = 12.dp), style = text(16.0, FontWeight.SemiBold), color = p.soft,
            )
        }
        Canvas(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, end = 24.dp, bottom = 33.dp).fillMaxWidth().height(52.dp)) {
            val gap = 5.dp.toPx()
            val w = (size.width - gap * (hours - 1)) / hours
            val max = bars.max().coerceAtLeast(4)
            bars.forEachIndexed { i, n ->
                val h = 5.dp.toPx() + (size.height - 5.dp.toPx()) * n / max
                drawRoundRect(if (i == hours - 1) p.on else p.on.copy(alpha = 0.32f), Offset(i * (w + gap), size.height - h), Size(w, h), CornerRadius(minOf(6.dp.toPx(), h / 2)))
            }
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(SimpleDateFormat("H:mm", Locale.getDefault()).format(Date(from)), style = text(13.0, FontWeight.SemiBold), color = p.on)
            Text(tr("teraz", "now"), style = text(13.0, FontWeight.SemiBold), color = p.on)
        }
    }
}

private fun paletteOf(plmn: Plmn?): Palette = Palettes.of(plmn?.let(Operators::byPlmn))

@Composable
private fun CellRow(
    index: Int, count: Int, e: LogEntry, state: LiveState, now: Long, time: SimpleDateFormat, modifier: Modifier,
    onOpen: (LogEntry) -> Unit, onNeedStation: (LogEntry) -> Unit,
) {
    LaunchedEffect(e.key) { onNeedStation(e) }
    val id = e.identity
    val station = state.stationOf(e)
    val live = e.lastSeenMillis > now - NOW_MS
    val node = id.nodeId?.let { "${nodeLabel(id.rat)} $it" } ?: id.cid?.let { "CI $it" }
    val pci = id.physicalId?.let { "${physicalLabel(id.rat)} $it" }
    // TAC and PCI the station database lists differently.
    val changed = DbChanges.of(id, state.dbCellOf(id)).any
    NovaRow(
        index, count, station?.let { StationName.of(it.address).title } ?: node ?: pci ?: "—",
        listOfNotNull(node.takeIf { station != null }, pci, matchNote(state.matchOf(e)), tr("inny PCI niż w bazie", "PCI differs from the database").takeIf { changed }).joinToString(", "),
        modifier, tile = { BandTile(id.band?.label ?: "?", paletteOf(e.plmn), listOfNotNull(if (id.rat == Rat.NR) "5G" else id.rat.generation.takeIf { id.rat != Rat.LTE }, bandNumber(id.band)).joinToString(" ").ifEmpty { null }) },
        onClick = { onOpen(e) },
    ) {
        SignalBars(e.bestDbm, Modifier.padding(start = 10.dp))
        Column(Modifier.widthIn(min = 58.dp), horizontalAlignment = Alignment.End) {
            Text(signed(e.bestDbm), style = text(19.0, FontWeight.Bold, -0.4, 1.15), maxLines = 1)
            Text(if (live) tr("teraz", "now") else time.format(Date(e.lastSeenMillis)), style = text(12.5, if (live) FontWeight.Bold else FontWeight.Medium), color = if (live) Btmap.colors.good else nova.muted)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventRow(e: CellEvent, last: Boolean, time: SimpleDateFormat) {
    val lost = e.carriers.isEmpty()
    val op = e.plmn?.let { Plmn.parse(it) }?.let { Operators.byPlmn(it) }
    val p = Palettes.of(op)
    val off = nova.off
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(start = 16.dp, end = 14.dp)) {
        Column(Modifier.width(14.dp).fillMaxHeight().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(if (lost) Btmap.colors.bad else if (op == null) nova.muted else p.pin))
            if (!last) Box(Modifier.padding(top = 6.dp).width(2.dp).weight(1f).clip(CircleShape).background(off))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(time.format(Date(e.timeMillis)), Modifier.weight(1f), style = text(15.5, FontWeight.Bold))
                Text(listOfNotNull(op?.displayName ?: e.plmn ?: "SIM ${e.slot + 1}", e.mode.takeIf { !lost && it != "—" }).joinToString(", "), style = text(13.5), color = nova.muted)
            }
            Text(
                e.changes.joinToString(", ") { translateChange(it) }.replaceFirstChar { it.uppercase() },
                Modifier.padding(top = 2.dp, bottom = if (lost) 0.dp else 8.dp), style = text(15.0), color = if (lost) Btmap.colors.bad else nova.text,
            )
            if (!lost) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                e.carriers.forEach { c ->
                    val (bg, fg) = if (c.primary) p.tile() else nova.card to nova.text
                    Text(
                        listOfNotNull(c.label, c.pci?.let { "PCI $it" }, c.node?.toString(), c.dbm?.let { "${signed(it)} dBm" }).joinToString(", "),
                        Modifier.clip(RoundedCornerShape(10.dp)).background(bg).padding(horizontal = 10.dp, vertical = 5.dp), style = text(13.0), color = fg,
                    )
                }
            }
        }
    }
}
