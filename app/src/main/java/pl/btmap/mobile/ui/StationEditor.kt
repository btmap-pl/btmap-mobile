package pl.btmap.mobile.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.api.CellDraft
import pl.btmap.core.api.StationDraft
import pl.btmap.core.location.GeoFix
import pl.btmap.core.model.Cell
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Countries
import pl.btmap.core.radio.Operators
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap
import java.util.Locale

/** A cell being edited; numbers stay text until sent, so half-typed values are allowed. */
private class EditCell(
    tech: String, band: String,
    nodeId: String = "", cellId: String = "", pci: String = "", earfcn: String = "", azimuth: String = "", tac: String = "", mode: String = "NSA",
) {
    var tech by mutableStateOf(tech)
    var band by mutableStateOf(band)
    var nodeId by mutableStateOf(nodeId)
    var cellId by mutableStateOf(cellId)
    var pci by mutableStateOf(pci)
    var earfcn by mutableStateOf(earfcn)
    var azimuth by mutableStateOf(azimuth)
    var tac by mutableStateOf(tac)
    var mode by mutableStateOf(mode)

    val key: String get() = "$tech|$band|$nodeId|$cellId|$pci"

    fun toDraft() = CellDraft(
        tech = tech,
        band = band,
        nodeId = nodeId.toLongOrNull(),
        cellId = cellId.toLongOrNull(),
        pci = pci.toIntOrNull(),
        earfcn = earfcn.toIntOrNull(),
        azimuth = azimuth.toIntOrNull(),
        tac = if (tech == "LTE" || tech == "5G") tac.toIntOrNull() else null,
        lac = if (tech == "UMTS" || tech == "GSM") tac.toIntOrNull() else null,
        mode = if (tech == "5G") mode else null,
    )
}

private val TECHS = listOf("5G", "LTE", "UMTS", "GSM")

/** Band codes the server's band plan understands, with a readable label. */
private val BAND_OPTIONS: Map<String, List<Pair<String, String>>> = mapOf(
    "LTE" to listOf("b28" to "700 MHz · B28", "b20" to "800 MHz · B20", "b8" to "900 MHz · B8", "b3" to "1800 MHz · B3", "b1" to "2100 MHz · B1", "b40" to "2300 TDD · B40", "b7" to "2600 MHz · B7", "b38" to "2600 TDD · B38", "b41" to "2600 TDD · B41"),
    "5G" to listOf("n28" to "700 MHz · n28", "n20" to "800 MHz · n20", "n8" to "900 MHz · n8", "n3" to "1800 MHz · n3", "n1" to "2100 MHz · n1", "n38" to "2600 TDD · n38", "n41" to "2600 TDD · n41", "n78" to "3500 MHz · n78"),
    "UMTS" to listOf("B8" to "900 MHz · B8", "B1" to "2100 MHz · B1"),
    "GSM" to listOf("GSM900" to "900 MHz", "GSM1800" to "1800 MHz · DCS"),
)

/** The bands used in Egypt; B41 and n41 are offered only there. */
private val EGYPTIAN_BANDS = setOf("b28", "b8", "b3", "b1", "b41", "n41", "n78", "B8", "B1", "GSM900", "GSM1800")

/** The bands to choose from in a country, as its band plan on btmap.pl has them. */
private fun bandOptions(tech: String, country: Countries.Country?): List<Pair<String, String>> = BAND_OPTIONS.getValue(tech).filter { (code, _) ->
    if (country == Countries.Country.EG) code in EGYPTIAN_BANDS else code != "b41" && code != "n41"
}

private val MAST_TYPES = listOf(
    "Nieznany", "Wieża kratowa", "Wieża rurowa", "Wieża strunobetonowa", "Maszt z odciągami", "Dach budynku", "Komin",
    "Wieża kościoła", "Wieża ciśnień", "Silos / elewator", "Obiekt przemysłowy", "Słup oświetleniowy / energetyczny", "Wewnątrz budynku", "Inny",
)

private val PROVINCES = listOf(
    "Dolnośląskie", "Kujawsko-pomorskie", "Lubelskie", "Lubuskie", "Łódzkie", "Małopolskie", "Mazowieckie", "Opolskie",
    "Podkarpackie", "Podlaskie", "Pomorskie", "Śląskie", "Świętokrzyskie", "Warmińsko-mazurskie", "Wielkopolskie", "Zachodniopomorskie",
)

/** The band code of a btmap.pl band ("1800" LTE → "b3"). */
private fun bandCode(tech: String, stored: String): String? {
    // Stored as a code ("b3", "n78", "B1", "GSM900"), a label ("1800 (b3)", "3500 (n78 C-Band)") or plain MHz.
    val t = tech.uppercase()
    Regex("\\(([bnB]\\d+)").find(stored)?.groupValues?.get(1)?.let { return if (t == "UMTS") it.uppercase() else it.lowercase() }
    if (stored.matches(Regex("[bn]\\d+|B\\d+|GSM(900|1800)"))) return stored
    return bandCodeOfMhz(tech, Regex("\\d+").find(stored)?.value ?: return null)
}

private fun bandCodeOfMhz(tech: String, mhz: String): String? = when (tech.uppercase()) {
    "LTE", "IOT" -> mapOf("700" to "b28", "800" to "b20", "900" to "b8", "1800" to "b3", "2100" to "b1", "2300" to "b40", "2600" to "b7")[mhz]
    "5G" -> mapOf("700" to "n28", "800" to "n20", "900" to "n8", "1800" to "n3", "2100" to "n1", "2600" to "n38", "3500" to "n78", "3600" to "n78")[mhz]
    "UMTS" -> mapOf("900" to "B8", "2100" to "B1")[mhz]
    "GSM" -> mapOf("900" to "GSM900", "1800" to "GSM1800")[mhz]
    else -> null
}

/** A cell the phone is using now, in the form's terms. */
private fun Cell.toEditCell(): EditCell? {
    val id = identity
    val b = id.band
    return when (id.rat) {
        Rat.LTE -> EditCell("LTE", b?.number?.let { "b$it" } ?: return null, id.nodeId?.toString().orEmpty(), id.localCellId?.toString().orEmpty(), id.physicalId?.toString().orEmpty(), id.channel?.toString().orEmpty(), tac = id.areaCode?.toString().orEmpty())
        Rat.NR -> EditCell("5G", b?.number?.let { "n$it" } ?: return null, id.nodeId?.toString().orEmpty(), id.localCellId?.toString().orEmpty(), id.physicalId?.toString().orEmpty(), id.channel?.toString().orEmpty(), tac = id.areaCode?.toString().orEmpty(), mode = if (role == CellRole.SECONDARY) "NSA" else "SA")
        Rat.WCDMA -> EditCell("UMTS", b?.number?.let { "B$it" } ?: return null, id.nodeId?.toString().orEmpty(), id.localCellId?.toString().orEmpty(), id.physicalId?.toString().orEmpty(), id.channel?.toString().orEmpty(), tac = id.areaCode?.toString().orEmpty())
        Rat.GSM -> EditCell("GSM", if ((b?.downlinkMhz ?: 0.0) > 1500) "GSM1800" else "GSM900", cellId = id.cid?.toString().orEmpty(), pci = id.physicalId?.toString().orEmpty(), earfcn = id.channel?.toString().orEmpty(), tac = id.areaCode?.toString().orEmpty())
    }
}

/** Form start for a new station at [lat],[lng] with the given operator preselected. */
internal data class EditorStart(
    val lat: Double,
    val lng: Double,
    val operator: String?,
    val tower: BtmapTower? = null,
    val notes: String = "",
)

/**
 * Add or correct a station in three steps: who and what (operator, ID, structure), where
 * (position and an address filled in from it), and the cells, taken from the network the phone is
 * on. Sent to moderation on btmap.pl (an administrator's go straight in).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun StationEditor(start: EditorStart, sims: List<SimState>, fix: GeoFix?, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val colors = Btmap.colors
    val account = rememberAccount()
    val scope = rememberCoroutineScope()
    val tower = start.tower
    val editing = tower?.isCommunity == true
    val op0 = tower?.mainOperator
    val address = tower?.address.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    var step by remember { mutableStateOf(0) }
    var lat by remember { mutableStateOf(tower?.lat ?: start.lat) }
    var lng by remember { mutableStateOf(tower?.lng ?: start.lng) }
    val country = Countries.at(lat, lng)
    val networks = Operators.networksOf(country?.mcc ?: "260").map { it.btmapName }.distinct()
    var operator by remember { mutableStateOf(op0?.name ?: start.operator?.takeIf { it in networks }) }
    var stationId by remember { mutableStateOf(tower?.stationId ?: op0?.stationIds?.firstOrNull().orEmpty()) }
    var city by remember { mutableStateOf(address.firstOrNull().orEmpty()) }
    var street by remember { mutableStateOf(address.drop(1).joinToString(", ")) }
    var province by remember { mutableStateOf(tower?.province?.takeIf { it in PROVINCES } ?: "") }
    var mastType by remember { mutableStateOf(tower?.mastType ?: "Nieznany") }
    var notes by remember { mutableStateOf(tower?.notes ?: start.notes) }
    var source by remember { mutableStateOf("") }
    val cells = remember {
        mutableStateListOf<EditCell>().apply {
            // Editing a BTMap station: all its cells, band-only ones included.
            op0?.bands.orEmpty().filter { tower?.isCommunity == true || it.nodeId != null || it.cellId != null || it.pci != null }.forEach { b ->
                val code = bandCode(b.tech, b.band) ?: return@forEach
                add(EditCell(b.tech.uppercase().let { if (it == "IOT") "LTE" else it }, code, b.nodeId?.toString().orEmpty(), b.cellId?.toString().orEmpty(), b.pci?.toString().orEmpty(), b.earfcn?.toString().orEmpty(), b.azimuth?.toString().orEmpty(), mode = b.mode ?: "NSA"))
            }
        }
    }
    var openCell by remember { mutableStateOf<EditCell?>(null) }
    val photoUris = remember { mutableStateListOf<android.net.Uri>() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val photoPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia(10),
    ) { uris -> uris.forEach { if (photoUris.size < 10 && it !in photoUris) photoUris.add(it) } }
    // A point picked on the map: the operator's own UKE/BTMap entry (then the station is built
    // from it) or another operator's mast (then only the place and structure are shared).
    var picked by remember { mutableStateOf<BtmapTower?>(null) }
    var sourceId by remember { mutableStateOf(tower?.id) }
    var busy by remember { mutableStateOf(false) }
    var geocoding by remember { mutableStateOf(false) }
    // The address follows the pin until the user types it; an edited station keeps its own.
    var addressByHand by remember { mutableStateOf(tower != null) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }

    // The phone's serving cells on the chosen network.
    val live = sims.filter { it.operator?.btmapName == operator }.flatMap { s -> s.cells.filter { it.isServing } }.mapNotNull { it.toEditCell() }
    val missingLive = live.filter { l -> cells.none { it.key == l.key } }
    // Plus numbers its sites after the eNB ("BT10374" is eNB 10374): offer it.
    val suggestedId = if (operator == "Plus") live.firstOrNull { it.tech == "LTE" && it.nodeId.isNotEmpty() }?.nodeId?.let { "BT$it" } else null

    androidx.compose.runtime.LaunchedEffect(lat, lng, step, addressByHand) {
        if (step != 1 || addressByHand) return@LaunchedEffect
        // Settle first (the pin moves while dragging), and keep to Nominatim's one request a second.
        kotlinx.coroutines.delay(900)
        geocoding = true
        val found = reverseGeocode(lat, lng)
        geocoding = false
        if (found == null || addressByHand) return@LaunchedEffect
        found.city?.let { city = it }
        street = found.street.orEmpty()
        found.province?.let { p -> PROVINCES.firstOrNull { it.equals(p, ignoreCase = true) }?.let { province = it } }
    }

    // Outside Poland there is no station registry, so BTMap gives the station its own ID.
    androidx.compose.runtime.LaunchedEffect(country, operator, step) {
        if (step >= 1 && country != null && country != Countries.Country.PL && (stationId.isBlank() || stationId.matches(Regex("BT_[A-Z]{2}_\\d+")))) {
            val node = live.firstOrNull { it.tech == "LTE" && it.nodeId.isNotEmpty() }?.nodeId
            val number = node ?: (((lat * 1e4).toLong() * 31 + (lng * 1e4).toLong()).mod(900_000L) + 100_000L).toString()
            stationId = "BT_${country.name}_$number"
        }
    }

    // What blocks the next step, said plainly.
    val blocker: String? = when (step) {
        0 -> if (operator == null) tr("Wybierz operatora.", "Pick the operator.") else null
        1 -> when {
            country == null -> tr("Pozycja musi być w Polsce, w Rumunii, na Ukrainie albo w Egipcie.", "The position must be in Poland, Romania, Ukraine or Egypt.")
            city.trim().length < 3 -> tr("Podaj miejscowość.", "Enter the town.")
            stationId.isBlank() -> tr("Wybierz punkt UKE na mapie albo wpisz numer stacji.", "Pick a UKE point on the map or enter the station ID.")
            else -> null
        }
        // Cells are optional (place, address and photos can go first); a cell that is there needs its PCI and channel.
        // Only the band is needed; PCI, channel and cell id are checked by the server when given.
        else -> null
    }

    fun submit() {
        busy = true; error = null
        scope.launch {
            try {
                done = account.submitStation(
                    StationDraft(
                        operator = operator.orEmpty(), stationId = stationId, city = city, street = street,
                        province = if (country == Countries.Country.PL) province else "",
                        lat = lat, lng = lng, mastType = mastType, owner = tower?.owner ?: "Nieznany",
                        notes = notes, editorNote = source, cells = cells.map { it.toDraft() },
                        sourceTowerId = sourceId,
                        photos = photoUris.map { pl.btmap.mobile.account.loadPhotoJpeg(context, it) },
                    ),
                )
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                busy = false
            }
        }
    }

    androidx.activity.compose.BackHandler(onBack = { if (step > 0) step-- else onDismiss() })
    run {
        Surface(
            // Swallow touches so nothing underneath (the map, the tab bar) reacts.
            Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Header with the step progress.
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close")) }
                    Text(
                        if (editing) tr("Edycja stacji", "Edit station") else tr("Nowa stacja", "New station"),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                    )
                    Text(tr("Krok ${step + 1} z 3", "Step ${step + 1} of 3", "Крок ${step + 1} з 3"), style = MaterialTheme.typography.labelLarge, color = colors.muted)
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) { i ->
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (i <= step) colors.accent else colors.divider))
                    }
                }

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    StepTitle(
                        when (step) { 0 -> tr("Czyja to stacja?", "Whose station is it?"); 1 -> tr("Gdzie stoi?", "Where is it?"); else -> tr("Jakie ma komórki?", "Which cells does it have?") },
                        when (step) {
                            0 -> tr("Wybierz sieć, do której należy stacja.", "Pick the network the station belongs to.")
                            1 -> tr("Dotknij mapy, aby postawić pinezkę, albo wybierz punkt UKE lub wieżę innego operatora. Adres uzupełni się sam.", "Tap the map to place the pin, or pick a UKE point or another operator's mast. The address fills itself in.")
                            else -> tr("Komórki z Twojej sieci są już dodane (dotknij, aby poprawić). Możesz też wysłać stację bez komórek.", "The cells from your network are added (tap one to correct it). You can also send the station without cells.")
                        },
                    )
                    AnimatedVisibility(error != null) {
                        Surface(shape = RoundedCornerShape(18.dp), color = colors.bad.copy(alpha = 0.14f)) {
                            Text(error.orEmpty(), Modifier.fillMaxWidth().padding(14.dp), color = colors.bad, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                    }

                    when (step) {
                        0 -> {
                            // Every network visible at once: a 2-column grid of logo tiles.
                            networks.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { name ->
                                        OperatorTile(name, selected = operator == name, enabled = !editing || operator == name, modifier = Modifier.weight(1f)) { operator = name }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        1 -> {
                            SitePickerMap(
                                lat, lng, operator, picked?.id,
                                onPick = { la, ln ->
                                    lat = la; lng = ln
                                    addressByHand = false
                                    if (!editing) { picked = null; sourceId = null }
                                },
                                onTower = { t ->
                                    lat = t.lat; lng = t.lng
                                    picked = t
                                    // UKE addresses are terse ("Piotrowice, 392"): the street comes from the map.
                                    t.address.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() }?.let { city = it }
                                    addressByHand = false
                                    t.province?.let { p -> PROVINCES.firstOrNull { it.equals(p, ignoreCase = true) }?.let { province = it } }
                                    t.mastType?.let { mastType = it }
                                    if (!editing && t.mainOperator?.name == operator) {
                                        sourceId = t.id
                                        if (stationId.isBlank()) t.stationId?.let { stationId = it }
                                    } else if (!editing) {
                                        sourceId = null
                                    }
                                },
                            )
                            picked?.let { t ->
                                val own = t.mainOperator?.name == operator
                                val brand = colors.brand(Color(operatorArgb(t.mainOperator?.name, t.mainOperator?.color)))
                                Surface(shape = RoundedCornerShape(20.dp), color = brand.copy(alpha = 0.12f)) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OperatorLogo(t.mainOperator?.name ?: "?", brand, 40.dp)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                when {
                                                    own && t.isCommunity -> tr("Ta stacja jest już w BTMap: wyślesz jej aktualizację", "This station is in BTMap already: you send an update")
                                                    own -> tr("Wpis UKE Twojej stacji: dane wzięte z niego", "UKE entry of your station: data taken from it")
                                                    else -> tr("Na tej samej wieży co ${t.mainOperator?.name}", "On the same mast as ${t.mainOperator?.name}", "На тій самій вежі, що й ${t.mainOperator?.name}")
                                                },
                                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                                            )
                                            Text(listOfNotNull(t.stationId, t.address.takeIf { it.isNotBlank() }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                                        }
                                        if (!editing) IconButton(onClick = { picked = null; sourceId = null }) { Icon(Icons.Outlined.Close, tr("Odłącz", "Detach"), tint = colors.muted) }
                                    }
                                }
                            }
                            Surface(shape = RoundedCornerShape(24.dp), color = colors.card) {
                                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(44.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.LocationOn, null, tint = colors.accent)
                                        }
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("%.5f, %.5f".format(Locale.ROOT, lat, lng), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            Text(
                                                when (country) {
                                                    Countries.Country.PL -> tr("Polska", "Poland"); Countries.Country.RO -> tr("Rumunia", "Romania")
                                                    Countries.Country.UA -> tr("Ukraina", "Ukraine"); Countries.Country.EG -> tr("Egipt", "Egypt"); null -> tr("Poza obsługiwanymi krajami", "Outside the supported countries")
                                                },
                                                style = MaterialTheme.typography.bodySmall, color = if (country == null) colors.bad else colors.muted,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    if (fix != null) FilledTonalButton(
                                        onClick = { lat = fix.lat; lng = fix.lng; addressByHand = false },
                                        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Outlined.LocationOn, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(fix.accuracyMeters?.let { tr("Ustaw na mojej pozycji (±${it.toInt()} m)", "Set to my position (±${it.toInt()} m)", "Встановити моє місцезнаходження (±${it.toInt()} м)") } ?: tr("Ustaw na mojej pozycji", "Set to my position"), maxLines = 1)
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tr("Adres", "Address"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                if (geocoding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else if (!addressByHand) Text(tr("z mapy OpenStreetMap", "from OpenStreetMap"), style = MaterialTheme.typography.labelSmall, color = colors.muted)
                            }
                            Field(city, { city = it; addressByHand = true }, tr("Miejscowość", "Town"))
                            Field(street, { street = it; addressByHand = true }, tr("Ulica i numer", "Street and number"))
                            if (country == Countries.Country.PL) Picker(tr("Województwo", "Region"), province.ifEmpty { tr("Wybierz", "Pick") }, PROVINCES) { province = it }
                            Field(
                                stationId, { stationId = it.take(40) },
                                if (country == Countries.Country.PL) tr("Numer stacji (z wykazu UKE)", "Station ID (from the UKE registry)") else tr("Numer stacji (nadany automatycznie)", "Station ID (assigned automatically)"),
                            )
                            if (country == Countries.Country.PL && stationId.isBlank()) {
                                Text(tr("Wybierz na mapie punkt UKE swojego operatora: numer wpisze się sam.", "Pick your operator's UKE point on the map: the ID fills itself in."), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                            }
                            if (country == Countries.Country.PL && suggestedId != null && stationId != suggestedId) {
                                Suggestion(tr("Użyj $suggestedId (z Twojego eNB)", "Use $suggestedId (from your eNB)", "Використати $suggestedId (з вашого eNB)")) { stationId = suggestedId }
                            }
                            Text(tr("Konstrukcja", "Structure"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                MAST_TYPES.forEach { t -> ChoiceChip(t, mastType == t) { mastType = t } }
                            }
                        }
                        else -> {
                            if (missingLive.isNotEmpty()) {
                                Surface(onClick = { cells.addAll(missingLive) }, shape = RoundedCornerShape(20.dp), color = colors.accent.copy(alpha = 0.14f)) {
                                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(40.dp).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
                                            Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(tr("Dodaj z mojej sieci (${missingLive.size})", "Add from my network (${missingLive.size})", "Додати з моєї мережі (${missingLive.size})"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.accent)
                                            Text(missingLive.joinToString(" · ") { bandLabel(it) }, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                                        }
                                    }
                                }
                            }
                            cells.forEach { cell ->
                                CellSummary(cell, country, open = openCell === cell, onToggle = { openCell = if (openCell === cell) null else cell }, onDelete = { cells.remove(cell); if (openCell === cell) openCell = null })
                            }
                            OutlinedButton(onClick = { EditCell("LTE", "b3").also { cells.add(it); openCell = it } }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(tr("Dodaj komórkę ręcznie", "Add a cell by hand"))
                            }
                            if (cells.isEmpty()) Text(
                                tr("Możesz wysłać stację bez komórek: położenie, adres i zdjęcia. Komórki dodasz później, edytując stację.", "You can send the station without cells: place, address and photos. Add the cells later by editing it."),
                                style = MaterialTheme.typography.bodySmall, color = colors.muted,
                            )
                            // Photos join the station once the submission is approved.
                            Text(tr("Zdjęcia (opcjonalnie, do 10)", "Photos (optional, up to 10)"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                photoUris.forEach { uri ->
                                    Box {
                                        coil.compose.AsyncImage(uri, null, Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                                        Box(
                                            Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { photoUris.remove(uri) },
                                            contentAlignment = Alignment.Center,
                                        ) { Icon(Icons.Outlined.Close, tr("Usuń zdjęcie", "Remove photo"), tint = Color.White, modifier = Modifier.size(16.dp)) }
                                    }
                                }
                                if (photoUris.size < 10) Box(
                                    Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(colors.accent.copy(alpha = 0.12f))
                                        .clickable { photoPicker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Outlined.Add, null, tint = colors.accent)
                                        Text(tr("Dodaj", "Add"), style = MaterialTheme.typography.labelMedium, color = colors.accent, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Field(source, { source = it }, tr("Skąd masz dane? (dla moderatora, opcjonalnie)", "Where is the data from? (for the moderator, optional)"), singleLine = false)
                            Field(notes, { notes = it }, tr("Opis stacji (opcjonalnie)", "Station description (optional)"), singleLine = false)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // Bottom bar: back and next / send, with what is missing above it.
                Surface(color = colors.card, shadowElevation = 8.dp) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        blocker?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.muted, modifier = Modifier.padding(bottom = 8.dp)) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (step > 0) OutlinedButton(onClick = { step--; error = null }, shape = RoundedCornerShape(18.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                                Text(tr("Wstecz", "Back"), fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = {
                                    error = null
                                    if (step < 2) {
                                        step++
                                        // Entering the cells step fills in the phone's cells once.
                                        if (step == 2 && cells.isEmpty()) cells.addAll(live)
                                    } else submit()
                                },
                                enabled = blocker == null && !busy,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.weight(if (step > 0) 1.4f else 1f).height(52.dp),
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                else Text(if (step < 2) tr("Dalej", "Next") else tr("Wyślij do moderacji", "Send to moderation"), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    done?.let { status ->
        AlertDialog(
            onDismissRequest = { onDone(status) },
            containerColor = colors.card,
            title = { Text(if (status == "APPROVED") tr("Opublikowano", "Published") else tr("Wysłano do moderacji", "Sent to moderation"), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (status == "APPROVED") tr("Stacja jest już na mapie.", "The station is on the map already.")
                    else tr("Dziękujemy! Status znajdziesz w Ustawienia → Konto BTMap.", "Thank you! Its status is in Settings → BTMap account."),
                )
            },
            confirmButton = { TextButton(onClick = { onDone(status) }) { Text("OK") } },
        )
    }
}

@Composable
private fun StepTitle(title: String, subtitle: String) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Btmap.colors.muted)
    }
}

/** A network to pick: its logo large, the name under it, an outline in its colour when chosen. */
@Composable
private fun OperatorTile(name: String, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = Btmap.colors
    val brand = colors.brand(Color(operatorArgb(name)))
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) brand.copy(alpha = 0.16f) else colors.card)
            .border(if (selected) 2.5.dp else 1.dp, if (selected) brand else colors.divider, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OperatorLogo(name, brand, 56.dp)
        Spacer(Modifier.height(10.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (enabled) MaterialTheme.colorScheme.onSurface else colors.faint)
    }
}

@Composable
private fun ChoiceChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = Btmap.colors
    val shape = RoundedCornerShape(12.dp)
    Text(
        text,
        Modifier.clip(shape).background(if (selected) colors.accent.copy(alpha = 0.18f) else colors.card)
            .border(1.dp, if (selected) colors.accent else colors.divider, shape)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelLarge, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        color = if (selected) colors.accent else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun Suggestion(text: String, onClick: () -> Unit) {
    val colors = Btmap.colors
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = colors.accent.copy(alpha = 0.12f)) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge, color = colors.accent, fontWeight = FontWeight.SemiBold)
    }
}

private fun bandLabel(c: EditCell): String =
    (BAND_OPTIONS[c.tech]?.firstOrNull { it.first == c.band }?.second ?: c.band).let { "${c.tech} $it" }

/** One cell as a card: what it is and its numbers; tapping opens the fields to correct it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CellSummary(cell: EditCell, country: Countries.Country?, open: Boolean, onToggle: () -> Unit, onDelete: () -> Unit) {
    val colors = Btmap.colors
    // Band only is fine; the card just says which numbers are still unknown.
    val incomplete = false
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.card)
            .border(if (open) 2.dp else 1.dp, if (open) colors.accent else if (incomplete) colors.poor else colors.divider, shape),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(colors.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text(when (cell.tech) { "5G" -> "5G"; "LTE" -> "4G"; "UMTS" -> "3G"; else -> "2G" }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black, color = colors.accent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(BAND_OPTIONS[cell.tech]?.firstOrNull { it.first == cell.band }?.second ?: cell.band, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                val parts = listOfNotNull(
                    cell.nodeId.takeIf(String::isNotEmpty)?.let { (if (cell.tech == "5G") "gNB " else if (cell.tech == "LTE") "eNB " else "RNC ") + it },
                    cell.cellId.takeIf(String::isNotEmpty)?.let { "CID $it" },
                    cell.pci.takeIf(String::isNotEmpty)?.let { "PCI $it" },
                    cell.azimuth.takeIf(String::isNotEmpty)?.let { "$it°" },
                )
                Text(
                    parts.joinToString(" · ").ifEmpty { tr("Tylko pasmo · dotknij, aby dodać dane komórki", "Band only · tap to add cell data") },
                    style = MaterialTheme.typography.bodySmall, color = if (incomplete) colors.poor else colors.muted,
                )
            }
            IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, tr("Usuń komórkę", "Remove cell"), tint = colors.faint) }
        }
        AnimatedVisibility(open) { CellFields(cell, country) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CellFields(cell: EditCell, country: Countries.Country?) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TECHS.forEachIndexed { i, t ->
                SegmentedButton(
                    selected = cell.tech == t,
                    onClick = { if (cell.tech != t) { cell.tech = t; cell.band = bandOptions(t, country).first().first } },
                    shape = SegmentedButtonDefaults.itemShape(i, TECHS.size),
                    icon = {},
                ) { Text(t, style = MaterialTheme.typography.labelLarge) }
            }
        }
        val options = bandOptions(cell.tech, country)
        Picker(tr("Pasmo", "Band"), BAND_OPTIONS[cell.tech]?.firstOrNull { it.first == cell.band }?.second ?: cell.band, options.map { it.second }) { label ->
            options.firstOrNull { it.second == label }?.let { cell.band = it.first }
        }
        val nodeLabel = when (cell.tech) { "5G" -> "gNB"; "LTE" -> "eNB"; "UMTS" -> "RNC"; else -> null }
        val pciLabel = when (cell.tech) { "UMTS" -> "PSC"; "GSM" -> "BSIC"; else -> "PCI" }
        val chLabel = when (cell.tech) { "5G" -> "NR-ARFCN"; "LTE" -> "EARFCN"; "UMTS" -> "UARFCN"; else -> "ARFCN" }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (nodeLabel != null) Field(cell.nodeId, { cell.nodeId = it.digits() }, nodeLabel, Modifier.weight(1f), numeric = true)
            Field(cell.cellId, { cell.cellId = it.digits() }, if (cell.tech == "5G") "NCI" else "CID", Modifier.weight(1f), numeric = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(cell.pci, { cell.pci = it.digits() }, pciLabel, Modifier.weight(1f), numeric = true)
            Field(cell.earfcn, { cell.earfcn = it.digits() }, chLabel, Modifier.weight(1f), numeric = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Field(cell.azimuth, { cell.azimuth = it.digits() }, tr("Azymut °", "Azimuth °"), Modifier.weight(1f), numeric = true)
            Field(cell.tac, { cell.tac = it.digits() }, if (cell.tech == "LTE" || cell.tech == "5G") "TAC" else "LAC", Modifier.weight(1f), numeric = true)
        }
        if (cell.tech == "5G") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("NSA", "SA").forEachIndexed { i, m ->
                    SegmentedButton(selected = cell.mode == m, onClick = { cell.mode = m }, shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}) { Text("5G $m") }
                }
            }
        }
    }
}

private data class FoundAddress(val city: String?, val street: String?, val province: String?)

/** Town, street and region of a position from OpenStreetMap (Nominatim), when the user asks. */
private suspend fun reverseGeocode(lat: Double, lng: Double): FoundAddress? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
        val url = java.net.URL("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=18&addressdetails=1&accept-language=pl&lat=%.6f&lon=%.6f".format(Locale.ROOT, lat, lng))
        val conn = url.openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "BTMap-Mobile")
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val a = org.json.JSONObject(body).optJSONObject("address") ?: return@runCatching null
        fun s(k: String) = a.optString(k).takeIf { it.isNotBlank() }
        val city = s("city") ?: s("town") ?: s("village") ?: s("hamlet") ?: s("municipality")
        val street = listOfNotNull(s("road"), s("house_number")).joinToString(" ").ifBlank { null }
        val province = s("state")?.removePrefix("województwo ")?.replaceFirstChar { it.uppercase() }
        FoundAddress(city, street, province)
    }.getOrNull()
}

private fun String.digits() = filter(Char::isDigit).take(12)

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(), numeric: Boolean = false, singleLine: Boolean = true) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = modifier,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Btmap.colors.divider),
    )
}

/** A read-only field that opens a menu of choices. */
@Composable
private fun Picker(label: String, value: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, label = { Text(label) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
            trailingIcon = { Text("▾", color = Btmap.colors.muted) },
            colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Btmap.colors.divider),
        )
        // The text field swallows taps; a transparent layer on top opens the menu.
        Box(Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).clickable { open = true })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false }) }
        }
    }
}

/** The live cells' operator for a new station: the data SIM's network. */
internal fun preferredOperator(sims: List<SimState>): String? =
    (sims.firstOrNull { it.isDataSim } ?: sims.firstOrNull())?.operator?.btmapName

/**
 * Where the station stands: tap the map to put the pin, or tap a point. UKE permits and BTMap
 * stations of every network are shown, so a new station can go on a known mast (another
 * operator's tower) or take over the UKE entry of its own operator.
 */
@Composable
private fun SitePickerMap(
    lat: Double,
    lng: Double,
    operator: String?,
    selectedId: String?,
    onPick: (Double, Double) -> Unit,
    onTower: (BtmapTower) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as pl.btmap.mobile.BtmapApp
    val colors = Btmap.colors
    val scope = rememberCoroutineScope()
    val mapView = remember {
        createMap(context, colors.isDark).apply {
            controller.setZoom(15.5)
            controller.setCenter(org.osmdroid.util.GeoPoint(lat, lng))
        }
    }
    val overlay = remember { PickerOverlay(context.resources.displayMetrics.density) }
    var loading by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(0) }
    overlay.pin = org.osmdroid.util.GeoPoint(lat, lng)
    overlay.operator = operator
    overlay.selectedId = selectedId
    overlay.accent = colors.accent.toArgbInt()
    overlay.onPick = onPick
    overlay.onTower = onTower

    DisposableEffect(mapView) {
        var job: kotlinx.coroutines.Job? = null
        fun load() {
            job?.cancel()
            job = scope.launch {
                kotlinx.coroutines.delay(350)
                if (mapView.zoomLevelDouble < 13.0) { overlay.towers = emptyList(); count = 0; mapView.invalidate(); return@launch }
                // Three times the visible area, so nearby points are there before the map is moved.
                val b = mapView.boundingBox
                val dLat = b.latNorth - b.latSouth
                val dLng = b.lonEast - b.lonWest
                loading = true
                val towers = try {
                    app.core.api.towersIn(b.latSouth - dLat, b.lonWest - dLng, b.latNorth + dLat, b.lonEast + dLng, mapView.zoomLevelDouble.toInt(), source = "ALL")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } finally {
                    loading = false
                }
                towers?.let { overlay.towers = it; count = it.size; mapView.invalidate() }
            }
        }
        val listener = object : org.osmdroid.events.MapListener {
            override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean { load(); return false }
            override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean { load(); return false }
        }
        mapView.overlays.add(overlay)
        mapView.addMapListener(listener)
        // Dragging the map must not scroll the form around it.
        mapView.setOnTouchListener { v, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
            false
        }
        mapView.onResume()
        load()
        onDispose {
            job?.cancel()
            mapView.removeMapListener(listener)
            mapView.onPause()
            mapView.onDetach()
        }
    }
    // The map stays still when the pin is put somewhere on it; a place out of sight (my position) is brought into view.
    androidx.compose.runtime.LaunchedEffect(lat, lng) {
        val pin = org.osmdroid.util.GeoPoint(lat, lng)
        if (!mapView.boundingBox.contains(pin)) mapView.controller.animateTo(pin)
        mapView.invalidate()
    }

    Column {
        Box(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(24.dp)).border(1.dp, colors.divider, RoundedCornerShape(24.dp))) {
            androidx.compose.ui.viewinterop.AndroidView({ mapView }, Modifier.fillMaxSize())
            if (loading) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).padding(12.dp).size(20.dp), strokeWidth = 2.dp)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(colors.accent, tr("pinezka", "pin"), filled = true)
            Legend(colors.muted, tr("UKE", "UKE"), filled = true)
            Legend(colors.muted, tr("BTMap", "BTMap"), filled = false)
            Spacer(Modifier.weight(1f))
            Text(if (count > 0) tr("$count punktów", "$count points", "$count точок") else tr("Przybliż, aby zobaczyć punkty", "Zoom in to see points"), style = MaterialTheme.typography.labelSmall, color = colors.muted)
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, filled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(CircleShape).then(if (filled) Modifier.background(color) else Modifier.border(2.dp, color, CircleShape)),
        )
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Btmap.colors.muted)
    }
}

private fun Color.toArgbInt(): Int = android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())

/** Draws the points (UKE filled, BTMap as rings, own network larger) and the pin; handles taps. */
private class PickerOverlay(private val density: Float) : org.osmdroid.views.overlay.Overlay() {
    @Volatile var towers: List<BtmapTower> = emptyList()
    @Volatile var pin: org.osmdroid.util.GeoPoint? = null
    @Volatile var operator: String? = null
    @Volatile var selectedId: String? = null
    @Volatile var accent: Int = 0xFF2E9E7A.toInt()
    var onPick: (Double, Double) -> Unit = { _, _ -> }
    var onTower: (BtmapTower) -> Unit = {}

    private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE }
    private val p = android.graphics.Point()

    override fun draw(canvas: android.graphics.Canvas, mapView: org.osmdroid.views.MapView, shadow: Boolean) {
        if (shadow) return
        val proj = mapView.projection
        for (t in towers) {
            proj.toPixels(org.osmdroid.util.GeoPoint(t.lat, t.lng), p)
            val own = t.mainOperator?.name == operator
            val r = (if (own) 8f else 6f) * density
            val c = operatorArgb(t.mainOperator?.name, t.mainOperator?.color).toInt()
            if (t.isCommunity) {
                fill.color = 0xCC0B1220.toInt(); canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, fill)
                stroke.color = c; stroke.strokeWidth = 3f * density; canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, stroke)
            } else {
                fill.color = c; canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, fill)
                stroke.color = android.graphics.Color.WHITE; stroke.strokeWidth = 1.5f * density; canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, stroke)
            }
            if (t.id == selectedId) {
                stroke.color = accent; stroke.strokeWidth = 3f * density
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r + 6 * density, stroke)
            }
        }
        pin?.let { g ->
            proj.toPixels(g, p)
            val x = p.x.toFloat(); val y = p.y.toFloat()
            fill.color = (accent and 0x00FFFFFF) or 0x40000000
            canvas.drawCircle(x, y, 18f * density, fill)
            fill.color = accent
            canvas.drawCircle(x, y, 8f * density, fill)
            stroke.color = android.graphics.Color.WHITE; stroke.strokeWidth = 3f * density
            canvas.drawCircle(x, y, 8f * density, stroke)
        }
    }

    override fun onSingleTapConfirmed(e: android.view.MotionEvent, mapView: org.osmdroid.views.MapView): Boolean {
        val proj = mapView.projection
        val max = 22f * density
        var best: BtmapTower? = null
        var bestD = Float.MAX_VALUE
        for (t in towers) {
            proj.toPixels(org.osmdroid.util.GeoPoint(t.lat, t.lng), p)
            val d = kotlin.math.hypot((p.x - e.x).toDouble(), (p.y - e.y).toDouble()).toFloat()
            if (d < bestD) { bestD = d; best = t }
        }
        if (best != null && bestD <= max) onTower(best)
        else {
            val g = proj.fromPixels(e.x.toInt(), e.y.toInt())
            onPick(g.latitude, g.longitude)
        }
        mapView.invalidate()
        return true
    }
}

/**
 * The station form opens over the whole app (tab bar included), drawn by the app shell in the
 * main window, which handles the system bars and the keyboard like every other screen.
 */
internal object EditorHost {
    var request by mutableStateOf<EditorStart?>(null)
        private set
    private var onDone: (String) -> Unit = {}

    fun open(start: EditorStart, done: (String) -> Unit = {}) { onDone = done; request = start }
    fun close() { request = null }
    fun finish(status: String) { request = null; onDone(status) }
}
