package pl.btmap.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.CellSignal
import pl.btmap.core.model.Plmn
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.btmap.core.LiveState
import pl.btmap.core.api.Station
import pl.btmap.core.location.Geo
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.CarrierSource
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.i18n.plural
import pl.btmap.mobile.i18n.translateMessage
import pl.btmap.modem.qualcomm.FineSignal

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiveScreen(state: LiveState, stationUrl: (Station) -> String, contentPadding: PaddingValues, showNeighbours: Boolean = true, showModem: Boolean = false) {
    val sims = state.snapshot.sims
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (sims.isEmpty()) {
            item {
                Text(
                    if (state.running) tr("Czekam na dane z modemu…", "Waiting for modem data…") else tr("Monitor zatrzymany", "Monitor stopped"),
                    Modifier.padding(24.dp), color = Btmap.colors.muted,
                )
            }
        }
        itemsIndexed(sims, key = { _, sim -> sim.subscriptionId }) { index, sim ->
            SimCard(sim, state, stationUrl, showNeighbours, Modifier.animateItemPlacement().enterAnimation(index + 1))
        }
        // Modem figures (root): what the data SIM's downlink is doing right now.
        if (showModem && sims.isNotEmpty()) {
            item(key = "modem") { ModemCard(Modifier.animateItemPlacement().enterAnimation(sims.size + 1)) }
        }
    }
}

// ---- SIM card ------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SimCard(sim: SimState, state: LiveState, stationUrl: (Station) -> String, showNeighbours: Boolean, modifier: Modifier) {
    val colors = Btmap.colors
    val brand = sim.operator?.let { colors.brand(Color(it.color)) } ?: colors.accent
    val glow = brand.copy(alpha = if (colors.isDark) 0.20f else 0.12f)
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(glow, Color.Transparent),
                        center = Offset(size.width * 0.15f, 0f),
                        radius = size.width * 0.85f,
                    ),
                )
            }
            .border(1.dp, colors.cardBorder, shape)
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow))
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        OperatorHeader(sim, brand)
        sim.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(translateMessage(it), color = colors.bad, style = MaterialTheme.typography.bodySmall)
        }

        if (sim.issues.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            IssueList(sim.issues)
        }

        val primary = sim.primary
        if (primary == null) {
            if (sim.issues.isEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(tr("Brak obsługującej komórki", "No serving cell"), color = colors.muted)
            }
            return@Column
        }

        val carriers = state.carriersOf(sim)
        // The selected carrier follows its band (channel), so it stays selected when PCell and SCell swap.
        var selectedKey by rememberSaveable(sim.subscriptionId) { mutableStateOf<String?>(null) }
        val selectedIndex = carriers.indexOfFirst { carrierKey(it) == selectedKey }.takeIf { it >= 0 } ?: 0

        Spacer(Modifier.height(18.dp))
        ModeRow(sim)
        if (carriers.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            FlowRow(
                Modifier.animateContentSize(),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                carriers.forEachIndexed { i, c ->
                    key(carrierKey(c)) {
                        CarrierPill(
                            carrier = c,
                            brand = brand,
                            selected = i == selectedIndex,
                            onClick = if (carriers.size > 1) ({ selectedKey = carrierKey(c) }) else null,
                            modifier = Modifier.enterAnimation(i),
                        )
                    }
                }
            }
        }

        // Signal, identity and station of the selected band; slides when switching bands.
        AnimatedContent(
            targetState = selectedIndex,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it / 4 } + fadeIn(tween(250))) togetherWith
                    (slideOutHorizontally(tween(250, easing = FastOutSlowInEasing)) { -dir * it / 4 } + fadeOut(tween(150))) using
                    SizeTransform(clip = false)
            },
            label = "carrier",
        ) { index ->
            val carrier = carriers.getOrNull(index)
            val cell = carrier?.let { carrierCell(it, primary) } ?: primary
            Column {
                Spacer(Modifier.height(20.dp))
                val fine = fineOf(sim, cell)
                if (carrier != null && !carrier.isPrimary && wholeDbm(cell, fine) == null) {
                    NoMeasurement(carrier)
                } else {
                    SignalHero(cell, fine)
                    carrier?.signalAgeMs?.takeIf { !carrier.isPrimary && fine?.rsrp == null }?.let { age ->
                        Text(
                            if (age < 3_000) tr("Pomiar SCell z modemu", "SCell measurement from the modem") else tr("Ostatni pomiar SCell z modemu · ${age / 1000} s temu", "Last SCell measurement from the modem · ${age / 1000} s ago", "Останнє вимірювання SCell з модема · ${age / 1000} с тому"),
                            style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    MetricsRow(cell, fine)
                }
                Spacer(Modifier.height(18.dp))
                IdentityGrid(cell, carrier?.bandwidthLabel, state, mimoRows(sim, carrier), carrier?.uplinkKhz != 0)
                StationBlock(cell, state, stationUrl, sim)
            }
        }

        val extra = carriers.filter { !it.isPrimary }
        if (carriers.size > 1) {
            Spacer(Modifier.height(18.dp))
            AggregationSection(carriers, carriers.map { fineOf(sim, carrierCell(it, primary)) }, primary.rat, brand, selectedIndex, sim.carriersFromModem) { selectedKey = carrierKey(it) }
        }

        val shown = extra.mapNotNull { it.cell }.toSet()
        val neighbours = sim.neighbours.filter { it !in shown }
        if (showNeighbours && neighbours.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            SectionTitle(tr("Sąsiednie · ${neighbours.size}", "Neighbours · ${neighbours.size}", "Сусідні · ${neighbours.size}"))
            neighbours.take(10).forEach { NeighbourRow(it, state, sim.registeredPlmn ?: sim.simPlmn, fineOf(sim, it)) }
        }
    }
}

@Composable
private fun OperatorHeader(sim: SimState, brand: Color) {
    Row(verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(
                Operators.displayName(sim.registeredPlmn, sim.networkOperatorName).uppercase(),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp),
            )
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .size(width = 44.dp, height = 3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(brand),
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(sim.registeredPlmn?.toString() ?: "—", style = MaterialTheme.typography.bodyMedium, color = Btmap.colors.muted)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Tag("SIM ${sim.slotIndex + 1}")
                if (sim.isDataSim) Tag(tr("DANE", "DATA"))
                if (sim.isRoaming) Tag("ROAMING", Btmap.colors.poor)
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color = Btmap.colors.muted) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Btmap.colors.cardRaised)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall, color = color,
    )
}

@Composable
private fun ModeRow(sim: SimState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        AnimatedContent(
            targetState = sim.mode.label,
            transitionSpec = {
                (fadeIn(tween(300)) + scaleIn(tween(300), initialScale = 0.85f)) togetherWith fadeOut(tween(150))
            },
            label = "mode",
        ) { label ->
            Text(label, style = MaterialTheme.typography.headlineMedium, color = Btmap.colors.accent)
        }
        val total = sim.totalBandwidthKhz
        if (total > 0) {
            Spacer(Modifier.width(10.dp))
            Text(
                (if (total % 1000 == 0) "${total / 1000}" else "%.1f".format(total / 1000.0)) + " MHz",
                style = MaterialTheme.typography.titleMedium, color = Btmap.colors.muted,
                modifier = Modifier.padding(bottom = 3.dp),
            )
        }
        if (sim.nrAvailable) {
            Spacer(Modifier.weight(1f))
            Pill(tr("5G gotowe", "5G ready"), Btmap.colors.muted, style = PillStyle.DASHED, modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun CarrierPill(
    carrier: Carrier,
    brand: Color,
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val band = carrier.band
    val label = buildString {
        append(if (carrier.rat == Rat.NR) "5G " else "")
        append(band?.label ?: carrier.range?.label ?: "?")
        carrier.bandwidthLabel?.let { append(" · $it MHz") }
    }
    val style = when {
        selected -> PillStyle.FILLED
        carrier.source == CarrierSource.UNKNOWN -> PillStyle.DASHED
        else -> PillStyle.OUTLINED
    }
    val target = if (selected) brand else if (carrier.source == CarrierSource.UNKNOWN) Btmap.colors.muted else MaterialTheme.colorScheme.onSurface
    val color by animateColorAsState(target, tween(250), label = "pillColor")
    val interaction = remember { MutableInteractionSource() }
    val clickable = if (onClick != null) {
        Modifier.pressScale(interaction).clip(RoundedCornerShape(10.dp)).clickable(interaction, LocalIndication.current, onClick = onClick)
    } else Modifier
    Pill(label, color, modifier = modifier.then(clickable), style = style) {
        if (carrier.isPrimary) {
            Text(" P", style = MaterialTheme.typography.labelSmall, color = color.copy(alpha = 0.7f))
        }
        band?.let {
            Text(" ${it.shortName}", style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
        }
    }
}

// ---- Signal --------------------------------------------------------------------------------

@Composable
private fun SignalHero(cell: Cell, fine: FineSignal?) {
    val s = cell.signal
    val whole = wholeDbm(cell, fine)
    val (label, value) = when (cell.rat) {
        Rat.NR -> "SS-RSRP" to whole
        Rat.LTE -> "RSRP" to whole
        Rat.WCDMA -> "RSCP" to s.rscp
        Rat.GSM -> "RSSI" to s.rssi
    }
    val quality = powerQuality(value, cell.rat)
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            AnimatedNumber(value, MaterialTheme.typography.displaySmall, quality.color(), tenths = fine?.rsrp)
            Text(" dBm", style = MaterialTheme.typography.titleMedium, color = Btmap.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 4.dp)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
                Crossfade(quality, animationSpec = tween(350), label = "quality") { q ->
                    Text(q?.label ?: "", style = MaterialTheme.typography.labelLarge, color = q.color())
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Meter(powerFraction(value), quality.color(), Modifier.fillMaxWidth(), height = 8.dp)
    }
}

@Composable
private fun MetricsRow(cell: Cell, fine: FineSignal?) {
    val s = cell.signal
    val metrics: List<Triple<String, Int?, Pair<String, Color>>> = when (cell.rat) {
        Rat.NR -> listOf(
            Triple("SS-RSRQ", s.ssRsrq, "dB" to rsrqQuality(s.ssRsrq).color()),
            Triple("SS-SINR", s.ssSinr, "dB" to sinrQuality(s.ssSinr).color()),
            Triple("CSI-RSRP", s.csiRsrp, "dBm" to powerQuality(s.csiRsrp, Rat.NR).color()),
        )
        Rat.LTE -> listOf(
            Triple("RSRQ", s.rsrq, "dB" to rsrqQuality(s.rsrq).color()),
            Triple("SNR", s.snr, "dB" to sinrQuality(s.snr).color()),
            Triple("RSSI", s.rssi, "dBm" to MaterialTheme.colorScheme.onSurface),
        )
        Rat.WCDMA -> listOf(Triple("Ec/No", s.ecno, "dB" to MaterialTheme.colorScheme.onSurface))
        Rat.GSM -> listOf(Triple("BER", s.ber, "" to MaterialTheme.colorScheme.onSurface))
    }
    val ta = s.timingAdvance ?: s.timingAdvanceMicros
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        metrics.forEach { (label, v, unitColor) ->
            val tenths = when (label) { "RSRQ", "SS-RSRQ" -> fine?.rsrq; "SNR", "SS-SINR" -> fine?.sinr; "RSSI" -> fine?.rssi; else -> null }
            Metric(label, figure(v, tenths), unitColor.first, unitColor.second, Modifier.weight(1f), steady = tenths != null)
        }
        Metric(
            "TA" + (ta?.let { " · $it" } ?: ""),
            cell.taDistanceMeters?.let { if (it >= 1000) "%.1f".format(it / 1000.0) else it.toString() },
            cell.taDistanceMeters?.let { if (it >= 1000) "km" else "m" } ?: "",
            MaterialTheme.colorScheme.onSurface,
            Modifier.weight(1f),
        )
    }
}

/** Shown for an SCell the modem does not measure separately (most MIUI / MediaTek builds). */
@Composable
private fun NoMeasurement(carrier: Carrier) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Btmap.colors.cardRaised)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniBars(0f, Btmap.colors.faint)
        Spacer(Modifier.width(12.dp))
        Column {
            val unnamed = carrier.band == null && carrier.source == CarrierSource.REPORTED
            Text(if (unnamed) tr("Modem nie podaje pasma", "The modem does not report the band") else tr("Czekam na pomiar tego pasma", "Waiting for a measurement of this band"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (unnamed) tr("Ten telefon podaje dla tej nośnej tylko PCI, szerokość i zakres częstotliwości.", "For this carrier the phone gives only the PCI, bandwidth and frequency range.")
                else when (carrier.source) {
                    CarrierSource.LEARNED -> tr("Modem mierzy to pasmo co kilka sekund — wynik pojawi się tutaj.", "The modem measures this band every few seconds — the result will appear here.")
                    CarrierSource.STATION -> tr("Pasmo ustalone na podstawie stacji w BTMap.", "Band determined from the station in BTMap.")
                    else -> tr("Modem mierzy to pasmo co kilka sekund — wynik pojawi się tutaj.", "The modem measures this band every few seconds — the result will appear here.")
                },
                style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
            )
        }
    }
}

// ---- Identity ------------------------------------------------------------------------------

/** Everything that names the cell; [more] (MIMO, modulation) stands right after the PCI. */
@Composable
private fun IdentityGrid(cell: Cell, bandwidth: String? = null, state: LiveState? = null, more: List<Pair<String, String?>> = emptyList(), sends: Boolean = true) {
    val id = cell.identity
    // Where the network now reports something else than the station database: the database value struck through.
    val changed = DbChanges.of(id, state?.dbCellOf(id))
    val areaLabel = if (id.rat == Rat.LTE || id.rat == Rat.NR) "TAC" else "LAC"
    val previous = buildMap {
        changed.area?.let { put(areaLabel, it) }
        changed.pci?.let { put(physicalLabel(id.rat), it) }
        changed.channel?.let { put(channelLabel(id.rat), it) }
    }
    val rows = listOf(
        // GSM has no node: its CI is the next row, so the node row would only repeat it.
        (if (id.rat == Rat.NR) "gNB:CID" else if (id.rat == Rat.LTE) "eNB:CID" else "RNC:CID") to id.nodeLabel?.takeIf { id.nodeId != null },
        (if (id.rat == Rat.NR) "NCI" else "CI") to id.cid?.toString(),
        areaLabel to id.areaCode?.toString(),
        physicalLabel(id.rat) to id.physicalId?.toString(),
    ).plus(more).plus(listOf(
        channelLabel(id.rat) to id.channel?.toString(),
        "DL" to id.band?.downlinkMhz?.let { "%.1f MHz".format(it) },
        "UL" to if (!sends) tr("nie używa", "not used") else id.band?.uplinkMhz?.takeIf { it != id.band?.downlinkMhz }?.let { "%.1f MHz".format(it) },
        tr("Pasmo", "Band") to id.band?.let { if (it.label in it.shortName) it.shortName else "${it.shortName} · ${it.label}" },
        "BW" to (bandwidth ?: id.bandwidthKhz?.let { if (it % 1000 == 0) "${it / 1000}" else "%.1f".format(it / 1000.0) })?.let { "$it MHz" },
    )).filter { it.second != null }
    // Label above its value, the value on one line: long values (a 9-digit CI, "2660.0 MHz") never
    // wrap under the next label, whatever the phone's font size.
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.labelMedium, color = Btmap.colors.muted, maxLines = 1)
                        val old = previous[label]
                        if (old != null) ChangedValue(old, value!!)
                        else Text(
                            value!!, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StationBlock(cell: Cell, state: LiveState, stationUrl: (Station) -> String, sim: SimState) {
    // Every technology: LTE/NR by eNB/gNB, 3G by RNC + cell id, 2G by LAC + cell id.
    // A 5G leg without a gNB number is matched by its channel, PCI and place.
    val match = if (pl.btmap.core.api.NodeKey.of(cell) != null) null
        else state.neighbourOf(cell, sim.registeredPlmn ?: sim.simPlmn, sim.primary.takeIf { cell.role == CellRole.SECONDARY })?.takeIf { it.station != null && it.likely } ?: return
    val station = match?.station ?: state.stationOf(cell)
    val context = LocalContext.current
    Spacer(Modifier.height(16.dp))
    if (station == null) {
        Text(
            when {
                state.isLookedUp(cell) -> tr("Tej stacji nie ma jeszcze w bazie BTMap", "This station is not in BTMap yet")
                state.lookupFailed(cell) -> tr("Nie udało się połączyć z btmap.pl · ponowię za chwilę", "Could not reach btmap.pl · retrying shortly")
                else -> tr("Szukam stacji…", "Looking up the station…")
            },
            style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
        )
        return
    }
    val fix = state.fix
    val dist = fix?.let { Geo.distanceMeters(it.lat, it.lng, station.lat, station.lng) }
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .enterAnimation()
            .pressScale(interaction)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Btmap.colors.accent.copy(alpha = 0.08f))
            .clickable(interaction, indication = LocalIndication.current) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stationUrl(station))))
            }
            // Grows smoothly when a long station name needs another line.
            .animateContentSize(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PinIcon(Btmap.colors.accent)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                station.address, color = Btmap.colors.accent, fontWeight = FontWeight.SemiBold,
                // The whole name is shown; the tile grows instead of cutting it off.
                style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOfNotNull(matchNote(match), station.stationId, station.bands.takeIf { it.isNotEmpty() }?.joinToString(" · ")).joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
            )
        }
        dist?.let {
            Spacer(Modifier.width(8.dp))
            Text(formatDistance(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

// ---- Lists ---------------------------------------------------------------------------------

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun AggregationSection(carriers: List<Carrier>, fine: List<FineSignal?>, primaryRat: Rat, brand: Color, selectedIndex: Int, fromModem: Boolean, onSelect: (Carrier) -> Unit) {
    val total = carriers.sumOf { it.bandwidthKhz ?: 0 }
    val title = buildString {
        append(if (carriers.any { it.rat != primaryRat }) tr("Agregacja i 5G", "Aggregation and 5G") else tr("Agregacja", "Aggregation"))
        append(" · ${carriers.size} ")
        append(plural(carriers.size, "pasmo", "pasma", "pasm", "band", "bands"))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(title)
        Spacer(Modifier.width(8.dp))
        Text(
            if (fromModem) tr("Z MODEMU", "FROM MODEM") else tr("SZACUNEK", "ESTIMATE"),
            style = MaterialTheme.typography.labelSmall,
            color = if (fromModem) Btmap.colors.good else Btmap.colors.faint,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        Spacer(Modifier.weight(1f))
        if (total > 0) {
            Text(
                (if (total % 1000 == 0) "${total / 1000}" else "%.1f".format(total / 1000.0)) + " MHz",
                style = MaterialTheme.typography.labelMedium, color = Btmap.colors.muted, modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
    BandwidthBar(carriers, brand)
    Spacer(Modifier.height(10.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        carriers.forEachIndexed { index, carrier -> CarrierTile(carrier, fine[index], index, primaryRat, brand, index == selectedIndex) { onSelect(carrier) } }
    }
}

/** Proportional bar: each segment is one component carrier, sized by its bandwidth. */
@Composable
private fun BandwidthBar(carriers: List<Carrier>, brand: Color) {
    val known = carriers.filter { (it.bandwidthKhz ?: 0) > 0 }
    if (known.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        known.forEachIndexed { i, c ->
            val weight by animateFloatAsState(c.bandwidthKhz!!.toFloat(), tween(500), label = "bw")
            Box(
                Modifier
                    .weight(weight)
                    .fillMaxHeight()
                    .background(carrierColor(c, i, brand)),
            )
        }
    }
}

@Composable
private fun carrierColor(carrier: Carrier, index: Int, brand: Color): Color = when {
    carrier.isPrimary -> brand
    carrier.source == CarrierSource.UNKNOWN -> Btmap.colors.faint
    else -> brand.copy(alpha = (0.65f - index * 0.15f).coerceAtLeast(0.3f))
}

@Composable
private fun CarrierTile(carrier: Carrier, fine: FineSignal?, index: Int, primaryRat: Rat, brand: Color, selected: Boolean, onClick: () -> Unit) {
    val id = carrier.identity
    val cell = carrier.cell
    val rat = carrier.rat
    val dbm = wholeDbm(cell, fine)
    val q = powerQuality(dbm, rat)
    val accent = carrierColor(carrier, index, brand)
    val interaction = remember { MutableInteractionSource() }
    val border by animateColorAsState(if (selected) accent.copy(alpha = 0.7f) else Color.Transparent, tween(250), label = "tileBorder")
    Row(
        Modifier
            .pressScale(interaction)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Btmap.colors.cardRaised)
            .border(1.dp, border, RoundedCornerShape(16.dp))
            .clickable(interaction, LocalIndication.current, onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 4.dp, height = 40.dp).clip(RoundedCornerShape(50)).background(accent))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.width(96.dp)) {
            Text(
                (if (rat == Rat.NR && primaryRat != Rat.NR) "5G " else "") + (carrier.band?.label ?: carrier.range?.label ?: "?"),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            )
            Text(
                listOfNotNull(carrier.band?.shortName, carrier.bandwidthLabel?.let { "$it MHz" }).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Tag(if (carrier.isPrimary) "PCell" else if (rat != primaryRat) "NR" else "SCell${index}")
                Spacer(Modifier.width(6.dp))
                Text(
                    id?.nodeLabel ?: when (carrier.source) {
                        CarrierSource.UNKNOWN -> tr("nieznana komórka", "unknown cell")
                        CarrierSource.STATION -> tr("pasmo wg BTMap", "band from BTMap")
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    color = if (id?.nodeLabel == null) Btmap.colors.muted else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                listOfNotNull(
                    carrier.physicalId?.let { "${physicalLabel(rat)} $it" },
                    carrier.channel?.let { "${channelLabel(rat)} $it" },
                    // The rest of the modem's list is exact; this band is what the phone used here before.
                    if (carrier.source == CarrierSource.LEARNED && carrier.range != null) tr("szacunek", "estimate") else null,
                ).joinToString("  ·  ").ifEmpty { " " },
                style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
            )
        }
        // Bounded, so "waiting for measurement" wraps here instead of squeezing the cell name to a few letters.
        Column(Modifier.padding(start = 8.dp).widthIn(max = 88.dp), horizontalAlignment = Alignment.End) {
            AnimatedNumber(dbm, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), q.color(), tenths = fine?.rsrp)
            if (dbm != null) {
                MiniBars(powerFraction(dbm), q.color())
                carrier.signalAgeMs?.takeIf { it >= 3_000 && fine?.rsrp == null }?.let {
                    Text(tr("${it / 1000} s temu", "${it / 1000} s ago", "${it / 1000} с тому"), style = MaterialTheme.typography.labelSmall, color = Btmap.colors.faint)
                }
            } else {
                Text(
                    if (carrier.band == null && carrier.source == CarrierSource.REPORTED) tr("modem nie podaje", "not reported") else tr("czekam na pomiar", "waiting for measurement"), style = MaterialTheme.typography.labelSmall, color = Btmap.colors.faint,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}

/** Remark on a match without a cell number; null when it needs none, also because no station is named. */
internal fun matchNote(match: pl.btmap.core.stations.StationRepository.NeighbourMatch?): String? =
    if (match == null || match.sure || !match.likely) null else tr("prawdopodobnie", "probably")

@Composable
private fun NeighbourRow(cell: Cell, state: LiveState, simPlmn: Plmn?, fine: FineSignal?) {
    val id = cell.identity
    val dbm = wholeDbm(cell, fine)
    // Neighbours come without a cell id; the station database names them by channel + PCI. When no
    // station is likelier than all others, none is named: a guess in a city is mostly a wrong one.
    val match = state.neighbourOf(cell, simPlmn)
    val station = state.stationOf(cell) ?: match?.takeIf { it.likely }?.station
    val away = station?.let { s -> state.fix?.let { Geo.distanceMeters(it.lat, it.lng, s.lat, s.lng) } }
    // Every neighbour stays on the list, however far.
    val subtitle = listOfNotNull(
        station?.address, away?.let(::formatDistance),
        matchNote(match),
    ).joinToString(" · ")
    val nodeLabel = id.nodeLabel ?: match?.takeIf { it.likely }?.nodeId?.let { node -> match.localCellId?.let { "$node:$it" } ?: node.toString() }
    ListRow(
        badge = (if (id.rat == Rat.NR) "5G " else if (id.rat != Rat.LTE) id.rat.generation + " " else "") + (id.band?.label ?: "?"),
        badgeStyle = PillStyle.OUTLINED,
        title = listOfNotNull(id.physicalId?.let { "${physicalLabel(id.rat)} $it" }, nodeLabel).joinToString("  "),
        subtitle = subtitle.takeIf { it.isNotEmpty() },
        subtitleMuted = match?.likely == false,
        channel = id.channel,
        dbm = dbm,
        quality = powerQuality(dbm, id.rat),
        trailing = null,
        tenths = fine?.rsrp,
    )
}

@Composable
private fun ListRow(
    badge: String,
    badgeStyle: PillStyle,
    title: String,
    subtitle: String?,
    channel: Int?,
    dbm: Int?,
    quality: Quality?,
    trailing: String?,
    subtitleMuted: Boolean = false,
    tenths: Int? = null,
) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(badge, Btmap.colors.muted, style = badgeStyle, modifier = Modifier.width(76.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1)
                val sub = listOfNotNull(channel?.toString(), trailing).joinToString("  ·  ")
                if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted)
            }
            AnimatedNumber(dbm, MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), quality.color(), tenths = tenths)
            Spacer(Modifier.width(8.dp))
            MiniBars(powerFraction(dbm), quality.color())
        }
        subtitle?.let {
            Text(
                it, style = MaterialTheme.typography.bodySmall, color = if (subtitleMuted) Btmap.colors.muted else Btmap.colors.accent,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 86.dp, top = 2.dp),
            )
        }
    }
}

// ---- Helpers -------------------------------------------------------------------------------

internal fun carrierKey(c: Carrier): String = "${c.rat}:${c.channel ?: (if (c.isPrimary) "p" else "?${c.bandwidthKhz}")}"

/**
 * The cell to show for a carrier: the measured one, or one built from its learned identity
 * (no signal) when the modem does not report the SCell separately.
 */
internal fun carrierCell(c: Carrier, primary: Cell): Cell {
    if (c.isPrimary) return primary
    c.cell?.let { return it }
    val id = (c.identity ?: CellIdentity(
        rat = c.rat, plmn = primary.identity.plmn, cid = null, nodeId = null, localCellId = null,
        areaCode = null, physicalId = c.physicalId, channel = c.channel, band = c.band,
    )).copy(band = c.band ?: c.identity?.band, bandwidthKhz = c.bandwidthKhz)
    return Cell(identity = id, signal = CellSignal(), role = CellRole.SECONDARY, taDistanceMeters = null, timestampNanos = 0)
}

fun formatDistance(m: Int): String = if (m >= 1000) "%.1f km".format(m / 1000.0) else "$m m"

internal fun physicalLabel(rat: Rat) = when (rat) {
    Rat.LTE, Rat.NR -> "PCI"
    Rat.WCDMA -> "PSC"
    Rat.GSM -> "BSIC"
}

internal fun channelLabel(rat: Rat) = when (rat) {
    Rat.LTE -> "EARFCN"
    Rat.NR -> "ARFCN"
    Rat.WCDMA -> "UARFCN"
    Rat.GSM -> "ARFCN"
}

@Composable
fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("BTMap", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            tr("Do odczytu komórek potrzebny jest dostęp do lokalizacji (Android ukrywa bez niego ID komórek) ", "Reading cells needs location access (without it Android hides cell IDs) ") +
                tr("oraz do stanu telefonu (lista kart SIM).", "and phone state access (the list of SIM cards)."),
            color = Btmap.colors.muted,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) { Text(tr("Nadaj uprawnienia", "Grant permissions")) }
    }
}
