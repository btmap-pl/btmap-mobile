package pl.btmap.mobile.ui

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.net.Uri
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.TilesOverlay
import pl.btmap.core.LiveState
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.location.GpsTrouble
import pl.btmap.core.model.CellIdentity
import pl.btmap.core.model.Plmn
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationDb
import pl.btmap.core.stations.StationLocator
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.nova.AddStationButton
import pl.btmap.mobile.ui.nova.ChipText
import pl.btmap.mobile.ui.nova.CoverageChips
import pl.btmap.mobile.ui.nova.CoverageLegend
import pl.btmap.mobile.ui.nova.CoverageScale
import pl.btmap.mobile.ui.nova.CoverageStep
import pl.btmap.mobile.ui.nova.CoverageStyle
import pl.btmap.mobile.ui.nova.MapChip
import pl.btmap.mobile.ui.nova.MapNote
import pl.btmap.mobile.ui.nova.NovaIcons
import pl.btmap.mobile.ui.nova.NovaSwitch
import pl.btmap.mobile.ui.nova.RoundButton
import pl.btmap.mobile.ui.nova.RouteChips
import pl.btmap.mobile.ui.nova.StationPreview
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import pl.btmap.mobile.i18n.tr
import pl.btmap.core.model.Rat
import org.osmdroid.util.BoundingBox
import pl.btmap.mobile.i18n.Lang
import pl.btmap.core.track.TrackRecorder
import pl.btmap.core.track.TrackPoint

private enum class MapMode(private val pl: String, private val en: String) {
    STATIONS("Nadajniki", "Stations"), COVERAGE("Zasięg", "Coverage");

    val label: String get() = tr(pl, en)
}

/** The station the SIM in [slot] is connected to, for highlighting. */
private data class Connected(val slot: Int, val lat: Double, val lng: Double, val color: Int, val label: String, val on: Int = AColor.WHITE)

private data class CoverageLayer(val tech: String, val band: String, val cells: Int, /** Squares where the band was aggregated (4G+). */ val aggregated: Int)

/** [layers] by operator; [legend] has the colours the server draws with, empty when it only knows the flat map. */
private class CoverageMeta(val version: String, val layers: Map<String, List<CoverageLayer>>, val legend: Map<CoverageStyle, List<CoverageStep>>)

/**
 * Map tab: transmitter map from the downloaded station database (with the stations the SIMs are
 * connected to highlighted and linked to the phone) or the crowdsourced coverage map from BTMap.
 */
@Composable
fun MapScreen(state: LiveState, apiBase: String, stationUrl: (pl.btmap.core.api.Station) -> String, contentPadding: PaddingValues) {
    val context = LocalContext.current
    val app = context.applicationContext as BtmapApp
    val colors = Btmap.colors
    val scope = rememberCoroutineScope()
    var mode by rememberSaveable { mutableStateOf(MapMode.STATIONS) }
    val dataSim = state.snapshot.sims.firstOrNull { it.isDataSim } ?: state.snapshot.sims.firstOrNull()
    var operator by rememberSaveable { mutableStateOf(dataSim?.operator?.btmapName ?: "Plus") }
    var layerKey by rememberSaveable { mutableStateOf("") } // "LTE|1800" or "" for all bands
    // Country under the map centre: the coverage chips list its networks (Poland, Romania, Ukraine).
    var mapMcc by rememberSaveable { mutableStateOf(pl.btmap.core.radio.Countries.byMcc(dataSim?.registeredPlmn?.mcc)?.mcc ?: "260") }
    val networks = remember(mapMcc) { Operators.networksOf(mapMcc) }
    LaunchedEffect(networks) { if (networks.none { it.btmapName == operator }) { operator = networks.first().btmapName; layerKey = "" } }
    var layers by remember { mutableStateOf<Map<String, List<CoverageLayer>>>(emptyMap()) }
    var version by remember { mutableStateOf("0") }
    var legend by remember { mutableStateOf<Map<CoverageStyle, List<CoverageStep>>>(emptyMap()) }
    var style by rememberSaveable { mutableStateOf(CoverageStyle.NETWORK) }
    // A single band has one technology, so that map is always of all bands.
    fun colourBy(s: CoverageStyle) { style = s; if (s == CoverageStyle.TECH) layerKey = "" }
    var selected by remember { mutableStateOf<MapStation?>(null) }
    val account = app.account
    var askSignIn by remember { mutableStateOf<EditorStart?>(null) }
    var zoom by remember { mutableStateOf(13.0) }
    var loadedSites by remember { mutableStateOf(0) }
    // Stations come live from btmap.pl; a downloaded BTSearch copy (or the user's own file) can be
    // shown instead, e.g. offline.
    var showLocal by rememberSaveable { mutableStateOf(false) }
    val dbVersion by app.core.stations.version.collectAsStateWithLifecycle()
    val localLabel = remember(dbVersion) {
        when {
            app.core.stations.info(pl.btmap.core.stations.StationSource.BTSEARCH) != null -> "BTSearch"
            app.core.stations.info(pl.btmap.core.stations.StationSource.CUSTOM) != null -> "NTM"
            else -> null
        }
    }
    if (localLabel == null && showLocal) showLocal = false
    var stationsError by remember { mutableStateOf(false) }
    var stationsLoading by remember { mutableStateOf(false) }

    val mapView = remember { createMap(context, colors.isDark, colors.nova) }
    val stationsOverlay = remember { StationsOverlay { site -> selected = site } }
    val trackOverlay = remember { TrackOverlay(context.resources.displayMetrics.density, androidx.core.content.res.ResourcesCompat.getFont(context, pl.btmap.mobile.R.font.manrope_bold)) }
    stationsOverlay.routeDistance = trackOverlay::distancePx
    stationsOverlay.pins = if (colors.nova) remember { pl.btmap.mobile.ui.nova.PinPainter(context.resources.displayMetrics.density) } else null
    stationsOverlay.outline = colors.surfaces?.background?.toArgb() ?: 0
    var details by remember { mutableStateOf(false) }

    // Routes travelled, coloured by the data SIM's signal. A trip is picked by its start time;
    // null follows the latest one. Reloaded as soon as a point is added (e.g. on a new cell).
    var showTrack by rememberSaveable { mutableStateOf(false) }
    var tripStart by rememberSaveable { mutableStateOf<Long?>(null) }
    var showTrips by remember { mutableStateOf(false) }
    var trips by remember { mutableStateOf<List<List<TrackPoint>>>(emptyList()) }
    LaunchedEffect(showTrack) {
        if (!showTrack) { trips = emptyList(); return@LaunchedEffect }
        var fitted = false
        app.core.track.version.collect {
            trips = withContext(Dispatchers.IO) { app.core.track.trips() }
            val trip = trips.firstOrNull { it.first().timeMillis == tripStart } ?: trips.lastOrNull()
            if (!fitted && trip != null) { fitTrip(mapView, trip); fitted = true }
            delay(1_000)
        }
    }
    val trip = if (showTrack) trips.firstOrNull { it.first().timeMillis == tripStart } ?: trips.lastOrNull() else null
    val tripIndex = trip?.let { t -> trips.size - 1 - trips.indexOf(t) } ?: 0
    val pickTrip: (Int) -> Unit = { i ->
        trips.getOrNull(trips.size - 1 - i)?.let { t ->
            tripStart = if (i == 0) null else t.first().timeMillis
            fitTrip(mapView, t)
        }
    }
    trackOverlay.trip = trip.orEmpty()
    // The point of the route touched on the map, by its time; it stays when a new point is added.
    var pointAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var routeTouched by rememberSaveable { mutableStateOf(false) }
    trackOverlay.onTap = { p -> pointAt = p.timeMillis; routeTouched = true }
    val pointIndex = remember(trip, pointAt) { pointAt?.let { t -> trip?.indexOfFirst { it.timeMillis == t } }?.takeIf { it >= 0 } }
    val point = pointIndex?.let { trip?.get(it) }
    var pointSim by remember { mutableStateOf(0) }
    val reading = point?.readings?.let { it.getOrNull(pointSim) ?: it.first() }
    val pointIdentity = remember(reading) { reading?.identity }
    val pointFix = point?.let { GeoFix(it.lat, it.lng, null, null, null, null, it.timeMillis, "track") }
    LaunchedEffect(pointIdentity) {
        val id = pointIdentity ?: return@LaunchedEffect
        delay(250) // while the slider moves, only the cell it stops on is looked up
        app.core.ensureStation(id, id.plmn, pointFix)
    }
    val pointStation = pointIdentity?.let { state.stationOf(it, it.plmn, pointFix) }
    trackOverlay.selected = point
    trackOverlay.station = pointStation?.let { GeoPoint(it.lat, it.lng) }
    // Where a station missing from the database may stand, for as long as the point stays on its cells.
    val nodeKey = pointIdentity?.takeIf { StationLocator.canLocate(it) }?.let { "${it.rat}:${it.plmn?.numeric}:${it.nodeId}" }
    var locating by remember(nodeKey) { mutableStateOf(false) }
    var located by remember(nodeKey) { mutableStateOf<StationLocator.Estimate?>(null) }
    var askedToLocate by remember(nodeKey) { mutableStateOf(false) }
    LaunchedEffect(nodeKey, askedToLocate) {
        val id = pointIdentity
        if (!askedToLocate || id == null) return@LaunchedEffect
        locating = true
        val all = trips
        located = withContext(Dispatchers.Default) {
            val points = all.flatten()
            StationLocator.estimate(StationLocator.heard(points, id), StationLocator.elsewhere(points, id))
        }
        locating = false
    }
    trackOverlay.circles = if (point != null && pointStation == null) listOfNotNull(located?.place, located?.other) else emptyList()
    trackOverlay.sectors = if (point != null && pointStation == null) located?.sectors.orEmpty() else emptyList()
    trackOverlay.night = colors.isDark
    var cardHeight by remember { mutableStateOf(0) }
    var topHeight by remember { mutableStateOf(0) }
    LaunchedEffect(point, cardHeight) {
        val p = point ?: return@LaunchedEffect
        if (cardHeight == 0 || located != null) return@LaunchedEffect
        val at = mapView.projection.toPixels(GeoPoint(p.lat, p.lng), null)
        val margin = (24 * context.resources.displayMetrics.density).toInt()
        val bottom = mapView.height - cardHeight
        // Under the card, the buttons at the top or off the screen: into the middle of what is free.
        if (at.x !in margin..mapView.width - margin || at.y !in topHeight + margin..bottom - margin) {
            mapView.controller.animateTo(mapView.projection.fromPixels(at.x, at.y + mapView.height / 2 - (topHeight + bottom) / 2))
        }
    }
    // Once, when the estimate arrives and the card has grown by its text; the map is then the user's.
    LaunchedEffect(located) {
        val e = located ?: return@LaunchedEffect
        delay(120)
        fitCircles(mapView, listOfNotNull(e.place.copy(radiusM = maxOf(e.place.radiusM, 400)), e.other), topHeight, cardHeight)
    }
    LaunchedEffect(trip, point, pointStation, located) { mapView.invalidate() }
    androidx.activity.compose.BackHandler(point != null) { pointAt = null }
    var coverageOverlay by remember { mutableStateOf<TilesOverlay?>(null) }

    // Coverage filter list: on opening the coverage map, send this phone's queued measurements
    // first, and reload whenever an upload lands.
    val uploads by app.core.coverageUploads.collectAsStateWithLifecycle()
    val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
    LaunchedEffect(mode) {
        if (mode == MapMode.COVERAGE && app.settings.settings.value.coverageConsent == true) {
            pl.btmap.mobile.work.CoverageUploadWorker.runNow(context, app.settings.settings.value.coverageMobileData)
        }
    }
    LaunchedEffect(apiBase, mode, uploads) {
        if (mode != MapMode.COVERAGE) return@LaunchedEffect
        withContext(Dispatchers.IO) { runCatching { fetchMeta(apiBase) }.getOrNull() }?.let { version = it.version; layers = it.layers; legend = it.legend }
    }

    // Station loading, debounced on map movement.
    var loadJob by remember { mutableStateOf<Job?>(null) }
    fun reloadStations() {
        loadJob?.cancel()
        loadJob = scope.launch {
            delay(if (showLocal) 250 else 400)
            zoom = mapView.zoomLevelDouble
            if (mode != MapMode.STATIONS || zoom < minStationZoom(showLocal)) {
                stationsOverlay.sites = emptyList(); loadedSites = 0; stationsError = false; mapView.invalidate(); return@launch
            }
            val box = mapView.boundingBox
            val sites = if (showLocal) {
                withContext(Dispatchers.IO) { app.core.stations.localSitesIn(box.latSouth, box.lonWest, box.latNorth, box.lonEast) }
                    .map { it.toMapStation() }
            } else {
                stationsLoading = true
                // Moving the map cancels the request in flight: that is not a connection error, so
                // the cancellation is passed on instead of being reported as one.
                val towers = try {
                    Result.success(app.core.api.towersIn(box.latSouth, box.lonWest, box.latNorth, box.lonEast, zoom.toInt()))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.w("BtmapMap", "Stations from btmap.pl failed", e)
                    Result.failure(e)
                } finally {
                    stationsLoading = false
                }
                stationsError = towers.isFailure
                // Offline: keep what is on the map rather than emptying it.
                towers.getOrNull()?.let { withContext(Dispatchers.Default) { groupTowers(it) } } ?: return@launch
            }
            stationsOverlay.sites = sites
            loadedSites = sites.size
            mapView.invalidate()
        }
    }

    DisposableEffect(mapView) {
        mapView.overlays.add(trackOverlay)
        mapView.overlays.add(stationsOverlay)
        val listener = object : MapListener {
            private fun moved() {
                reloadStations()
                val c = mapView.mapCenter
                pl.btmap.core.radio.Countries.at(c.latitude, c.longitude)?.let { mapMcc = it.mcc }
            }
            override fun onScroll(event: ScrollEvent?): Boolean { moved(); return false }
            override fun onZoom(event: ZoomEvent?): Boolean { moved(); return false }
        }
        mapView.addMapListener(listener)
        mapView.onResume()
        onDispose {
            mapView.removeMapListener(listener)
            mapView.onPause()
        }
    }

    // First fix: centre on the phone once.
    var centred by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.fix != null) {
        val fix = state.fix ?: return@LaunchedEffect
        if (!centred) {
            mapView.controller.setZoom(14.0)
            mapView.controller.setCenter(GeoPoint(fix.lat, fix.lng))
            centred = true
        }
        reloadStations()
    }

    // Live data for the overlay: my position and the stations the SIMs use.
    val connected = state.snapshot.sims.mapNotNull { sim ->
        val station = sim.primary?.let(state::stationOf) ?: return@mapNotNull null
        val c = sim.operator?.let { colors.brand(Color(it.color)) } ?: colors.accent
        if (colors.nova) pl.btmap.mobile.ui.theme.Palettes.of(sim.operator).let { return@mapNotNull Connected(sim.slotIndex, station.lat, station.lng, it.base.toArgb(), "SIM ${sim.slotIndex + 1}", it.on.toArgb()) }
        Connected(sim.slotIndex, station.lat, station.lng, c.toArgb(), "SIM ${sim.slotIndex + 1}")
    }
    stationsOverlay.me = state.fix?.let { GeoPoint(it.lat, it.lng) }
    stationsOverlay.connected = connected
    stationsOverlay.showStations = mode == MapMode.STATIONS
    stationsOverlay.selectedId = selected?.key
    LaunchedEffect(connected, state.fix, mode) { mapView.invalidate() }

    // Coverage tile layer for the chosen operator / band.
    LaunchedEffect(mode, operator, layerKey, version, apiBase, style, legend.isEmpty()) {
        coverageOverlay?.let { mapView.overlays.remove(it); it.onDetach(mapView) }
        coverageOverlay = null
        if (mode == MapMode.COVERAGE) {
            val (tech, band) = layerKey.split('|').let { if (it.size == 2) it[0] to it[1] else null to null }
            val source = CoverageTileSource(apiBase, operator, tech, band, version, style.takeIf { it in legend })
            val tiles = MapTileProviderBasic(context, source)
            // The map only listens to its own tiles: without this the new ones show up when it is moved.
            tiles.tileRequestCompleteHandlers.add(org.osmdroid.tileprovider.util.SimpleInvalidationHandler(mapView))
            val overlay = TilesOverlay(tiles, context).apply {
                loadingBackgroundColor = AColor.TRANSPARENT
                loadingLineColor = AColor.TRANSPARENT
            }
            mapView.overlays.add(0, overlay)
            coverageOverlay = overlay
        }
        selected = null
        reloadStations()
    }
    LaunchedEffect(showLocal, dbVersion, apiBase) { reloadStations() }

    Box(Modifier.fillMaxSize()) {
        // Clipped: osmdroid otherwise draws over the screen's title.
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize().clipToBounds())

        if (colors.nova) Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { topHeight = it.height }
                .padding(top = androidx.compose.foundation.layout.WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp, start = 12.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NovaSwitch(MapMode.entries.map { it to if (it == MapMode.STATIONS) tr("Stacje", "Stations") else it.label }, mode, { mode = it })
            state.gpsTrouble?.let { MapNote(gpsTroubleText(it, state.fix?.provider.let { p -> p != null && p != "gps" })) }
            if (mode == MapMode.COVERAGE) {
                CoverageChips(networks, operator, { operator = it; layerKey = "" }, layers[operator].orEmpty().map { "${it.tech}|${it.band}" to "${it.tech} ${it.band}" }, layerKey, legend.keys, style, ::colourBy) { layerKey = it }
            } else {
                RouteChips(
                    showTrack, trip?.let { TrackRecorder.lengthMeters(it) / 1000.0 }, tripIndex, trips.size,
                    onShow = { tripStart = null; showTrack = true }, onHide = { showTrack = false },
                    onOlder = { pickTrip((tripIndex + 1).coerceAtMost(trips.size - 1)) }, onNewer = { pickTrip((tripIndex - 1).coerceAtLeast(0)) },
                    onMenu = { showTrack = true; showTrips = true },
                ) {
                    if (localLabel != null && point == null) listOf(false to "BTMap", true to localLabel).forEach { (isLocal, label) ->
                        MapChip({ showLocal = isLocal }, showLocal == isLocal, colors.surfaces!!.text, colors.surfaces!!.background) { ChipText(label, it) }
                    }
                }
                if (trip != null && !routeTouched) MapNote(tr("Dotknij trasy, aby zobaczyć komórkę i sygnał w tym miejscu", "Tap the route to see the cell and signal at that place"))
                if (zoom < minStationZoom(showLocal)) MapNote(tr("Przybliż mapę, aby zobaczyć nadajniki", "Zoom in to see stations"))
                else if (!showLocal && stationsError) MapNote(tr("Brak połączenia z btmap.pl — stacje pojawią się po powrocie internetu", "Cannot reach btmap.pl — stations will appear once you are back online"))
            }
        } else Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { topHeight = it.height }
                .padding(top = contentPadding.calculateTopPadding() + 4.dp, start = 12.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Mode switch.
            Row(
                Modifier
                    .shadow(10.dp, RoundedCornerShape(16.dp))
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.card)
                    .padding(4.dp),
            ) {
                MapMode.entries.forEach { m ->
                    val on = m == mode
                    val bg by animateColorAsState(if (on) colors.accent.copy(alpha = 0.18f) else Color.Transparent, tween(200), label = "mapMode")
                    Text(
                        m.label,
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .clickable { mode = m }
                            .padding(vertical = 10.dp),
                        color = if (on) colors.accent else colors.muted,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }

            AnimatedVisibility(mode == MapMode.COVERAGE, enter = fadeIn() + slideInVertically(), exit = fadeOut() + slideOutVertically()) {
                Column(
                    Modifier
                        .shadow(10.dp, RoundedCornerShape(16.dp))
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.card)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        networks.forEach { op ->
                            val name = op.btmapName
                            ChipButton(name, operator == name, colors.brand(Color(op.color))) { operator = name; layerKey = "" }
                        }
                    }
                    val available = layers[operator].orEmpty()
                    if (legend.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CoverageStyle.entries.forEach { s -> ChipButton(s.label, style == s, colors.accent) { colourBy(s) } }
                        }
                        legend[style]?.let { CoverageScale(it) }
                    }
                    if (style != CoverageStyle.TECH || legend.isEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ChipButton(tr("Wszystkie pasma", "All bands"), layerKey == "", colors.accent) { layerKey = "" }
                        available.forEach { l ->
                            val key = "${l.tech}|${l.band}"
                            ChipButton("${l.tech} ${l.band}", layerKey == key, colors.accent) { layerKey = key }
                        }
                    }
                    if (available.isEmpty()) {
                        Text(
                            tr("Brak jeszcze pomiarów $operator. Pojawią się, gdy użytkownicy BTMap je prześlą.", "No $operator measurements yet. They will appear once BTMap users send them.", "Вимірювань $operator ще немає. Вони з’являться, коли їх надішлють користувачі BTMap."),
                            style = MaterialTheme.typography.bodySmall, color = colors.muted,
                        )
                    }
                    val consent = currentSettings.coverageConsent == true
                    val pending = remember(uploads, state.snapshot.timestampMillis) { app.core.coverage.pending }
                    Text(
                        when {
                            !consent -> tr("Twoje pomiary nie są wysyłane — włącz w Ustawienia → Pomiary", "Your measurements are not being sent — turn it on in Settings → Measurements")
                            pending > 0 -> tr("Twoje pomiary czekające na wysłanie: $pending", "Your measurements waiting to be sent: $pending", "Ваші вимірювання чекають на надсилання: $pending")
                            else -> tr("Twoje pomiary są wysłane", "Your measurements are sent")
                        },
                        style = MaterialTheme.typography.labelSmall, color = colors.faint,
                    )
                }
            }

            if (mode == MapMode.STATIONS) {
                TrackChip(
                    shown = showTrack,
                    trip = trip,
                    index = tripIndex,
                    count = trips.size,
                    onShow = { tripStart = null; showTrack = true },
                    onHide = { showTrack = false },
                    onOlder = { pickTrip((tripIndex + 1).coerceAtMost(trips.size - 1)) },
                    onNewer = { pickTrip((tripIndex - 1).coerceAtLeast(0)) },
                    onMenu = { showTrack = true; showTrips = true },
                )
                if (trip != null && !routeTouched) MapHint(tr("Dotknij trasy, aby zobaczyć komórkę i sygnał w tym miejscu", "Tap the route to see the cell and signal at that place"))
            }

            state.gpsTrouble?.let { MapHint(gpsTroubleText(it, state.fix?.provider.let { p -> p != null && p != "gps" })) }
            // Out of the way while a point's card is open: small screens have little map left.
            if (mode == MapMode.STATIONS && localLabel != null && point == null) {
                SourceSwitch(showLocal, localLabel, stationsLoading) { showLocal = it }
            }
            if (mode == MapMode.STATIONS && zoom < minStationZoom(showLocal)) {
                MapHint(tr("Przybliż mapę, aby zobaczyć nadajniki", "Zoom in to see stations"))
            } else if (mode == MapMode.STATIONS && !showLocal && stationsError) {
                MapHint(tr("Brak połączenia z btmap.pl — stacje pojawią się po powrocie internetu", "Cannot reach btmap.pl — stations will appear once you are back online"))
            }
        }

        // Add a station here: at the phone's position, or the map centre without a fix.
        val addStation: () -> Unit = {
            val c = mapView.mapCenter
            val start = EditorStart(state.fix?.lat ?: c.latitude, state.fix?.lng ?: c.longitude, preferredOperator(state.snapshot.sims))
            if (account.isSignedIn) EditorHost.open(start) { status -> if (status == "APPROVED") reloadStations() } else askSignIn = start
        }
        if (colors.nova && point == null) {
            val low = contentPadding.calculateBottomPadding() + 12.dp
            Column(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = low), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("© OpenStreetMap", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelSmall, color = colors.surfaces!!.text.copy(alpha = 0.75f))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (mode == MapMode.STATIONS) AddStationButton(onClick = addStation)
                    else {
                        val consent = currentSettings.coverageConsent == true
                        val pending = remember(uploads, state.snapshot.timestampMillis) { app.core.coverage.pending }
                        CoverageLegend(
                            networks.firstOrNull { it.btmapName == operator }, if (version == "0") null else layers[operator].orEmpty().filter { layerKey == "" || "${it.tech}|${it.band}" == layerKey }.sumOf { it.cells },
                            when {
                                !consent -> tr("Twoje pomiary nie są wysyłane", "Your measurements are not being sent")
                                pending > 0 -> tr("Twoje pomiary czekające na wysłanie: $pending", "Your measurements waiting to be sent: $pending", "Ваші вимірювання чекають на надсилання: $pending")
                                else -> null
                            },
                            Modifier.weight(1f, fill = false),
                            legend[style].orEmpty(),
                            if (style == CoverageStyle.TECH && layers[operator].orEmpty().none { it.aggregated > 0 }) tr("4G+ pojawi się z pomiarów tej wersji aplikacji", "4G+ will appear with measurements from this version of the app") else null,
                        )
                    }
                    if (mode == MapMode.STATIONS) Spacer(Modifier.weight(1f)) else Spacer(Modifier.width(8.dp).weight(0.001f))
                    RoundButton(NovaIcons.LocateFixed, tr("Moja pozycja", "My position"), size = 58.dp, background = colors.surfaces!!.floating, shape = RoundedCornerShape(20.dp)) {
                        state.fix?.let { mapView.controller.animateTo(GeoPoint(it.lat, it.lng), 15.0, 600L) }
                    }
                }
                StationPreview(selected.takeIf { mode == MapMode.STATIONS && !details }, state.fix, onClose = { selected = null; mapView.invalidate() }, onDetails = { details = true })
            }
        }
        if (!colors.nova && mode == MapMode.STATIONS && point == null) {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = addStation,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = contentPadding.calculateBottomPadding() + 12.dp),
                shape = RoundedCornerShape(18.dp),
                containerColor = colors.accent,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Add, null) },
                text = { Text(tr("Dodaj stację", "Add station"), fontWeight = FontWeight.Bold) },
            )
        }

        // Locate me.
        if (!colors.nova && point == null) Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 12.dp)
                .size(52.dp)
                .shadow(10.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .background(colors.card)
                .clickable {
                    state.fix?.let { mapView.controller.animateTo(GeoPoint(it.lat, it.lng), 15.0, 600L) }
                },
            contentAlignment = Alignment.Center,
        ) { LiveIcon(colors.accent) }

        if (trip != null && point != null && reading != null) {
            RoutePointCard(
                trip = trip,
                index = pointIndex,
                sim = pointSim.coerceAtMost(point.readings.size - 1),
                reading = reading,
                identity = pointIdentity,
                station = pointStation,
                note = pointIdentity?.takeIf { state.stationOf(it, pointFix) == null }?.let { matchNote(state.matchOf(it, it.plmn, pointFix)) },
                onSim = { pointSim = it },
                onIndex = { i -> trip.getOrNull(i)?.let { pointAt = it.timeMillis } },
                onClose = { pointAt = null },
                locate = if (nodeKey == null) null else LocateState(locating, askedToLocate, located, { askedToLocate = true }) { e ->
                    val start = EditorStart(e.place.lat, e.place.lng, Operators.byPlmn(Plmn.parse(reading.plmn))?.btmapName, notes = estimateNotes(e, pointIdentity))
                    if (account.isSignedIn) EditorHost.open(start) { status -> if (status == "APPROVED") reloadStations() } else askSignIn = start
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { cardHeight = it.height }
                    .padding(start = 12.dp, end = 12.dp, bottom = contentPadding.calculateBottomPadding() + 12.dp),
            )
        }
    }

    LaunchedEffect(selected) { if (selected == null) details = false }
    selected?.takeIf { !colors.nova || details }?.let { st ->
        StationSheet(
            st, state.fix, app.core.api, state.snapshot.sims,
            onEdit = { t -> EditorHost.open(EditorStart(t.lat, t.lng, t.mainOperator?.name, t)) { if (it == "APPROVED") reloadStations() }; selected = null },
        ) { selected = null; mapView.invalidate() }
    }
    askSignIn?.let {
        SignInDialog(tr("Nowe stacje wysyłasz ze swojego konta btmap.pl.", "New stations are sent from your btmap.pl account."), onDismiss = { askSignIn = null }) {
            askSignIn = null
            EditorHost.open(it) { status -> if (status == "APPROVED") reloadStations() }
        }
    }

    if (showTrips) {
        TripsSheet(
            trips = trips,
            selected = trip,
            onPick = { t -> pickTrip(trips.size - 1 - trips.indexOf(t)); showTrips = false },
            onDelete = { t ->
                if (t.first().timeMillis == tripStart) tripStart = null
                scope.launch(Dispatchers.IO) { app.core.track.deleteTrip(t.first().timeMillis, t.last().timeMillis) }
            },
            onDeleteAll = {
                tripStart = null
                scope.launch(Dispatchers.IO) { app.core.track.clear() }
            },
            onDismiss = { showTrips = false },
        )
    }
}

/** The routes menu: every recorded trip, newest first, to show one on the map or delete it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TripsSheet(
    trips: List<List<TrackPoint>>,
    selected: List<TrackPoint>?,
    onPick: (List<TrackPoint>) -> Unit,
    onDelete: (List<TrackPoint>) -> Unit,
    onDeleteAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Btmap.colors
    var confirm by remember { mutableStateOf<List<TrackPoint>?>(null) }
    var confirmAll by remember { mutableStateOf(false) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.card) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Trasy", "Routes") + " (${trips.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (trips.isNotEmpty()) {
                Text(tr("Usuń wszystkie", "Delete all"), Modifier.clip(RoundedCornerShape(8.dp)).clickable { confirmAll = true }.padding(8.dp),
                    color = colors.bad, style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(
            if ((LocalContext.current.applicationContext as pl.btmap.mobile.BtmapApp).settings.settings.collectAsState().value.routeUpload)
                tr("Zapisywane na telefonie i na Twoim koncie btmap.pl. Kropki na trasie to miejsca zmiany komórki.", "Kept on the phone and on your btmap.pl account. Dots on the route mark where the cell changed.")
            else tr("Zapisywane tylko na telefonie. Kropki na trasie to miejsca zmiany komórki.", "Kept on the phone only. Dots on the route mark where the cell changed."),
            Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodySmall, color = colors.muted,
        )
        Spacer(Modifier.size(8.dp))
        if (trips.isEmpty()) {
            Text(tr("Brak zapisanych tras. Trasa zapisuje się sama, gdy jedziesz z włączonym BTMap i GPS.", "No routes yet. A route is recorded by itself while you travel with BTMap and GPS on."),
                Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(trips.asReversed().size) { i ->
                val t = trips.asReversed()[i]
                TripRow(t, t === selected, onClick = { onPick(t) }, onDelete = { confirm = t })
            }
        }
    }
    confirm?.let { t ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(tr("Usunąć trasę?", "Delete this route?")) },
            text = { Text(tripTitle(t) + "\n" + tr("Tego nie da się cofnąć.", "This cannot be undone.")) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDelete(t); confirm = null }) { Text(tr("Usuń", "Delete"), color = colors.bad) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirm = null }) { Text(tr("Anuluj", "Cancel")) } },
        )
    }
    if (confirmAll) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text(tr("Usunąć wszystkie trasy?", "Delete all routes?")) },
            text = { Text(tr("Usunie ${trips.size} tras z telefonu. Tego nie da się cofnąć.", "Removes ${trips.size} routes from the phone. This cannot be undone.", "Буде видалено маршрутів із телефону: ${trips.size}. Це не можна скасувати.")) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDeleteAll(); confirmAll = false }) { Text(tr("Usuń", "Delete"), color = colors.bad) } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmAll = false }) { Text(tr("Anuluj", "Cancel")) } },
        )
    }
}

private fun tripTitle(t: List<TrackPoint>): String {
    val day = java.text.SimpleDateFormat("EEE d.MM", Lang.locale).format(java.util.Date(t.first().timeMillis))
    val hm = java.text.SimpleDateFormat("HH:mm", Lang.locale)
    return "$day · ${hm.format(java.util.Date(t.first().timeMillis))}–${hm.format(java.util.Date(t.last().timeMillis))}"
}

/** One trip in the menu: date and times, length, duration, cell changes, average signal and a signal strip. */
@Composable
private fun TripRow(t: List<TrackPoint>, selected: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val colors = Btmap.colors
    val km = TrackRecorder.lengthMeters(t) / 1000.0
    val minutes = ((t.last().timeMillis - t.first().timeMillis) / 60_000).toInt()
    val changes = TrackRecorder.cellChanges(t)
    val avg = TrackRecorder.averageDbm(t)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (selected) colors.accent.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(tripTitle(t), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                listOfNotNull(
                    "%.1f km".format(Lang.locale, km),
                    if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min",
                    tr("zmian komórki: $changes", "cell changes: $changes", "змін соти: $changes"),
                    avg?.let { tr("śr. $it dBm", "avg $it dBm", "сер. $it dBm") },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium, color = colors.muted,
            )
            Spacer(Modifier.size(6.dp))
            // Signal along the trip, in up to 40 equal slices.
            val slices = 40.coerceAtMost(t.size)
            Row(Modifier.fillMaxWidth().padding(end = 8.dp).height(5.dp).clip(RoundedCornerShape(3.dp))) {
                for (k in 0 until slices) {
                    val p = t[k * t.size / slices]
                    Box(Modifier.weight(1f).fillMaxSize().background(Color(trackColor(p))))
                }
            }
        }
        Text("🗑", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDelete).padding(10.dp), style = MaterialTheme.typography.titleMedium)
    }
}

/** "Route" pill: shows the latest trip, or the one picked with ‹ ›, coloured by signal. */
@Composable
private fun TrackChip(
    shown: Boolean,
    trip: List<TrackPoint>?,
    index: Int,
    count: Int,
    onShow: () -> Unit,
    onHide: () -> Unit,
    onOlder: () -> Unit,
    onNewer: () -> Unit,
    onMenu: () -> Unit,
) {
    val colors = Btmap.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(colors.card)
            .then(if (shown) Modifier else Modifier.clickable(onClick = onShow))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("〰", color = colors.accent, fontWeight = FontWeight.Bold)
        if (!shown) {
            Text(tr("Trasa", "Route"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
            Text("☰", Modifier.clickable(onClick = onMenu).padding(start = 4.dp), color = colors.accent, style = MaterialTheme.typography.titleMedium)
            return@Row
        }
        if (trip == null) {
            Text(tr("Brak zapisanej trasy", "No route recorded yet"), style = MaterialTheme.typography.labelMedium, color = colors.muted)
        } else {
            val km = TrackRecorder.lengthMeters(trip) / 1000.0
            val time = java.text.SimpleDateFormat("d.MM HH:mm", Lang.locale).format(java.util.Date(trip.first().timeMillis))
            Column(Modifier.clickable(onClick = onMenu)) {
                Text(
                    if (index == 0) tr("Ostatnia trasa", "Latest route") else tr("Trasa ${index + 1} wstecz", "Route ${index + 1} back", "Маршрут ${index + 1} назад"),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold,
                )
                Text("%.1f km · $time".format(Lang.locale, km), style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
            Text("‹", Modifier.clickable(enabled = index < count - 1, onClick = onOlder).padding(horizontal = 6.dp),
                color = if (index < count - 1) colors.accent else colors.faint, style = MaterialTheme.typography.titleLarge)
            Text("›", Modifier.clickable(enabled = index > 0, onClick = onNewer).padding(horizontal = 6.dp),
                color = if (index > 0) colors.accent else colors.faint, style = MaterialTheme.typography.titleLarge)
        }
        Text("☰", Modifier.clickable(onClick = onMenu).padding(horizontal = 4.dp), color = colors.accent, style = MaterialTheme.typography.titleMedium)
        Text("✕", Modifier.clickable(onClick = onHide).padding(start = 4.dp), color = colors.muted, style = MaterialTheme.typography.titleMedium)
    }
}

private fun fitTrip(map: MapView, trip: List<TrackPoint>) {
    val box = BoundingBox.fromGeoPointsSafe(trip.map { GeoPoint(it.lat, it.lng) })
    map.post { map.zoomToBoundingBox(box.increaseByScale(1.3f), true) }
}

/** Tells whoever checks the new station that its place and directions are estimates. */
private fun estimateNotes(e: StationLocator.Estimate, id: CellIdentity?): String {
    val node = id?.nodeId?.let { "${if (id.rat == Rat.NR) "gNB" else "eNB"} $it. " }.orEmpty()
    val within = formatDistance(e.place.radiusM)
    val place = tr("Położenie oszacowane z pomiarów na trasie, w promieniu $within.", "Place estimated from measurements along a route, within $within.", "Розташування оцінено за вимірюваннями на маршруті, у радіусі $within.")
    val sectors = if (e.sectors.isEmpty()) "" else " " + tr("Oszacowane kierunki sektorów", "Estimated sector directions") + ": " + e.sectors.joinToString { "${it.azimuth}° (±${it.within}°)" } + "."
    return node + place + sectors
}

/** Moves the map so that the circles are seen between the controls and the card. */
private fun fitCircles(map: MapView, places: List<StationLocator.Place>, topPx: Int, bottomPx: Int) {
    val corners = places.flatMap { p ->
        val dLat = p.radiusM / 111_195.0
        val dLng = dLat / Math.cos(Math.toRadians(p.lat))
        listOf(GeoPoint(p.lat - dLat, p.lng - dLng), GeoPoint(p.lat + dLat, p.lng + dLng))
    }
    val box = BoundingBox.fromGeoPointsSafe(corners)
    // The box is grown towards the covered edges, in proportion to what they hide of the map.
    val seen = (map.height - topPx - bottomPx).coerceAtLeast(map.height / 4).toFloat()
    val high = box.latitudeSpan * 1.12
    val full = BoundingBox(box.latNorth + high * topPx / seen, box.lonEast, box.latSouth - high * bottomPx / seen, box.lonWest)
    map.post { map.zoomToBoundingBox(full.increaseByScale(1.05f), true, 0, 16.0, 400L) }
}

/** Signal colours along a route: green for a strong signal through red, grey without service. */
internal fun trackColor(p: TrackPoint): Int = when (powerQuality(p.dbm, p.rat ?: Rat.LTE)) {
    Quality.EXCELLENT -> 0xFF22C55E.toInt()
    Quality.GOOD -> 0xFF84CC16.toInt()
    Quality.FAIR -> 0xFFEAB308.toInt()
    Quality.POOR -> 0xFFF97316.toInt()
    Quality.BAD -> 0xFFEF4444.toInt()
    null -> 0xFF64748B.toInt()
}

/** Draws a trip as a line whose colour follows the signal, over a dark outline. */
private class TrackOverlay(density: Float, font: android.graphics.Typeface?) : Overlay() {
    var trip: List<TrackPoint> = emptyList()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 5f * density; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val outline = Paint(line).apply { strokeWidth = 8f * density; color = 0x99000000.toInt() }
    private val a = android.graphics.Point()
    private val b = android.graphics.Point()
    var onTap: (TrackPoint) -> Unit = {}
    /** The point whose card is open, and the station it was served by. */
    var selected: TrackPoint? = null
    var station: GeoPoint? = null
    /** Estimated places of a station that is not in the database. */
    var circles: List<StationLocator.Place> = emptyList()
    /** Estimated directions of its sectors; only with a single circle. */
    var sectors: List<StationLocator.Sector> = emptyList()
    private val mast = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 13f * density; textAlign = Paint.Align.CENTER; typeface = font
        strokeWidth = 3f * density; strokeJoin = Paint.Join.ROUND
    }
    /** Estimates are drawn light on the dark map and dark on the light one. */
    var night = true
    private val density = density
    private val reach = 28f * density
    private val link = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * density; color = 0xFFFFFFFF.toInt()
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 5f * density), 0f)
    }

    private fun nearest(e: MotionEvent, mapView: MapView): Pair<TrackPoint, Float>? {
        val at = mapView.projection.fromPixels(e.x.toInt(), e.y.toInt())
        val (i, metres) = TrackRecorder.nearest(trip, at.latitude, at.longitude) ?: return null
        return trip[i] to mapView.projection.metersToPixels(metres.toFloat(), at.latitude, mapView.zoomLevelDouble)
    }

    /** How far from the route the screen was touched. */
    fun distancePx(e: MotionEvent, mapView: MapView): Float = nearest(e, mapView)?.second ?: Float.MAX_VALUE

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val (point, px) = nearest(e, mapView) ?: return false
        if (px > reach) return false
        onTap(point)
        return true
    }

    /** Every line has a wider one below it, so it reads on any background. */
    private fun cased(casing: Int, color: Int, width: Float, draw: (Paint) -> Unit) {
        mast.style = Paint.Style.STROKE
        mast.color = casing and 0xFFFFFF or 0xB3000000.toInt(); mast.strokeWidth = width + 2.1f * density; draw(mast)
        mast.color = color; mast.strokeWidth = width; draw(mast)
    }

    /**
     * An estimated mast as it is from above, the same as on btmap.pl: its antennas, a line the way each
     * points and an arc as wide as the direction is uncertain. Without sectors a dot in its circle.
     */
    private fun drawEstimates(canvas: Canvas, mapView: MapView) {
        val projection = mapView.projection
        val ink = if (night) 0xFFF4F4F5.toInt() else 0xFF15181C.toInt()
        val casing = if (night) 0xFF0B0C0E.toInt() else 0xFFFFFFFF.toInt()
        for (c in circles) {
            projection.toPixels(GeoPoint(c.lat, c.lng), a)
            val x = a.x.toFloat()
            val y = a.y.toFloat()
            val r = projection.metersToPixels(c.radiusM.toFloat(), c.lat, mapView.zoomLevelDouble)
            if (r > (if (sectors.isEmpty()) 8f else 28f) * density) {
                mast.style = Paint.Style.FILL; mast.color = ink and 0xFFFFFF or 0x0F000000
                canvas.drawCircle(x, y, r, mast)
                mast.style = Paint.Style.STROKE; mast.strokeWidth = 1.2f * density; mast.color = ink and 0xFFFFFF or 0x8C000000.toInt()
                canvas.drawCircle(x, y, r, mast)
            }
            // The drawing keeps its size on the screen, but the lines always reach out of the circle.
            val reach = (r + 36f * density).coerceIn(78f * density, 230f * density)
            fun along(azimuth: Int, from: Float, to: Float, paint: Paint) {
                val turn = Math.toRadians(azimuth - 90.0)
                val cx = Math.cos(turn).toFloat()
                val cy = Math.sin(turn).toFloat()
                canvas.drawLine(x + from * cx, y + from * cy, x + to * cx, y + to * cy, paint)
            }
            for (s in sectors) {
                cased(casing, ink and 0xFFFFFF or 0xBF000000.toInt(), 1.3f * density) { along(s.azimuth, 25f * density, reach, it) }
                cased(casing, ink, 1.3f * density) { canvas.drawArc(x - reach, y - reach, x + reach, y + reach, s.azimuth - 90f - s.within, 2f * s.within, false, it) }
            }
            for (s in sectors) cased(casing, ink, 1.3f * density) { along(s.azimuth, 0f, 13f * density, it) }
            for (s in sectors) {
                canvas.save()
                canvas.rotate(s.azimuth.toFloat(), x, y)
                for ((grow, color) in listOf(0.8f * density to casing, 0f to ink)) {
                    mast.style = Paint.Style.FILL; mast.color = color
                    canvas.drawRoundRect(x - 9 * density - grow, y - 18.8f * density - grow, x + 9 * density + grow, y - 13.3f * density + grow, 1.6f * density, 1.6f * density, mast)
                }
                canvas.restore()
            }
            val dot = (if (sectors.isEmpty()) 4.5f else 3.2f) * density
            mast.style = Paint.Style.FILL; mast.color = casing
            canvas.drawCircle(x, y, dot + 0.8f * density, mast)
            mast.color = ink
            canvas.drawCircle(x, y, dot, mast)
            for (s in sectors) {
                val turn = Math.toRadians(s.azimuth - 90.0)
                val far = reach + 17f * density
                val tx = x + (far * Math.cos(turn)).toFloat()
                val ty = y + (far * Math.sin(turn)).toFloat() - (label.ascent() + label.descent()) / 2
                label.style = Paint.Style.STROKE; label.color = casing
                canvas.drawText("${s.azimuth}°", tx, ty, label)
                label.style = Paint.Style.FILL; label.color = ink
                canvas.drawText("${s.azimuth}°", tx, ty, label)
            }
        }
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || trip.size < 2) return
        drawRoute(canvas, mapView)
        drawEstimates(canvas, mapView)
    }

    private fun drawRoute(canvas: Canvas, mapView: MapView) {
        val projection: Projection = mapView.projection
        val path = android.graphics.Path()
        projection.toPixels(GeoPoint(trip[0].lat, trip[0].lng), a)
        path.moveTo(a.x.toFloat(), a.y.toFloat())
        for (i in 1 until trip.size) {
            projection.toPixels(GeoPoint(trip[i].lat, trip[i].lng), b)
            path.lineTo(b.x.toFloat(), b.y.toFloat())
        }
        canvas.drawPath(path, outline)
        for (i in 1 until trip.size) {
            projection.toPixels(GeoPoint(trip[i - 1].lat, trip[i - 1].lng), a)
            projection.toPixels(GeoPoint(trip[i].lat, trip[i].lng), b)
            line.color = trackColor(trip[i])
            canvas.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), line)
        }
        // Where the serving cell changed: a white dot with a dark ring.
        for (i in 1 until trip.size) {
            val prev = trip[i - 1].cell
            val cur = trip[i].cell
            if (prev == null || cur == null || prev == cur) continue
            projection.toPixels(GeoPoint(trip[i].lat, trip[i].lng), b)
            canvas.drawCircle(b.x.toFloat(), b.y.toFloat(), ring.strokeWidth * 1.6f, ring)
            canvas.drawCircle(b.x.toFloat(), b.y.toFloat(), ring.strokeWidth * 1.6f, dot)
        }
        selected?.let { p ->
            projection.toPixels(GeoPoint(p.lat, p.lng), a)
            station?.let {
                projection.toPixels(it, b)
                canvas.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), link)
            }
            val r = ring.strokeWidth * 3.6f
            canvas.drawCircle(a.x.toFloat(), a.y.toFloat(), r + ring.strokeWidth, ring)
            canvas.drawCircle(a.x.toFloat(), a.y.toFloat(), r, dot)
            mark.color = trackColor(p)
            canvas.drawCircle(a.x.toFloat(), a.y.toFloat(), r * 0.68f, mark)
        }
    }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFFFFFF.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density; color = 0xCC000000.toInt() }
}

@Composable
private fun MapHint(text: String) {
    Text(
        text,
        Modifier
            .shadow(6.dp, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .background(Btmap.colors.card)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted,
    )
}

@Composable
private fun ChipButton(text: String, on: Boolean, tint: Color, onClick: () -> Unit) {
    val colors = Btmap.colors
    val interaction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (on) tint.copy(alpha = 0.16f) else Color.Transparent, tween(200), label = "chip")
    Row(
        Modifier
            .pressScale(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, if (on) tint else colors.divider, RoundedCornerShape(10.dp))
            .clickable(interaction, LocalIndication.current, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(if (on) tint else colors.faint))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.onSurface else colors.muted)
    }
}

/** BTMap live, or the downloaded database: a two-way switch above the map. */
@Composable
private fun SourceSwitch(local: Boolean, localLabel: String, loading: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Btmap.colors
    Row(
        Modifier
            .shadow(10.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(colors.card)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false to "BTMap", true to localLabel).forEach { (isLocal, label) ->
            val on = local == isLocal
            val bg by animateColorAsState(if (on) colors.accent.copy(alpha = 0.18f) else Color.Transparent, tween(200), label = "mapSource")
            Row(
                Modifier
                    .clip(RoundedCornerShape(11.dp))
                    .background(bg)
                    .clickable { onChange(isLocal) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!isLocal) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(if (loading && on) colors.poor else colors.good))
                    Spacer(Modifier.width(7.dp))
                }
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) colors.accent else colors.muted)
            }
        }
    }
}

/** btmap.pl stations standing together (UKE lists each operator separately) become one dot. */
private fun groupTowers(towers: List<pl.btmap.core.api.BtmapTower>): List<MapStation> {
    val groups = ArrayList<MutableList<pl.btmap.core.api.BtmapTower>>()
    for (t in towers) {
        if (t.lat.isNaN() || t.lng.isNaN()) continue
        val g = groups.firstOrNull { Geo.distanceMeters(it[0].lat, it[0].lng, t.lat, t.lng) <= SAME_PLACE_M }
        if (g != null) g += t else groups += mutableListOf(t)
    }
    return groups.map { g ->
        // Community stations first: they carry the most detail.
        val sorted = g.sortedWith(compareBy({ !it.isCommunity }, { it.mainOperator?.name }))
        MapStation(
            key = "btmap:" + sorted.joinToString(",") { it.id },
            lat = sorted[0].lat,
            lng = sorted[0].lng,
            colors = sorted.flatMap { it.operators }.map { operatorArgb(it.name, it.color).toInt() }.distinct(),
            towers = sorted,
        )
    }
}

private const val SAME_PLACE_M = 40

private fun StationDb.MapSite.toMapStation() = MapStation(
    key = "db:$id",
    lat = lat,
    lng = lng,
    colors = mncs.sorted().map { (Operators.byPlmn(Plmn("260", "%02d".format(it)))?.color ?: UNKNOWN_OPERATOR_COLOR).toInt() },
    site = this,
)

// ---- osmdroid ------------------------------------------------------------------------------

/** BTMap's own stations are few enough to show zoomed far out (the server sends at most 1000). */
private fun minStationZoom(local: Boolean) = if (local) 11.0 else 6.0

internal fun createMap(context: Context, dark: Boolean, nova: Boolean = false): MapView {
    Configuration.getInstance().apply {
        userAgentValue = context.packageName
        osmdroidBasePath = java.io.File(context.cacheDir, "osmdroid")
        osmdroidTileCache = java.io.File(context.cacheDir, "osmdroid/tiles")
    }
    return MapView(context).apply {
        setTileSource(if (nova) pl.btmap.mobile.ui.nova.NovaTileSource(dark) else TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
        isTilesScaledToDpi = true
        if (nova) tilesScaleFactor = 0.72f
        minZoomLevel = 5.0
        maxZoomLevel = 19.0
        controller.setZoom(13.0)
        controller.setCenter(GeoPoint(52.2297, 21.0122))
        // Dark theme: grey-scale first, then invert. Inverting colours directly turns parks and
        // forests magenta/purple; a neutral dark-grey map lets the operator colours stand out.
        if (dark && !nova) overlayManager.tilesOverlay.setColorFilter(darkMapFilter())
        if (nova) overlayManager.tilesOverlay.apply { loadingBackgroundColor = if (dark) 0xFF111116.toInt() else 0xFFECEAF2.toInt(); loadingLineColor = AColor.TRANSPARENT }
    }
}

private fun darkMapFilter(): android.graphics.ColorMatrixColorFilter {
    val grey = android.graphics.ColorMatrix().apply { setSaturation(0f) }
    val invert = android.graphics.ColorMatrix(
        floatArrayOf(
            -0.78f, 0f, 0f, 0f, 222f,
            0f, -0.78f, 0f, 0f, 224f,
            0f, 0f, -0.78f, 0f, 226f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    invert.preConcat(grey)
    return android.graphics.ColorMatrixColorFilter(invert)
}

/** Coverage PNG tiles from the BTMap server; the cache key includes the filter and data version. */
private class CoverageTileSource(
    private val apiBase: String,
    private val operator: String,
    private val tech: String?,
    private val band: String?,
    private val version: String,
    private val style: CoverageStyle?,
) : OnlineTileSourceBase(
    "btmap-coverage-${style?.id ?: "network"}-$operator-${tech ?: "all"}-${band ?: "all"}-$version", 5, 18, 256, ".png", arrayOf(apiBase.trimEnd('/')),
) {
    override fun getTileURLString(index: Long): String {
        val q = StringBuilder("operator=").append(URLEncoder.encode(operator, "UTF-8"))
        tech?.let { q.append("&tech=").append(URLEncoder.encode(it, "UTF-8")) }
        band?.let { q.append("&band=").append(URLEncoder.encode(it, "UTF-8")) }
        style?.let { q.append("&style=").append(it.id) }
        q.append("&v=").append(version)
        return "${apiBase.trimEnd('/')}/api/coverage/tiles/${MapTileIndex.getZoom(index)}/${MapTileIndex.getX(index)}/${MapTileIndex.getY(index)}.png?$q"
    }
}

private fun fetchMeta(apiBase: String): CoverageMeta {
    val conn = URL(apiBase.trimEnd('/') + "/api/coverage/meta").openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 15_000
    return try {
        val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val list = o.optJSONArray("layers")
        val byOperator = mutableMapOf<String, MutableList<CoverageLayer>>()
        if (list != null) for (i in 0 until list.length()) {
            val l = list.getJSONObject(i)
            byOperator.getOrPut(l.getString("operator")) { mutableListOf() } += CoverageLayer(l.getString("tech"), l.getString("band"), l.optInt("cells"), l.optInt("aggregated"))
        }
        val colours = o.optJSONObject("legend")
        val legend = CoverageStyle.entries.mapNotNull { style ->
            val steps = colours?.optJSONArray(style.id) ?: return@mapNotNull null
            style to (0 until steps.length()).map { i -> steps.getJSONObject(i).let { CoverageStep(it.getString("label"), AColor.parseColor(it.getString("color"))) } }
        }.toMap()
        CoverageMeta(o.optString("version", "0"), byOperator, legend)
    } finally {
        conn.disconnect()
    }
}

/**
 * Draws stations as operator-coloured dots (fast enough for a thousand at once), the phone, and
 * the stations the SIMs are connected to: a ring, a pulse-free halo and a dashed line from the phone.
 */
private class StationsOverlay(private val onTap: (MapStation) -> Unit) : Overlay() {
    @Volatile var sites: List<MapStation> = emptyList()
    @Volatile var me: GeoPoint? = null
    @Volatile var connected: List<Connected> = emptyList()
    @Volatile var showStations = true
    @Volatile var selectedId: String? = null
    /** Distance of a touch from the shown route: whichever is nearer, the route or a station, opens. */
    var routeDistance: (MotionEvent, MapView) -> Float = { _, _ -> Float.MAX_VALUE }

    /** Set in the new look: pins instead of dots. */
    var pins: pl.btmap.mobile.ui.nova.PinPainter? = null
    var outline = 0

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6f; pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
    }
    private val p = Point()
    private val q = Point()

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val proj: Projection = mapView.projection
        val density = mapView.resources.displayMetrics.density
        val r = 5.5f * density

        if (showStations) for (s in sites) {
            proj.toPixels(GeoPoint(s.lat, s.lng), p)
            pins?.let { it.small(canvas, p.x.toFloat(), p.y.toFloat(), s.colors.ifEmpty { listOf(UNKNOWN_OPERATOR_COLOR.toInt()) }, outline, if (s.key == selectedId) 1.9f else 1f) }
            if (pins != null) continue
            val slices = s.colors
            if (slices.size <= 1) {
                fill.color = slices.firstOrNull() ?: UNKNOWN_OPERATOR_COLOR.toInt()
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, fill)
            } else {
                // Shared site: one slice per operator.
                val sweep = 360f / slices.size
                val box = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
                slices.forEachIndexed { i, c -> fill.color = c; canvas.drawArc(box, -90f + i * sweep, sweep, true, fill) }
            }
            stroke.color = AColor.WHITE; stroke.strokeWidth = 1.5f * density
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, stroke)
            if (s.key == selectedId) {
                stroke.color = AColor.WHITE; stroke.strokeWidth = 3f * density
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r + 5 * density, stroke)
            }
        }

        val mine = me
        // The coverage map shows coverage only; stations and links belong to the transmitter map.
        if (showStations) for (c in connected) {
            proj.toPixels(GeoPoint(c.lat, c.lng), p)
            if (mine != null) {
                proj.toPixels(mine, q)
                line.color = c.color
                canvas.drawLine(q.x.toFloat(), q.y.toFloat(), p.x.toFloat(), p.y.toFloat(), line)
            }
            pins?.let { it.pin(canvas, p.x.toFloat(), p.y.toFloat(), c.color, c.on, 0.78f) }
            if (pins != null) continue
            fill.color = (c.color and 0x00FFFFFF) or 0x40000000
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 3.2f, fill)
            stroke.color = c.color; stroke.strokeWidth = 3.5f * density
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 2f, stroke)
            fill.color = c.color
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 1.2f, fill)
        }

        if (mine != null) {
            proj.toPixels(mine, p)
            pins?.let { it.me(canvas, p.x.toFloat(), p.y.toFloat()); return }
            fill.color = 0x332582EB
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 3f, fill)
            fill.color = 0xFF2582EB.toInt()
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 1.4f, fill)
            stroke.color = AColor.WHITE; stroke.strokeWidth = 2.5f * density
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r * 1.4f, stroke)
        }
    }

    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        if (!showStations) return false
        val proj = mapView.projection
        val maxPx = 22f * mapView.resources.displayMetrics.density
        var best: MapStation? = null
        var bestD = Float.MAX_VALUE
        for (s in sites) {
            proj.toPixels(GeoPoint(s.lat, s.lng), p)
            val d = Math.hypot((p.x - e.x).toDouble(), (p.y - e.y).toDouble()).toFloat()
            if (d < bestD) { bestD = d; best = s }
        }
        if (best != null && bestD <= maxPx && bestD <= routeDistance(e, mapView)) { onTap(best); mapView.invalidate(); return true }
        return false
    }
}

/** Said while GPS is jammed; [placed]: the phone still knows its place from the network and Wi-Fi. */
private fun gpsTroubleText(trouble: GpsTrouble, placed: Boolean): String = when (trouble) {
    GpsTrouble.COUNTRY -> if (placed) tr("GPS pokazuje inny kraj niż sieć, pewnie jest zakłócany. Położenie podaje sieć i Wi-Fi.", "GPS shows another country than the network, it is probably jammed. The position comes from the network and Wi-Fi.")
    else tr("GPS pokazuje inny kraj niż sieć, pewnie jest zakłócany. Włącz w telefonie dokładność lokalizacji, wtedy położenie poda sieć i Wi-Fi.", "GPS shows another country than the network, it is probably jammed. Turn on location accuracy in the phone's settings, then the network and Wi-Fi will give the position.")
    GpsTrouble.PLACE -> if (placed) tr("GPS pokazuje inne miejsce niż sieć i Wi-Fi, pewnie jest zakłócany. Położenie podaje sieć i Wi-Fi.", "GPS shows another place than the network and Wi-Fi, it is probably jammed. The position comes from the network and Wi-Fi.")
    else tr("GPS przeskoczył tam, gdzie telefon nie mógł się znaleźć, pewnie jest zakłócany. Włącz w telefonie dokładność lokalizacji, wtedy położenie poda sieć i Wi-Fi.", "GPS jumped to a place the phone could not have reached, it is probably jammed. Turn on location accuracy in the phone's settings, then the network and Wi-Fi will give the position.")
}
