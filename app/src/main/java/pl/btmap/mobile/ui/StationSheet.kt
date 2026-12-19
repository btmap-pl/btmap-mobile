package pl.btmap.mobile.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.btmap.core.api.BtmapApi
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.api.TowerBand
import pl.btmap.core.api.TowerOperator
import pl.btmap.core.location.Geo
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.Plmn
import pl.btmap.core.radio.Operators
import pl.btmap.core.stations.StationDb
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap
import java.util.Locale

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
)

internal const val UNKNOWN_OPERATOR_COLOR = 0xFF788992

/** Brand colour of an operator by its btmap.pl name, falling back to the colour the server sent. */
internal fun operatorArgb(name: String?, fallback: Long? = null): Long =
    Operators.byName(name)?.color ?: fallback ?: UNKNOWN_OPERATOR_COLOR

/** The station card: opens half-way over the map, drags up for the bands and cells. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationSheet(station: MapStation, fix: GeoFix?, api: BtmapApi, onDismiss: () -> Unit) {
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
                .padding(bottom = 20.dp),
        ) {
            if (station.towers.isNotEmpty()) TowerContent(station, fix, api, onDismiss)
            else station.site?.let { SiteContent(it, fix, onDismiss) }
        }
    }
}

// ---- btmap.pl station ------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TowerContent(station: MapStation, fix: GeoFix?, api: BtmapApi, onDismiss: () -> Unit) {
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

    Header(
        operator = op?.name ?: tr("Nieznany operator", "Unknown operator"),
        title = title,
        brand = brand,
        verified = tower.isCommunity,
        onClose = onDismiss,
    )
    Spacer(Modifier.height(14.dp))
    Text(tower.address.ifBlank { tr("Brak adresu", "No address") }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    Text(
        listOfNotNull(tower.province, fix?.let { distanceText(it, tower.lat, tower.lng) }).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium, color = colors.muted,
    )
    Spacer(Modifier.height(12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (tower.isCommunity) Pill(tr("Społeczność BTMap", "BTMap community"), colors.accent)
        else Pill(tr("Rejestr UKE", "UKE registry"), colors.muted)
        if (tower.isNew || op?.bands?.any { it.isNew } == true) Pill(tr("Nowe pasma", "New bands"), colors.good)
        techsOf(op).forEach { Pill(techLabel(it), brand, filled = false) }
    }

    if (station.towers.size > 1) {
        Spacer(Modifier.height(18.dp))
        SectionTitle(tr("W tej lokalizacji", "At this location"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            station.towers.forEachIndexed { i, t ->
                val o = t.mainOperator
                val c = colors.brand(Color(operatorArgb(o?.name, o?.color)))
                FilterChip(
                    selected = i == index,
                    onClick = { index = i },
                    label = { Text(t.stationId ?: o?.name ?: "?", fontWeight = FontWeight.SemiBold) },
                    leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(c)) },
                    shape = RoundedCornerShape(12.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.copy(alpha = 0.18f)),
                )
            }
        }
    }

    Spacer(Modifier.height(18.dp))
    Actions(tower.lat, tower.lng, title, url)

    Spacer(Modifier.height(10.dp))
    val cells = cellRows(tower, op)
    val tabs = listOfNotNull(
        tr("Szczegóły", "Details"),
        tr("Pasma", "Bands") + (op?.bands?.size?.takeIf { it > 0 }?.let { " $it" } ?: ""),
        if (cells.isNotEmpty()) tr("Komórki", "Cells") + " ${cells.size}" else null,
    )
    var tab by remember(base.id) { mutableIntStateOf(0) }
    if (tab > tabs.lastIndex) tab = 0
    TabRow(
        selectedTabIndex = tab,
        containerColor = Color.Transparent,
        contentColor = colors.accent,
        indicator = { positions ->
            TabRowDefaults.SecondaryIndicator(
                Modifier.tabIndicatorOffset(positions[tab]).padding(horizontal = 28.dp).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                height = 3.dp, color = colors.accent,
            )
        },
        divider = { HorizontalDivider(color = colors.divider) },
    ) {
        tabs.forEachIndexed { i, label ->
            Tab(
                selected = tab == i,
                onClick = { tab = i },
                text = { Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium) },
                selectedContentColor = colors.accent,
                unselectedContentColor = colors.muted,
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "stationTab") { t ->
        when (t) {
            0 -> DetailsTab(tower, op)
            1 -> BandsTab(op, brand)
            else -> CellsTab(cells)
        }
    }
}

@Composable
private fun DetailsTab(tower: BtmapTower, op: TowerOperator?) {
    val created = tower.createdAt?.take(10)?.split('-')?.takeIf { it.size == 3 }?.let { (y, m, d) -> "$d.$m.$y" }
    val rows = listOfNotNull(
        InfoItem(tr("Współrzędne", "Coordinates"), coords(tower.lat, tower.lng), copy = true),
        tower.province?.let { InfoItem(tr("Województwo", "Region"), it) },
        (op?.stationIds?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: tower.stationId)?.let { InfoItem(tr("Numer stacji", "Station ID"), it, copy = true) },
        tower.heightM?.let { InfoItem(tr("Wysokość anten", "Antenna height"), "%.0f m".format(Locale.ROOT, it)) },
        tower.mastType?.let { InfoItem(tr("Konstrukcja", "Structure"), it) },
        tower.owner?.let { InfoItem(tr("Właściciel", "Owner"), it) },
        tower.azimuths.takeIf { it.isNotEmpty() }?.let { a -> InfoItem(tr("Azymuty sektorów", "Sector azimuths"), a.joinToString(" · ") { "$it°" }) },
        InfoItem(tr("Źródło", "Source"), if (tower.isCommunity) tr("Zgłoszenie społeczności", "Community submission") else tr("Wykaz UKE", "UKE registry")),
        created?.let { InfoItem(tr("Dodano", "Added"), it) },
        tower.notes?.let { InfoItem(tr("Uwagi", "Notes"), it) },
    )
    InfoGroup(rows)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BandsTab(op: TowerOperator?, brand: Color) {
    val colors = Btmap.colors
    val bands = op?.bands.orEmpty()
    if (bands.isEmpty()) {
        EmptyNote(tr("Brak pasm w wykazie dla tego operatora.", "No bands listed for this operator."))
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        TECH_ORDER.forEach { tech ->
            val list = bands.filter { it.tech.uppercase() == tech }.distinctBy { it.band }.sortedBy { it.band.toIntOrNull() ?: Int.MAX_VALUE }
            if (list.isEmpty()) return@forEach
            Surface(shape = RoundedCornerShape(20.dp), color = colors.cardRaised) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(techLabel(tech), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(tr("${list.size} ${plural(list.size, "pasmo", "pasma", "pasm")}", "${list.size} band${if (list.size == 1) "" else "s"}"), style = MaterialTheme.typography.labelMedium, color = colors.muted)
                    }
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        list.forEach { BandChip(it, brand) }
                    }
                    list.mapNotNull { it.entryDate }.maxOrNull()?.let { date ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            tr("Ostatni wpis UKE: ${date.split('-').reversed().joinToString(".")}", "Latest UKE entry: ${date.split('-').reversed().joinToString(".")}"),
                            style = MaterialTheme.typography.labelSmall, color = colors.faint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BandChip(band: TowerBand, brand: Color) {
    val colors = Btmap.colors
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(brand.copy(alpha = if (colors.isDark) 0.16f else 0.12f))
            .padding(start = 12.dp, end = if (band.isNew) 8.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(band.band, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(3.dp))
        Text("MHz", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        if (band.mode != null) {
            Spacer(Modifier.width(6.dp))
            Text(band.mode!!, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = brand)
        }
        if (band.isNew) {
            Spacer(Modifier.width(8.dp))
            Text(
                tr("NOWE", "NEW"),
                Modifier.clip(RoundedCornerShape(6.dp)).background(colors.good.copy(alpha = 0.2f)).padding(horizontal = 5.dp, vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = colors.good,
            )
        }
    }
}

private data class CellRow(val tech: String, val title: String, val detail: String)

/** eNB/gNB links and the cells the community added, for the operator shown. */
private fun cellRows(tower: BtmapTower, op: TowerOperator?): List<CellRow> {
    val links = tower.nodeLinks.filter { op == null || it.operator.equals(op.name, ignoreCase = true) }.map {
        val node = if (it.tech == "5G") "gNB" else "eNB"
        CellRow(it.tech, "$node ${it.nodeId}", tr("Powiązane przez społeczność", "Linked by the community"))
    }
    val cells = op?.bands.orEmpty().filter { it.nodeId != null || it.cellId != null || it.pci != null }.map { b ->
        val node = when (b.tech) { "5G" -> "gNB"; "LTE" -> "eNB"; else -> null }
        val title = listOfNotNull("${techLabel(b.tech)} ${b.band}", node?.let { n -> b.nodeId?.let { "$n $it" } }).joinToString(" · ")
        val detail = listOfNotNull(
            b.cellId?.let { "CID $it" },
            b.pci?.let { (if (b.tech == "UMTS") "PSC " else if (b.tech == "GSM") "BSIC " else "PCI ") + it },
            b.earfcn?.let { "ARFCN $it" },
            b.azimuth?.let { "$it°" },
        ).joinToString(" · ")
        CellRow(b.tech, title, detail)
    }
    return links + cells
}

@Composable
private fun CellsTab(rows: List<CellRow>) {
    InfoGroup(rows.map { InfoItem(it.title, it.detail.ifEmpty { "—" }) }, stacked = true)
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
    Spacer(Modifier.height(14.dp))
    if (site.stationId != null) Text(site.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
    fix?.let { Text(distanceText(it, site.lat, site.lng), style = MaterialTheme.typography.bodyMedium, color = colors.muted) }
    Spacer(Modifier.height(12.dp))
    Pill(if (btsearchId != null) "BTSearch" else tr("Własna baza (NTM)", "Own database (NTM)"), colors.muted)
    Spacer(Modifier.height(18.dp))
    Actions(site.lat, site.lng, title, url ?: geoUri(site.lat, site.lng), openLabel = if (url != null) "BTSearch" else null)
    Spacer(Modifier.height(18.dp))
    InfoGroup(
        listOfNotNull(
            InfoItem(tr("Współrzędne", "Coordinates"), coords(site.lat, site.lng), copy = true),
            site.stationId?.let { InfoItem(tr("Numer stacji", "Station ID"), it, copy = true) },
            InfoItem(tr("Źródło", "Source"), if (btsearchId != null) tr("Baza BTSearch na telefonie", "BTSearch database on the phone") else tr("Plik NetMonster", "NetMonster file")),
        ),
    )
}

// ---- Building blocks -------------------------------------------------------------------------

@Composable
private fun Header(operator: String, title: String, brand: Color, verified: Boolean, onClose: () -> Unit) {
    val colors = Btmap.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        OperatorMark(operator, brand)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(operator, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = brand, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (verified) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.CheckCircle, tr("Zweryfikowana przez społeczność", "Verified by the community"), tint = colors.accent, modifier = Modifier.size(20.dp))
                }
            }
        }
        FilledTonalIconButton(
            onClick = onClose,
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = colors.cardRaised),
        ) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close")) }
    }
}

/** The operator's initial on its brand colour, in a rounded square. */
@Composable
private fun OperatorMark(name: String, brand: Color) {
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(brand.copy(alpha = 0.2f)),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(brand), contentAlignment = Alignment.Center) {
            Text(
                name.firstOrNull { it.isLetter() }?.uppercase() ?: "?",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black,
                color = if (brand.luminance() > 0.55f) Color.Black else Color.White,
            )
        }
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun Pill(text: String, tint: Color, filled: Boolean = true) {
    val colors = Btmap.colors
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (filled) tint.copy(alpha = 0.16f) else colors.cardRaised)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        color = if (filled) tint else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Btmap.colors.muted)
    Spacer(Modifier.height(8.dp))
}

/** Navigate, share, open on the web and copy the position: big tonal tiles, easy to hit. */
@Composable
private fun Actions(lat: Double, lng: Double, title: String, url: String?, openLabel: String? = "btmap.pl") {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionTile(NavigateIcon, tr("Nawiguj", "Navigate"), Modifier.weight(1f)) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=%.6f,%.6f".format(Locale.ROOT, lat, lng)))
            runCatching { context.startActivity(intent) }.onFailure {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(geoUri(lat, lng)))) }
            }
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
private fun ActionTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = Btmap.colors
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(20.dp), color = colors.cardRaised) {
        Column(Modifier.padding(vertical = 14.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = colors.accent, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class InfoItem(val label: String, val value: String, val copy: Boolean = false)

/** Rows in one rounded group, label on the left and value on the right (or stacked). */
@Composable
private fun InfoGroup(rows: List<InfoItem>, stacked: Boolean = false) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    Surface(shape = RoundedCornerShape(20.dp), color = colors.cardRaised) {
        Column {
            rows.forEachIndexed { i, row ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.divider.copy(alpha = 0.6f))
                val copy = Modifier.clickable(enabled = row.copy) {
                    clipboard.setText(AnnotatedString(row.value))
                    Toast.makeText(context, tr("Skopiowano", "Copied"), Toast.LENGTH_SHORT).show()
                }
                if (stacked) {
                    Column(copy.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(row.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(row.value, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    }
                } else {
                    Row(copy.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.label, style = MaterialTheme.typography.bodyMedium, color = colors.muted, modifier = Modifier.padding(end = 12.dp))
                        Spacer(Modifier.weight(1f))
                        Text(row.value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                        if (row.copy) {
                            Spacer(Modifier.width(10.dp))
                            Icon(CopyIcon, tr("Kopiuj", "Copy"), tint = colors.faint, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(vertical = 20.dp), style = MaterialTheme.typography.bodyMedium, color = Btmap.colors.muted)
}

private val TECH_ORDER = listOf("5G", "LTE", "UMTS", "GSM", "IOT", "CDMA")

private fun techLabel(tech: String): String = when (tech.uppercase()) {
    "5G" -> "5G NR"
    "LTE" -> "LTE"
    "UMTS" -> "UMTS"
    "GSM" -> "GSM"
    "IOT" -> "IoT"
    else -> tech
}

private fun techsOf(op: TowerOperator?): List<String> =
    op?.bands.orEmpty().map { it.tech.uppercase() }.distinct().sortedBy { TECH_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }

private fun plural(n: Int, one: String, few: String, many: String): String =
    if (n == 1) one else if (n % 10 in 2..4 && n % 100 !in 12..14) few else many

private fun coords(lat: Double, lng: Double) = "%.5f, %.5f".format(Locale.ROOT, lat, lng)

private fun geoUri(lat: Double, lng: Double) = "geo:%.6f,%.6f?q=%.6f,%.6f".format(Locale.ROOT, lat, lng, lat, lng)

private fun distanceText(fix: GeoFix, lat: Double, lng: Double): String {
    val d = Geo.distanceMeters(fix.lat, fix.lng, lat, lng)
    val dir = compass(Geo.bearing(fix.lat, fix.lng, lat, lng))
    return tr("${formatDistance(d)} od Ciebie, na $dir", "${formatDistance(d)} from you, to the $dir")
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
