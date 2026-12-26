package pl.btmap.mobile.ui.nova

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import pl.btmap.core.location.GeoFix
import pl.btmap.mobile.ui.createMap
import pl.btmap.mobile.ui.theme.Btmap

/**
 * The map behind the top of the Live screen: the phone and the stations serving it, always framed in the
 * strip between [top] and [bottom] that nothing covers. It is a picture, not a control.
 */
@Composable
internal fun LiveMap(fix: GeoFix?, served: List<Served>, heard: List<HeardAt>, top: Dp, bottom: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dark = Btmap.colors.isDark
    val shade = nova.background
    val map = remember(dark) {
        createMap(context, dark, nova = true).apply {
            setMultiTouchControls(false)
            setOnTouchListener { _, _ -> true }
            isVerticalMapRepetitionEnabled = false
        }
    }
    val overlay = remember(map) { LiveOverlay(density.density).also { map.overlays.add(it) } }
    DisposableEffect(map) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }
    overlay.me = fix?.let { GeoPoint(it.lat, it.lng) }
    overlay.served = served
    overlay.heard = heard
    overlay.outline = shade.toArgb()
    LaunchedEffect(map, fix, served, heard) { map.invalidate() }

    var size by remember { mutableStateOf(IntSize.Zero) }
    // Moved when it matters: a few metres of GPS noise do not make the map crawl.
    val anchor = remember(map) { Anchor() }
    LaunchedEffect(map, size, fix, served.map { it.lat to it.lng }) {
        if (size.width == 0) return@LaunchedEffect
        val places = listOfNotNull(fix?.let { GeoPoint(it.lat, it.lng) }) + served.map { GeoPoint(it.lat, it.lng) }
        if (places.isEmpty()) return@LaunchedEffect
        with(density) {
            // Pins stand above their point, so the frame starts lower than the free strip.
            val from = (top + 58.dp).toPx()
            val to = (bottom - 26.dp).toPx()
            map.setMapCenterOffset(0, ((from + to) / 2 - size.height / 2).toInt())
            val box = BoundingBox.fromGeoPointsSafe(places)
            val zoom = if (places.size == 1) 15.0
            else MapView.getTileSystem().getBoundingBoxZoom(box, (size.width - 120.dp.toPx()).toInt(), (to - from).toInt().coerceAtLeast(1)).coerceIn(9.0, 16.5)
            val centre = GeoPoint(box.centerLatitude, box.centerLongitude)
            if (!anchor.isNear(map, centre, zoom, 14.dp.toPx())) {
                if (anchor.centre == null) { map.controller.setZoom(zoom); map.controller.setCenter(centre) }
                else map.controller.animateTo(centre, zoom, 800L)
                anchor.centre = centre
                anchor.zoom = zoom
            }
        }
    }
    Box(
        modifier.clipToBounds().onSizeChanged { size = it }.drawWithContent {
            drawContent()
            drawRect(Brush.verticalGradient(listOf(shade.copy(alpha = 0.88f), Color.Transparent), endY = (top + 40.dp).toPx()))
        },
    ) {
        androidx.compose.runtime.key(map) { AndroidView(factory = { map }, modifier = Modifier.fillMaxSize()) }
    }
}

private class Anchor {
    var centre: GeoPoint? = null
    var zoom = 0.0

    fun isNear(map: MapView, to: GeoPoint, newZoom: Double, px: Float): Boolean {
        val from = centre ?: return false
        if (Math.abs(newZoom - zoom) > 0.35) return false
        return map.projection.metersToPixels(from.distanceToAsDouble(to).toFloat(), to.latitude, zoom) < px
    }
}
