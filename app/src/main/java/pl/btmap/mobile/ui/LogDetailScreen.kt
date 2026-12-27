package pl.btmap.mobile.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.btmap.core.LiveState
import pl.btmap.core.LogEntry
import pl.btmap.core.api.Station
import pl.btmap.core.location.Geo
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.CellMath
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.ui.theme.Btmap
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import pl.btmap.mobile.i18n.tr

/** Everything known about one logged cell: identity, radio, signal history and its BTMap station. */
@Composable
fun LogDetailScreen(
    entry: LogEntry,
    state: LiveState,
    stationUrl: (Station) -> String,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val id = entry.identity
    val operator = Operators.byPlmn(id.plmn)
    val brand = operator?.let { Btmap.colors.brand(Color(it.color)) } ?: Btmap.colors.accent
    val station = state.stationOf(entry)
    val match = state.matchOf(entry)
    val clock = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val isNode = id.rat == Rat.LTE || id.rat == Rat.NR

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.enterAnimation(0)) {
            BackChip(onBack)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${id.rat.generation} · ${id.band?.let { "${it.label} ${it.shortName}" } ?: id.rat.label}",
                    style = MaterialTheme.typography.labelLarge, color = brand,
                )
                Text(
                    id.nodeLabel ?: "—",
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(operator?.displayName ?: id.plmn?.toString() ?: "", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("SIM ${entry.slotIndex + 1}", style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
            }
        }

        // Signal history
        DetailCard(Modifier.enterAnimation(1)) {
            val dbm = entry.lastSignal.mainDbm
            val q = powerQuality(dbm, id.rat)
            Row(verticalAlignment = Alignment.Bottom) {
                AnimatedNumber(dbm, MaterialTheme.typography.displaySmall, q.color())
                Text(" dBm", style = MaterialTheme.typography.titleMedium, color = Btmap.colors.muted, modifier = Modifier.padding(bottom = 6.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(tr("NAJLEPSZY", "BEST"), style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
                    Text(entry.bestDbm?.let { "$it dBm" } ?: "—", style = MaterialTheme.typography.labelLarge, color = powerQuality(entry.bestDbm, id.rat).color())
                }
            }
            Spacer(Modifier.height(10.dp))
            Sparkline(entry.history, brand, Modifier.fillMaxWidth().height(96.dp))
            Spacer(Modifier.height(6.dp))
            Text(
                tr("${entry.samples} pomiarów · ${clock.format(Date(entry.firstSeenMillis))} – ${clock.format(Date(entry.lastSeenMillis))}", "${entry.samples} samples · ${clock.format(Date(entry.firstSeenMillis))} – ${clock.format(Date(entry.lastSeenMillis))}", "${entry.samples} вимірювань · ${clock.format(Date(entry.firstSeenMillis))} – ${clock.format(Date(entry.lastSeenMillis))}"),
                style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
            )
        }

        val areaLabel = if (isNode) "TAC" else "LAC"
        val pciLabel = when (id.rat) { Rat.LTE, Rat.NR -> "PCI"; Rat.WCDMA -> "PSC"; Rat.GSM -> "BSIC" }
        val channelLabel = when (id.rat) { Rat.LTE -> "EARFCN"; Rat.NR -> "NR-ARFCN"; Rat.WCDMA -> "UARFCN"; Rat.GSM -> "ARFCN" }
        // Where the station database lists other values: the database value struck through.
        val changed = DbChanges.of(id, state.dbCellOf(id))
        val previous = buildMap {
            changed.area?.let { put(areaLabel, it) }
            changed.pci?.let { put(pciLabel, it) }
            changed.channel?.let { put(channelLabel, it) }
        }

        // Identity
        DetailCard(Modifier.enterAnimation(2)) {
            CardTitle(tr("Identyfikacja", "Identity"))
            if (changed.any) {
                Text(
                    tr("Przekreślone na czerwono: wartość z bazy stacji, obok aktualna z sieci.", "Struck through in red: the value in the station database, next to it the current one."),
                    style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
                )
                Spacer(Modifier.height(8.dp))
            } else if (state.isNewInDb(id)) {
                Text(tr("Tej komórki nie ma jeszcze w bazie stacji.", "This cell is not in the station database yet."), style = MaterialTheme.typography.bodySmall, color = Btmap.colors.good)
                Spacer(Modifier.height(8.dp))
            }
            KeyValues(
                previous = previous,
                rows = listOf(
                    (if (id.rat == Rat.NR) "gNB" else if (id.rat == Rat.LTE) "eNB" else "RNC") to id.nodeId?.toString(),
                    "CID" to id.localCellId?.toString(),
                    tr("Sektor", "Sector") to (if (isNode) CellMath.sector(id.localCellId)?.toString() else null),
                    (if (id.rat == Rat.NR) "NCI" else "CI") to id.cid?.toString(),
                    areaLabel to id.areaCode?.toString(),
                    "PLMN" to id.plmn?.toString(),
                ),
            )
        }

        // Radio
        DetailCard(Modifier.enterAnimation(3)) {
            CardTitle("Radio")
            KeyValues(
                previous = previous,
                rows = listOf(
                    pciLabel to id.physicalId?.toString(),
                    channelLabel to id.channel?.toString(),
                    tr("Pasmo", "Band") to id.band?.let { "${it.shortName} · ${it.label} MHz" },
                    "DL" to id.band?.downlinkMhz?.let { "%.1f MHz".format(it) },
                    "UL" to id.band?.uplinkMhz?.takeIf { it != id.band?.downlinkMhz }?.let { "%.1f MHz".format(it) },
                    tr("Szerokość", "Bandwidth") to id.bandwidthKhz?.let { if (it % 1000 == 0) "${it / 1000} MHz" else "%.1f MHz".format(it / 1000.0) },
                    tr("Rola", "Role") to when (entry.lastRole) { CellRole.PRIMARY -> "PCell"; CellRole.SECONDARY -> "SCell / NR"; CellRole.NEIGHBOUR -> tr("sąsiednia", "neighbour") },
                ),
            )
        }

        // Where it was caught
        WhereCaughtCard(entry, station, Modifier.enterAnimation(4))

        // Last measurement
        DetailCard(Modifier.enterAnimation(4)) {
            CardTitle(tr("Ostatni pomiar", "Last measurement"))
            val s = entry.lastSignal
            KeyValues(
                when (id.rat) {
                    Rat.NR -> listOf(
                        "SS-RSRP" to s.ssRsrp?.let { "$it dBm" }, "SS-RSRQ" to s.ssRsrq?.let { "$it dB" },
                        "SS-SINR" to s.ssSinr?.let { "$it dB" }, "CSI-RSRP" to s.csiRsrp?.let { "$it dBm" },
                    )
                    Rat.LTE -> listOf(
                        "RSRP" to s.rsrp?.let { "$it dBm" }, "RSRQ" to s.rsrq?.let { "$it dB" },
                        "RSSI" to s.rssi?.let { "$it dBm" }, "SNR" to s.snr?.let { "$it dB" }, "CQI" to s.cqi?.toString(),
                    )
                    Rat.WCDMA -> listOf("RSCP" to s.rscp?.let { "$it dBm" }, "Ec/No" to s.ecno?.let { "$it dB" })
                    Rat.GSM -> listOf("RSSI" to s.rssi?.let { "$it dBm" }, "BER" to s.ber?.toString())
                } + listOf(
                    "TA" to (s.timingAdvance ?: s.timingAdvanceMicros)?.let { ta ->
                        "$ta" + (entry.lastTaMeters?.let { " · ${formatDistance(it)}" } ?: "")
                    },
                ),
            )
        }

        // Station
        if (station != null) {
            StationCard(station, entry, match, stationUrl, Modifier.enterAnimation(5))
        } else {
            DetailCard(Modifier.enterAnimation(5)) {
                CardTitle(tr("Stacja", "Station"))
                Text(tr("Tej komórki nie ma jeszcze w pobranej bazie stacji.", "This cell is not in the downloaded station database yet."), color = Btmap.colors.muted)
            }
        }

    }
}

/**
 * Where the cell was caught, on a small map: the last place (filled dot), the best reception
 * (ring) and the station when it is known (triangle), framed to fit them all.
 */
@Composable
private fun WhereCaughtCard(entry: LogEntry, station: Station?, modifier: Modifier) {
    val last = entry.lastFix ?: entry.bestFix ?: return
    val best = entry.bestFix
    val colors = Btmap.colors
    val context = LocalContext.current
    val clock = remember { SimpleDateFormat("d.MM HH:mm", Locale.getDefault()) }
    val accent = colors.accent.toArgb()
    val good = colors.good.toArgb()
    val bad = colors.bad.toArgb()
    DetailCard(modifier) {
        CardTitle(tr("Gdzie złapano", "Where it was caught"))
        val map = remember {
            createMap(context, colors.isDark).apply {
                setMultiTouchControls(false)
                // The page scrolls; the map only shows the places.
                setOnTouchListener { _, _ -> true }
            }
        }
        DisposableEffect(map) {
            map.onResume()
            onDispose { map.onPause(); map.onDetach() }
        }
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { map },
            modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)),
            update = { view ->
                val density = view.resources.displayMetrics.density
                val points = listOfNotNull(
                    org.osmdroid.util.GeoPoint(last.lat, last.lng),
                    best?.let { org.osmdroid.util.GeoPoint(it.lat, it.lng) },
                    station?.let { org.osmdroid.util.GeoPoint(it.lat, it.lng) },
                )
                view.overlays.removeAll { it is CaughtOverlay }
                view.overlays.add(CaughtOverlay(last, best, station, density, accent, good, bad))
                view.post {
                    if (points.size == 1 || points.distinct().size == 1) {
                        view.controller.setZoom(16.0)
                        view.controller.setCenter(points.first())
                    } else {
                        view.zoomToBoundingBox(org.osmdroid.util.BoundingBox.fromGeoPointsSafe(points).increaseByScale(1.6f), false)
                        if (view.zoomLevelDouble > 17.0) view.controller.setZoom(17.0)
                    }
                }
                view.invalidate()
            },
        )
        Spacer(Modifier.height(8.dp))
        Legend(colors.accent, tr("ostatnio tutaj · ${clock.format(Date(entry.lastSeenMillis))}", "last here · ${clock.format(Date(entry.lastSeenMillis))}", "востаннє тут · ${clock.format(Date(entry.lastSeenMillis))}"))
        if (best != null) Legend(colors.good, tr("najlepszy odbiór${entry.bestDbm?.let { " · $it dBm" } ?: ""}", "best reception${entry.bestDbm?.let { " · $it dBm" } ?: ""}", "найкращий прийом${entry.bestDbm?.let { " · $it dBm" } ?: ""}"), ring = true)
        if (station != null) Legend(colors.bad, tr("stacja · ${station.address}", "station · ${station.address}", "станція · ${station.address}"), triangle = true)
        Spacer(Modifier.height(4.dp))
        Text(
            "%.5f°  %.5f°".format(Locale.ROOT, last.lat, last.lng) + (last.accuracyMeters?.let { tr(" · ±${it.toInt()} m", " · ±${it.toInt()} m") } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = colors.muted,
        )
    }
}

@Composable
private fun Legend(color: Color, text: String, ring: Boolean = false, triangle: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Canvas(Modifier.width(12.dp).height(12.dp)) {
            when {
                triangle -> drawPath(Path().apply {
                    moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
                }, color)
                ring -> drawCircle(color, radius = size.minDimension / 2 - 1.5.dp.toPx(), style = Stroke(2.5.dp.toPx()))
                else -> drawCircle(color, radius = size.minDimension / 2)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted, maxLines = 1)
    }
}

/** Draws the last place, the best reception and the station, with a line from the phone to the station. */
private class CaughtOverlay(
    private val last: pl.btmap.core.location.GeoFix,
    private val best: pl.btmap.core.location.GeoFix?,
    private val station: Station?,
    private val density: Float,
    private val accent: Int,
    private val good: Int,
    private val bad: Int,
) : org.osmdroid.views.overlay.Overlay() {
    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.FILL }
    private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
    private val p = android.graphics.Point()

    override fun draw(canvas: android.graphics.Canvas, mapView: org.osmdroid.views.MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection
        fun at(lat: Double, lng: Double): android.graphics.PointF {
            proj.toPixels(org.osmdroid.util.GeoPoint(lat, lng), p)
            return android.graphics.PointF(p.x.toFloat(), p.y.toFloat())
        }
        val lastP = at(last.lat, last.lng)
        station?.let {
            val s = at(it.lat, it.lng)
            stroke.color = bad; stroke.strokeWidth = 2f * density
            stroke.pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
            canvas.drawLine(lastP.x, lastP.y, s.x, s.y, stroke)
            stroke.pathEffect = null
            val h = 9f * density
            val tri = android.graphics.Path().apply { moveTo(s.x, s.y - h); lineTo(s.x + h, s.y + h * 0.8f); lineTo(s.x - h, s.y + h * 0.8f); close() }
            fill.color = bad; canvas.drawPath(tri, fill)
            stroke.color = android.graphics.Color.WHITE; stroke.strokeWidth = 1.5f * density; canvas.drawPath(tri, stroke)
        }
        best?.let {
            val b = at(it.lat, it.lng)
            stroke.color = good; stroke.strokeWidth = 3f * density
            canvas.drawCircle(b.x, b.y, 10f * density, stroke)
        }
        fill.color = android.graphics.Color.WHITE; canvas.drawCircle(lastP.x, lastP.y, 8f * density, fill)
        fill.color = accent; canvas.drawCircle(lastP.x, lastP.y, 6f * density, fill)
    }
}

@Composable
private fun StationCard(station: Station, entry: LogEntry, match: pl.btmap.core.stations.StationRepository.NeighbourMatch?, stationUrl: (Station) -> String, modifier: Modifier) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val fix = entry.lastFix ?: entry.bestFix
    val dist = fix?.let { Geo.distanceMeters(it.lat, it.lng, station.lat, station.lng) }
    val bearing = fix?.let { Geo.bearing(it.lat, it.lng, station.lat, station.lng) }
    DetailCard(
        modifier
            .pressScale(interaction)
            .clickable(interaction, LocalIndication.current) {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(stationUrl(station))))
            },
    ) {
        CardTitle(tr("Stacja BTMap", "BTMap station"))
        Row(verticalAlignment = Alignment.CenterVertically) {
            PinIcon(Btmap.colors.accent)
            Spacer(Modifier.width(10.dp))
            Text(station.address, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Btmap.colors.accent, modifier = Modifier.weight(1f))
        }
        if (match != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(tr("Dobrana po kanale, PCI i miejscu, bo telefon nie podał numeru komórki", "Matched by channel, PCI and place, as the phone gave no cell number"), matchNote(match)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
            )
        }
        Spacer(Modifier.height(8.dp))
        KeyValues(
            listOf(
                "ID" to station.stationId,
                tr("Pasma", "Bands") to station.bands.takeIf { it.isNotEmpty() }?.joinToString(" · "),
                tr("Operatorzy", "Operators") to station.operators.takeIf { it.isNotEmpty() }?.joinToString(", "),
                tr("Odległość", "Distance") to dist?.let(::formatDistance),
                tr("Kierunek", "Bearing") to bearing?.let { "${it.toInt()}° ${compass(it)}" },
            ),
        )
        Spacer(Modifier.height(6.dp))
        Text(tr("Otwórz w BTMap →", "Open in BTMap →"), style = MaterialTheme.typography.labelLarge, color = Btmap.colors.accent)
    }
}

private fun compass(deg: Double): String =
    listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[(((deg + 22.5) % 360) / 45).toInt()]

@Composable
private fun DetailCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Btmap.colors.card)
            .border(1.dp, Btmap.colors.cardBorder, shape)
            .padding(18.dp),
    ) { content() }
}

@Composable
private fun CardTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted, modifier = Modifier.padding(bottom = 10.dp))
}

@Composable
private fun KeyValues(rows: List<Pair<String, String?>>, previous: Map<String, String> = emptyMap()) {
    val shown = rows.filter { it.second != null }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.chunked(2).forEach { pair ->
            Row {
                pair.forEach { (k, v) ->
                    Column(Modifier.weight(1f)) {
                        Text(k, style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
                        val old = previous[k]
                        if (old != null) ChangedValue(old, v!!)
                        else Text(v!!, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun BackChip(onBack: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val c = MaterialTheme.colorScheme.onSurface
    Canvas(
        Modifier
            .pressScale(interaction)
            .clip(RoundedCornerShape(14.dp))
            .background(Btmap.colors.cardRaised)
            .clickable(interaction, LocalIndication.current, onClick = onBack)
            .padding(12.dp)
            .width(20.dp)
            .height(20.dp),
    ) {
        val stroke = 2.2.dp.toPx()
        drawLine(c, Offset(size.width * 0.62f, size.height * 0.18f), Offset(size.width * 0.28f, size.height / 2), stroke, StrokeCap.Round)
        drawLine(c, Offset(size.width * 0.28f, size.height / 2), Offset(size.width * 0.62f, size.height * 0.82f), stroke, StrokeCap.Round)
    }
}

/** Signal-history line with a soft gradient fill that draws itself in from the left. */
@Composable
private fun Sparkline(values: List<Int>, color: Color, modifier: Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val track = Btmap.colors.meterTrack
    if (values.size < 2) {
        Text(tr("Za mało pomiarów na wykres", "Not enough samples for a chart"), modifier = modifier.padding(top = 30.dp), color = Btmap.colors.faint, style = MaterialTheme.typography.bodySmall)
        return
    }
    val min = (values.min() - 3).toFloat()
    val max = (values.max() + 3).toFloat()
    Canvas(modifier) {
        val stepX = size.width / (values.size - 1)
        fun y(v: Int) = size.height - (v - min) / (max - min) * size.height
        // Mid guide line
        drawLine(track, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx())
        val line = Path().apply {
            values.forEachIndexed { i, v -> if (i == 0) moveTo(0f, y(v)) else lineTo(i * stepX, y(v)) }
        }
        val fill = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        clipRect(right = size.width * progress.value) {
            drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
            drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
