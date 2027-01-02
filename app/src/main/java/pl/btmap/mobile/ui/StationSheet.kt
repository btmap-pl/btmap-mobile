package pl.btmap.mobile.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.btmap.core.api.BtmapApi
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.api.TowerBand
import pl.btmap.core.api.TowerOperator
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.Plmn
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationDb
import pl.btmap.mobile.R
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.i18n.ukPlural
import pl.btmap.mobile.ui.theme.Btmap
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * A place on the map: the btmap.pl stations standing there (UKE lists every operator's site
 * separately, so a shared mast is several stations), or a site of a downloaded database.
 */
data class MapStation(
    val key: String,
    val lat: Double,
    val lng: Double,
    /** One colour per operator, drawn as slices of the dot. */
    val colors: List<Int>,
    val towers: List<BtmapTower> = emptyList(),
    val site: StationDb.MapSite? = null,
) {
    /** How the station is drawn on the map. */
    internal val marker: Marker by lazy { markerOf(this) }
}

internal const val UNKNOWN_OPERATOR_COLOR = 0xFF788992

/** Brand colour of an operator by its btmap.pl name, falling back to the colour the server sent. */
internal fun operatorArgb(name: String?, fallback: Long? = null): Long =
    Operators.byName(name)?.color ?: fallback ?: UNKNOWN_OPERATOR_COLOR

/** The network's logo tile, for the operators that have one in the app. */
@DrawableRes
internal fun logoOf(name: String?): Int? {
    val n = name?.lowercase(Locale.ROOT) ?: return null
    return when {
        n.startsWith("plus") || n.contains("nordisk") -> R.drawable.logo_plus
        n.startsWith("play") -> R.drawable.logo_play
        n.startsWith("orange") -> R.drawable.logo_orange
        n.startsWith("t-mobile") || n.startsWith("telekom") || n.contains("networks") -> R.drawable.logo_tmobile
        n.startsWith("vodafone") || n.startsWith("3mob") -> R.drawable.logo_vodafone
        n.startsWith("digi") -> R.drawable.logo_digi
        n.startsWith("kyivstar") -> R.drawable.logo_kyivstar
        n.startsWith("lifecell") -> R.drawable.logo_lifecell
        else -> null
    }
}

/** The station card: opens half-way over the map, drags up for the bands and cells. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationSheet(station: MapStation, fix: GeoFix?, api: BtmapApi, sims: List<pl.btmap.core.model.SimState>, onEdit: (BtmapTower) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Btmap.colors.card,
        tonalElevation = 0.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            if (station.towers.isNotEmpty()) TowerContent(station, fix, api, sims, onEdit, onDismiss)
            else station.site?.let { SiteContent(it, fix, onDismiss) }
        }
    }
}

// ---- btmap.pl station ------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TowerContent(station: MapStation, fix: GeoFix?, api: BtmapApi, sims: List<pl.btmap.core.model.SimState>, onEdit: (BtmapTower) -> Unit, onDismiss: () -> Unit) {
    val colors = Btmap.colors
    var index by remember(station.key) { mutableIntStateOf(0) }
    val base = station.towers[index.coerceIn(0, station.towers.lastIndex)]
    // The map list has no eNB/gNB links; the station itself is fetched for them.
    var detail by remember(base.id) { mutableStateOf<BtmapTower?>(null) }
    LaunchedEffect(base.id) { detail = runCatching { api.tower(base.id) }.getOrNull() }
    val tower = detail ?: base
    val op = tower.mainOperator
    val brand = colors.brand(Color(operatorArgb(op?.name, op?.color)))
    val url = "${api.baseUrl}/?station=${Uri.encode(tower.id)}"
    val title = tower.stationId ?: op?.stationIds?.firstOrNull() ?: tr("Stacja bez numeru", "Station without an ID")
    val account = rememberAccount()
    // Photos of a BTMap station: the main one across the top, all of them in their own tab.
    var photosVersion by remember(base.id) { mutableIntStateOf(0) }
    var photos by remember(base.id) { mutableStateOf<List<pl.btmap.core.api.TowerPhoto>?>(if (tower.isCommunity) null else emptyList()) }
    LaunchedEffect(base.id, photosVersion) {
        if (tower.isCommunity) photos = runCatching { account.photos(tower.id) }.getOrDefault(photos ?: emptyList())
    }
    var heroViewer by remember(base.id) { mutableStateOf(false) }
    photos?.firstOrNull { !it.isPending }?.let { main ->
        PhotoHero(main, photos!!.count { !it.isPending }) { heroViewer = true }
        Spacer(Modifier.height(16.dp))
    }
    if (heroViewer && !photos.isNullOrEmpty()) PhotoViewer(tower, photos!!, 0, onDismiss = { heroViewer = false }, onChanged = { photosVersion++ })

    Header(
        operator = op?.name ?: tr("Nieznany operator", "Unknown operator"),
        title = title,
        brand = brand,
        verified = tower.isCommunity,
        onClose = onDismiss,
    )
    Spacer(Modifier.height(16.dp))

    // Where: address, region and how far.
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.LocationOn, null, tint = brand, modifier = Modifier.padding(top = 2.dp).size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tower.address.ifBlank { tr("Brak adresu", "No address") }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val where = listOfNotNull(tower.province, fix?.let { distanceText(it, tower.lat, tower.lng) }).joinToString(" · ")
            if (where.isNotEmpty()) Text(where, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
    }
    Spacer(Modifier.height(14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (tower.isCommunity) StatusChip(tr("Baza BTMap", "BTMap database"), colors.accent, Icons.Filled.CheckCircle)
        else StatusChip(tr("Rejestr UKE", "UKE registry"), colors.muted, Icons.Outlined.Info)
        if (tower.isNew || op?.bands?.any { it.isNew } == true) StatusChip(tr("Nowe pasma", "New bands"), colors.good, null)
        techsOf(op).forEach { TechChip(it) }
    }

    if (station.towers.size > 1) {
        Spacer(Modifier.height(20.dp))
        SectionTitle(tr("W tej lokalizacji", "At this location"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            station.towers.forEachIndexed { i, t -> NeighbourChip(t, selected = i == index) { index = i } }
        }
    }

    Spacer(Modifier.height(20.dp))
    Actions(tower.lat, tower.lng, title, url)
    Spacer(Modifier.height(12.dp))
    CommunityActions(tower, op, sims, onEdit)

    Spacer(Modifier.height(20.dp))
    val cells = cellGroups(tower, op)
    val cellCount = cells.sumOf { it.cells.size } + cells.sumOf { it.nodes.size }
    // Tabs by key, so the comments tab keeps its place whether or not cells are known.
    val tabKeys = listOfNotNull(
        "details", "bands", if (cellCount > 0) "cells" else null,
        if (tower.isCommunity) "photos" else null, if (tower.isCommunity) "comments" else null,
    )
    val tabs = tabKeys.map {
        when (it) {
            "details" -> tr("Szczegóły", "Details"); "bands" -> tr("Pasma", "Bands"); "cells" -> tr("Komórki", "Cells")
            "photos" -> tr("Zdjęcia", "Photos") + (photos?.size?.takeIf { n -> n > 0 }?.let { n -> " $n" } ?: "")
            else -> tr("Komentarze", "Comments")
        }
    }
    var tab by remember(base.id) { mutableIntStateOf(0) }
    if (tab > tabs.lastIndex) tab = 0
    // Pills that scroll sideways: five tabs do not fit a phone's width side by side.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tabs.forEachIndexed { i, label ->
            val on = tab == i
            Surface(
                onClick = { tab = i },
                shape = RoundedCornerShape(50),
                color = if (on) colors.accent.copy(alpha = 0.18f) else Color.Transparent,
                border = androidx.compose.foundation.BorderStroke(1.dp, if (on) colors.accent else colors.divider),
            ) {
                Text(
                    label, Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                    style = MaterialTheme.typography.labelLarge, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) colors.accent else MaterialTheme.colorScheme.onSurface, maxLines = 1,
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "stationTab") { t ->
        when (tabKeys.getOrNull(t)) {
            "bands" -> BandsTab(op)
            "cells" -> CellsTab(cells, brand)
            "photos" -> PhotosTab(tower, photos) { photosVersion++ }
            "comments" -> CommentsTab(tower)
            else -> DetailsTab(tower, op, brand)
        }
    }
}

@Composable
private fun DetailsTab(tower: BtmapTower, op: TowerOperator?, brand: Color) {
    val created = tower.createdAt?.take(10)?.split('-')?.takeIf { it.size == 3 }?.let { (y, m, d) -> "$d.$m.$y" }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (tower.azimuths.isNotEmpty()) SectorsCard(tower.azimuths, brand)
        InfoGroup(
            listOfNotNull(
                InfoItem(Icons.Outlined.Place, tr("Współrzędne", "Coordinates"), coords(tower.lat, tower.lng), copy = true, mono = true),
                tower.province?.let { InfoItem(MapIcon, tr("Województwo", "Region"), it) },
                (op?.stationIds?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: tower.stationId)?.let { InfoItem(TagIcon, tr("Numer stacji", "Station ID"), it, copy = true) },
                tower.heightM?.let { InfoItem(HeightIcon, tr("Wysokość anten", "Antenna height"), "%.0f m".format(Locale.ROOT, it)) },
                tower.mastType?.let { InfoItem(TowerIcon, tr("Konstrukcja", "Structure"), it) },
                tower.owner?.let { InfoItem(Icons.Outlined.Person, tr("Właściciel", "Owner"), it) },
                InfoItem(Icons.Outlined.Info, tr("Źródło", "Source"), if (tower.isCommunity) tr("Zgłoszenie społeczności", "Community submission") else tr("Wykaz UKE", "UKE registry")),
                created?.let { InfoItem(Icons.Outlined.DateRange, tr("Dodano", "Added"), it) },
                tower.notes?.let { InfoItem(Icons.Outlined.Create, tr("Uwagi", "Notes"), it) },
            ),
        )
    }
}

/** A compass with one wedge per sector, the way the antennas point. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectorsCard(azimuths: List<Int>, brand: Color) {
    val colors = Btmap.colors
    Surface(shape = RoundedCornerShape(24.dp), color = colors.cardRaised) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val ring = colors.divider
            val label = colors.muted
            Canvas(Modifier.size(96.dp)) {
                val r = size.minDimension / 2
                val c = Offset(size.width / 2, size.height / 2)
                drawCircle(ring, r - 1.dp.toPx(), c, style = Stroke(1.5.dp.toPx()))
                drawCircle(ring.copy(alpha = 0.5f), r * 0.55f, c, style = Stroke(1.dp.toPx()))
                // North tick.
                drawLine(label, Offset(c.x, c.y - r), Offset(c.x, c.y - r + 8.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                azimuths.forEach { az ->
                    val start = az - 90f - 30f
                    drawArc(brand.copy(alpha = 0.28f), start, 60f, true, Offset(c.x - r * 0.92f, c.y - r * 0.92f), Size(r * 1.84f, r * 1.84f))
                    val rad = Math.toRadians(az - 90.0)
                    drawLine(brand, c, Offset(c.x + (r * 0.92f * cos(rad)).toFloat(), c.y + (r * 0.92f * sin(rad)).toFloat()), 3.dp.toPx(), StrokeCap.Round)
                }
                drawCircle(brand, 4.dp.toPx(), c)
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Sektory", "Sectors"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    tr("${azimuths.size} ${plural(azimuths.size, "kierunek", "kierunki", "kierunków")} anten", "${azimuths.size} antenna direction${if (azimuths.size == 1) "" else "s"}", "${azimuths.size} ${ukPlural(azimuths.size, "напрямок", "напрямки", "напрямків")} антен"),
                    style = MaterialTheme.typography.bodySmall, color = colors.muted,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    azimuths.forEachIndexed { i, az ->
                        Text(
                            "S${i + 1}  $az°",
                            Modifier.clip(RoundedCornerShape(8.dp)).background(brand.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandsTab(op: TowerOperator?) {
    val colors = Btmap.colors
    val bands = op?.bands.orEmpty()
    if (bands.isEmpty()) {
        EmptyNote(tr("Brak pasm w wykazie dla tego operatora.", "No bands listed for this operator."))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TECH_ORDER.forEach { tech ->
            val list = bands.filter { it.tech.uppercase() == tech }.distinctBy { it.band }.sortedBy { it.mhz.toIntOrNull() ?: Int.MAX_VALUE }
            if (list.isEmpty()) return@forEach
            val tint = techColor(tech)
            Surface(shape = RoundedCornerShape(24.dp), color = colors.cardRaised) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TechBadge(tech, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(techLabel(tech), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                tr("${list.size} ${plural(list.size, "pasmo", "pasma", "pasm")}", "${list.size} band${if (list.size == 1) "" else "s"}", "${list.size} ${ukPlural(list.size, "діапазон", "діапазони", "діапазонів")}") +
                                    (list.mapNotNull { it.entryDate }.maxOrNull()?.let { tr(" · wpis UKE ${dmy(it)}", " · UKE entry ${dmy(it)}", " · запис UKE ${dmy(it)}") } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = colors.muted,
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.forEach { BandTile(it, tint) }
                    }
                }
            }
        }
    }
}

/** One band: its frequency large, the 3GPP band under it, a dot when the UKE entry is new. */
@Composable
private fun BandTile(band: TowerBand, tint: Color) {
    val colors = Btmap.colors
    Box {
        Column(
            Modifier
                .width(78.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(tint.copy(alpha = if (colors.isDark) 0.14f else 0.10f))
                .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(band.mhz, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(bandName(band), band.mode).joinToString(" · ").ifEmpty { "MHz" },
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = tint,
            )
        }
        if (band.isNew) Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(8.dp).clip(CircleShape).background(colors.good))
    }
}

private data class CellItem(val band: String, val node: String?, val values: List<Pair<String, String>>, val azimuth: Int?)
private data class CellGroup(val tech: String, val nodes: List<String>, val cells: List<CellItem>)

/** eNB/gNB links and the cells the community added, for the operator shown, per technology. */
private fun cellGroups(tower: BtmapTower, op: TowerOperator?): List<CellGroup> {
    val links = tower.nodeLinks.filter { op == null || it.operator.equals(op.name, ignoreCase = true) }
    val cells = op?.bands.orEmpty().filter { it.nodeId != null || it.cellId != null || it.pci != null }
    return TECH_ORDER.mapNotNull { tech ->
        val nodes = links.filter { it.tech.uppercase() == tech }.map { "${if (tech == "5G") "gNB" else "eNB"} ${it.nodeId}" }
        val items = cells.filter { it.tech.uppercase() == tech }.sortedBy { it.mhz.toIntOrNull() ?: Int.MAX_VALUE }.map { b ->
            val nodeLabel = when (tech) { "5G" -> "gNB"; "LTE" -> "eNB"; "UMTS" -> "RNC"; else -> null }
            CellItem(
                band = listOfNotNull("${b.mhz} MHz", bandName(b), b.mode).joinToString(" · "),
                node = nodeLabel?.let { n -> b.nodeId?.let { "$n $it" } },
                values = listOfNotNull(
                    b.cellId?.let { (if (tech == "LTE" || tech == "5G") "CID" else "CI") to it.toString() },
                    b.pci?.let { (if (tech == "UMTS") "PSC" else if (tech == "GSM") "BSIC" else "PCI") to it.toString() },
                    b.earfcn?.let { (when (tech) { "LTE" -> "EARFCN"; "5G" -> "NR-ARFCN"; "UMTS" -> "UARFCN"; else -> "ARFCN" }) to it.toString() },
                ),
                azimuth = b.azimuth,
            )
        }
        if (nodes.isEmpty() && items.isEmpty()) null else CellGroup(tech, nodes.distinct(), items)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CellsTab(groups: List<CellGroup>, brand: Color) {
    val colors = Btmap.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        groups.forEach { g ->
            Surface(shape = RoundedCornerShape(24.dp), color = colors.cardRaised) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TechBadge(g.tech, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(techLabel(g.tech), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                tr("${g.cells.size} ${plural(g.cells.size, "komórka", "komórki", "komórek")}", "${g.cells.size} cell${if (g.cells.size == 1) "" else "s"}", "${g.cells.size} ${ukPlural(g.cells.size, "сота", "соти", "сот")}"),
                                style = MaterialTheme.typography.bodySmall, color = colors.muted,
                            )
                        }
                    }
                    if (g.nodes.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            g.nodes.forEach { n ->
                                Row(
                                    Modifier.clip(RoundedCornerShape(10.dp)).background(brand.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(TowerIcon, null, tint = brand, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(n, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                    g.cells.forEach { cell ->
                        Spacer(Modifier.height(10.dp))
                        CellCard(cell, techColor(g.tech))
                    }
                }
            }
        }
    }
}

/** One cell: band and node on top, then its identifiers as labelled values. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CellCard(cell: CellItem, tint: Color) {
    val colors = Btmap.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
            Spacer(Modifier.width(8.dp))
            Text(cell.band, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            cell.azimuth?.let { az ->
                Icon(CompassIcon, null, tint = colors.muted, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("$az°", style = MaterialTheme.typography.labelLarge, color = colors.muted)
            }
        }
        val values = listOfNotNull(cell.node?.let { it.substringBefore(' ') to it.substringAfter(' ') }) + cell.values
        if (values.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEach { (label, value) ->
                    Column(Modifier.clip(RoundedCornerShape(10.dp)).background(colors.cardRaised).padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}

// ---- Downloaded database site ------------------------------------------------------------------

@Composable
private fun SiteContent(site: StationDb.MapSite, fix: GeoFix?, onDismiss: () -> Unit) {
    val colors = Btmap.colors
    val ops = site.mncs.sorted().mapNotNull { Operators.byPlmn(Plmn("260", "%02d".format(it))) }
    val op = ops.firstOrNull()
    val brand = colors.brand(Color(op?.color ?: UNKNOWN_OPERATOR_COLOR))
    val btsearchId = site.ext?.removePrefix("btsearch:")?.toLongOrNull()
    val url = btsearchId?.let { "https://btsearch.pl/stations/$it" }
    val title = site.stationId ?: site.name
    Header(
        operator = ops.joinToString(" · ") { it.displayName }.ifEmpty { tr("Nieznany operator", "Unknown operator") },
        title = title,
        brand = brand,
        verified = false,
        onClose = onDismiss,
    )
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.LocationOn, null, tint = brand, modifier = Modifier.padding(top = 2.dp).size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(site.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            fix?.let { Text(distanceText(it, site.lat, site.lng), style = MaterialTheme.typography.bodyMedium, color = colors.muted) }
        }
    }
    Spacer(Modifier.height(14.dp))
    StatusChip(if (btsearchId != null) "BTSearch" else tr("Własna baza (NTM)", "Own database (NTM)"), colors.muted, Icons.Outlined.Info)
    Spacer(Modifier.height(20.dp))
    Actions(site.lat, site.lng, title, url ?: geoUri(site.lat, site.lng), openLabel = if (url != null) "BTSearch" else null)
    Spacer(Modifier.height(20.dp))
    InfoGroup(
        listOfNotNull(
            InfoItem(Icons.Outlined.Place, tr("Współrzędne", "Coordinates"), coords(site.lat, site.lng), copy = true, mono = true),
            site.stationId?.let { InfoItem(TagIcon, tr("Numer stacji", "Station ID"), it, copy = true) },
            InfoItem(Icons.Outlined.Info, tr("Źródło", "Source"), if (btsearchId != null) tr("Baza BTSearch na telefonie", "BTSearch database on the phone") else tr("Plik NetMonster", "NetMonster file")),
        ),
    )
}

// ---- Building blocks -------------------------------------------------------------------------

@Composable
private fun Header(operator: String, title: String, brand: Color, verified: Boolean, onClose: () -> Unit) {
    val colors = Btmap.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        OperatorLogo(operator, brand, 64.dp)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(operator, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = brand, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (verified) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.CheckCircle, tr("Stacja z bazy BTMap", "Station from the BTMap database"), tint = colors.accent, modifier = Modifier.size(22.dp))
                }
            }
        }
        FilledTonalIconButton(
            onClick = onClose,
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.cardRaised),
        ) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close")) }
    }
}

/** The network's logo on a rounded tile; networks without one get their initial on the brand colour. */
@Composable
internal fun OperatorLogo(name: String, brand: Color, size: Dp) {
    val logo = logoOf(name)
    val shape = RoundedCornerShape(size * 0.28f)
    if (logo != null) {
        Image(
            painterResource(logo), name,
            Modifier.size(size).clip(shape).border(1.dp, Btmap.colors.divider.copy(alpha = 0.6f), shape),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(Modifier.size(size).clip(shape).background(brand), contentAlignment = Alignment.Center) {
            // A name of two letters (WE) is its own sign.
            val sign = name.takeIf { it.length == 2 } ?: name.firstOrNull { it.isLetter() }?.uppercase() ?: "?"
            Text(
                sign,
                style = MaterialTheme.typography.headlineSmall.let { if (sign.length == 2) it.copy(fontSize = (size.value * 0.38f).sp) else it }, fontWeight = FontWeight.Black,
                color = if (brand.luminance() > 0.55f) Color.Black else Color.White,
            )
        }
    }
}

/** A co-located station (another operator on the same mast) to switch to. */
@Composable
private fun NeighbourChip(t: BtmapTower, selected: Boolean, onClick: () -> Unit) {
    val colors = Btmap.colors
    val o = t.mainOperator
    val c = colors.brand(Color(operatorArgb(o?.name, o?.color)))
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .clip(shape)
            .background(if (selected) c.copy(alpha = 0.18f) else colors.cardRaised)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c else colors.divider, shape)
            .clickable(onClick = onClick)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OperatorLogo(o?.name ?: "?", c, 32.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(t.stationId ?: "—", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(o?.name ?: "?", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun StatusChip(text: String, tint: Color, icon: ImageVector?) {
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.14f)).padding(start = if (icon != null) 8.dp else 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

@Composable
private fun TechChip(tech: String) {
    val tint = techColor(tech)
    Text(
        techShort(tech),
        Modifier.clip(RoundedCornerShape(10.dp)).border(1.dp, tint.copy(alpha = 0.5f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tint,
    )
}

/** "5G" / "4G" / "3G" / "2G" on the technology's colour. */
@Composable
private fun TechBadge(tech: String, size: Dp) {
    val tint = techColor(tech)
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Text(techShort(tech), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black, color = tint)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Btmap.colors.muted)
    Spacer(Modifier.height(10.dp))
}

/** Navigate, share, open on the web and copy the position: tonal tiles with round icon wells. */
@Composable
private fun Actions(lat: Double, lng: Double, title: String, url: String?, openLabel: String? = "btmap.pl") {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(NavigateIcon, tr("Nawiguj", "Navigate"), Modifier.weight(1f), primary = true) {
            navigateTo(context, lat, lng)
        }
        ActionTile(Icons.Outlined.Share, tr("Udostępnij", "Share"), Modifier.weight(1f)) {
            val text = listOfNotNull(title, url ?: geoUri(lat, lng)).joinToString("\n")
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
        }
        if (url != null && openLabel != null) {
            ActionTile(OpenIcon, openLabel, Modifier.weight(1f)) {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            }
        }
        ActionTile(CopyIcon, tr("Kopiuj GPS", "Copy GPS"), Modifier.weight(1f)) {
            clipboard.setText(AnnotatedString(coords(lat, lng)))
            Toast.makeText(context, tr("Skopiowano współrzędne", "Coordinates copied"), Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val colors = Btmap.colors
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(22.dp), color = if (primary) colors.accent.copy(alpha = 0.16f) else colors.cardRaised) {
        Column(Modifier.padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(if (primary) colors.accent else colors.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = if (primary) MaterialTheme.colorScheme.onPrimary else colors.accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class InfoItem(val icon: ImageVector, val label: String, val value: String, val copy: Boolean = false, val mono: Boolean = false)

/** List rows in one rounded group: an icon well, the label above the value, copy where it helps. */
@Composable
private fun InfoGroup(rows: List<InfoItem>) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Surface(shape = RoundedCornerShape(24.dp), color = colors.cardRaised) {
        Column(Modifier.padding(vertical = 4.dp)) {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp), color = colors.divider.copy(alpha = 0.5f))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = row.copy) {
                            clipboard.setText(AnnotatedString(row.value))
                            Toast.makeText(context, tr("Skopiowano", "Copied"), Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                        Icon(row.icon, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.label, style = MaterialTheme.typography.labelMedium, color = colors.muted)
                        Text(
                            row.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                            fontFamily = if (row.mono) FontFamily.Monospace else null,
                        )
                    }
                    if (row.copy) Icon(CopyIcon, tr("Kopiuj", "Copy"), tint = colors.faint, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 24.dp), style = MaterialTheme.typography.bodyMedium, color = Btmap.colors.muted, textAlign = TextAlign.Center)
}

// ---- Radio helpers ---------------------------------------------------------------------------

private val TECH_ORDER = listOf("5G", "LTE", "UMTS", "GSM", "IOT", "CDMA")

private fun techLabel(tech: String): String = when (tech.uppercase()) {
    "5G" -> "5G NR"
    "LTE" -> "4G LTE"
    "UMTS" -> "3G UMTS"
    "GSM" -> "2G GSM"
    "IOT" -> "IoT (NB-IoT / LTE-M)"
    else -> tech
}

private fun techShort(tech: String): String = when (tech.uppercase()) {
    "5G" -> "5G"; "LTE" -> "4G"; "UMTS" -> "3G"; "GSM" -> "2G"; "IOT" -> "IoT"; else -> tech
}

@Composable
private fun techColor(tech: String): Color {
    val dark = Btmap.colors.isDark
    val c = when (tech.uppercase()) {
        "5G" -> Color(0xFF8B5CF6)
        "LTE" -> Color(0xFF3B82F6)
        "UMTS" -> Color(0xFF14B8A6)
        "GSM" -> Color(0xFFF59E0B)
        "IOT" -> Color(0xFFEC4899)
        else -> Color(0xFF94A3B8)
    }
    return if (dark) c else androidx.compose.ui.graphics.lerp(c, Color.Black, 0.18f)
}

/** 3GPP name of a station's band: as written in it, else by the Polish band plan (1800 MHz LTE is B3, 3600 MHz NR is n78). */
private fun bandName(band: TowerBand): String? =
    band.code?.let { if (it.startsWith("b")) it.uppercase() else it } ?: bandNameOfMhz(band.tech, band.mhz)

private fun bandNameOfMhz(tech: String, mhz: String): String? = when (tech.uppercase()) {
    "LTE", "IOT" -> mapOf("420" to "B87", "450" to "B31", "700" to "B28", "800" to "B20", "900" to "B8", "1800" to "B3", "2100" to "B1", "2600" to "B7")[mhz]
    "5G" -> mapOf("700" to "n28", "800" to "n20", "900" to "n8", "1800" to "n3", "2100" to "n1", "2600" to "n7", "3500" to "n78", "3600" to "n78")[mhz]
    "UMTS" -> mapOf("900" to "B8", "2100" to "B1")[mhz]
    "GSM" -> mapOf("900" to "E-GSM", "1800" to "DCS")[mhz]
    else -> null
}

private fun techsOf(op: TowerOperator?): List<String> =
    op?.bands.orEmpty().map { it.tech.uppercase() }.distinct().sortedBy { TECH_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }

private fun plural(n: Int, one: String, few: String, many: String): String =
    if (n == 1) one else if (n % 10 in 2..4 && n % 100 !in 12..14) few else many

private fun dmy(date: String) = date.take(10).split('-').reversed().joinToString(".")

private fun coords(lat: Double, lng: Double) = "%.5f, %.5f".format(Locale.ROOT, lat, lng)

internal fun navigateTo(context: android.content.Context, lat: Double, lng: Double) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=%.6f,%.6f".format(Locale.ROOT, lat, lng)))
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geoUri(lat, lng)))) }
    }
}

private fun geoUri(lat: Double, lng: Double) = "geo:%.6f,%.6f?q=%.6f,%.6f".format(Locale.ROOT, lat, lng, lat, lng)

private fun distanceText(fix: GeoFix, lat: Double, lng: Double): String {
    val d = Geo.distanceMeters(fix.lat, fix.lng, lat, lng)
    val dir = compass(Geo.bearing(fix.lat, fix.lng, lat, lng))
    return tr("${formatDistance(d)} od Ciebie, na $dir", "${formatDistance(d)} from you, to the $dir", "${formatDistance(d)} від вас, напрямок $dir")
}

private fun compass(bearing: Double): String {
    val pl = listOf("północ", "północny wschód", "wschód", "południowy wschód", "południe", "południowy zachód", "zachód", "północny zachód")
    val en = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")
    val i = (((bearing % 360 + 360) % 360 + 22.5) / 45).toInt() % 8
    return tr(pl[i], en[i])
}

// Material Symbols paths for the icons the core icon set lacks.
private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
    .build()

private val NavigateIcon = icon("Navigate", "M12,2L4.5,20.29l0.71,0.71L12,18l6.79,3 0.71,-0.71z")
private val OpenIcon = icon("OpenInNew", "M19,19H5V5h7V3H5c-1.11,0 -2,0.9 -2,2v14c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2v-7h-2v7zM14,3v2h3.59l-9.83,9.83 1.41,1.41L19,6.41V10h2V3h-7z")
private val CopyIcon = icon("ContentCopy", "M16,1H4C2.9,1 2,1.9 2,3v14h2V3h12V1zM19,5H8C6.9,5 6,5.9 6,7v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2V7C21,5.9 20.1,5 19,5zM19,21H8V7h11V21z")
private val HeightIcon = icon("Height", "M13,6.99h3L12,3L8,6.99h3v10.02H8L12,21l4,-3.99h-3V6.99z")
private val CompassIcon = icon("Explore", "M12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1c0.61,0 1.1,-0.49 1.1,-1.1s-0.49,-1.1 -1.1,-1.1zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19z")
private val TagIcon = icon("Label", "M21.41,11.58l-9,-9C12.05,2.22 11.55,2 11,2H4c-1.1,0 -2,0.9 -2,2v7c0,0.55 0.22,1.05 0.59,1.42l9,9c0.36,0.36 0.86,0.58 1.41,0.58 0.55,0 1.05,-0.22 1.41,-0.59l7,-7c0.37,-0.36 0.59,-0.86 0.59,-1.41 0,-0.55 -0.23,-1.06 -0.59,-1.42zM5.5,7C4.67,7 4,6.33 4,5.5S4.67,4 5.5,4 7,4.67 7,5.5 6.33,7 5.5,7z")
private val MapIcon = icon("Map", "M20.5,3l-0.16,0.03L15,5.1 9,3 3.36,4.9c-0.21,0.07 -0.36,0.25 -0.36,0.48V20.5c0,0.28 0.22,0.5 0.5,0.5l0.16,-0.03L9,18.9l6,2.1 5.64,-1.9c0.21,-0.07 0.36,-0.25 0.36,-0.48V3.5c0,-0.28 -0.22,-0.5 -0.5,-0.5zM15,19l-6,-2.11V5l6,2.11V19z")
private val TowerIcon = icon("CellTower", "M7.3,14.7l1.2,-1.2c-1,-1 -1.5,-2.3 -1.5,-3.5c0,-1.3 0.5,-2.6 1.5,-3.5L7.3,5.3c-1.3,1.3 -2,3 -2,4.7S6,13.4 7.3,14.7zM19.1,2.9l-1.2,1.2c1.6,1.6 2.4,3.8 2.4,5.9c0,2.1 -0.8,4.3 -2.4,5.9l1.2,1.2c2,-2 2.9,-4.5 2.9,-7.1C22,7.4 21,4.9 19.1,2.9zM6.1,4.1L4.9,2.9C3,4.9 2,7.4 2,10c0,2.6 1,5.1 2.9,7.1l1.2,-1.2c-1.6,-1.6 -2.4,-3.8 -2.4,-5.9C3.7,7.9 4.5,5.7 6.1,4.1zM16.7,14.7c1.3,-1.3 2,-3 2,-4.7c-0.1,-1.7 -0.7,-3.4 -2,-4.7l-1.2,1.2c1,1 1.5,2.3 1.5,3.5c0,1.3 -0.5,2.6 -1.5,3.5L16.7,14.7zM14.5,10c0,-1.38 -1.12,-2.5 -2.5,-2.5S9.5,8.62 9.5,10c0,0.76 0.34,1.42 0.87,1.88L7,22h2l0.67,-2h4.67L15,22h2l-3.37,-10.12C14.16,11.42 14.5,10.76 14.5,10zM10.33,18L12,13l1.67,5H10.33z")
