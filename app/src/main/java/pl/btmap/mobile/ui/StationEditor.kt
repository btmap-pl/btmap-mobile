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
    "LTE" to listOf("b28" to "700 MHz · B28", "b20" to "800 MHz · B20", "b8" to "900 MHz · B8", "b3" to "1800 MHz · B3", "b1" to "2100 MHz · B1", "b7" to "2600 MHz · B7", "b38" to "2600 TDD · B38"),
    "5G" to listOf("n28" to "700 MHz · n28", "n20" to "800 MHz · n20", "n8" to "900 MHz · n8", "n3" to "1800 MHz · n3", "n1" to "2100 MHz · n1", "n38" to "2600 TDD · n38", "n78" to "3500 MHz · n78"),
    "UMTS" to listOf("B8" to "900 MHz · B8", "B1" to "2100 MHz · B1"),
    "GSM" to listOf("GSM900" to "900 MHz", "GSM1800" to "1800 MHz · DCS"),
)

private val MAST_TYPES = listOf(
    "Nieznany", "Wieża kratowa", "Wieża rurowa", "Wieża strunobetonowa", "Maszt z odciągami", "Dach budynku", "Komin",
    "Wieża kościoła", "Wieża ciśnień", "Silos / elewator", "Obiekt przemysłowy", "Słup oświetleniowy / energetyczny", "Wewnątrz budynku", "Inny",
)

private val PROVINCES = listOf(
    "Dolnośląskie", "Kujawsko-pomorskie", "Lubelskie", "Lubuskie", "Łódzkie", "Małopolskie", "Mazowieckie", "Opolskie",
    "Podkarpackie", "Podlaskie", "Pomorskie", "Śląskie", "Świętokrzyskie", "Warmińsko-mazurskie", "Wielkopolskie", "Zachodniopomorskie",
)

/** The band code of a btmap.pl band ("1800" LTE → "b3"). */
private fun bandCode(tech: String, mhz: String): String? = when (tech.uppercase()) {
    "LTE", "IOT" -> mapOf("700" to "b28", "800" to "b20", "900" to "b8", "1800" to "b3", "2100" to "b1", "2600" to "b7")[mhz]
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
)

/**
 * Add or correct a station, as on btmap.pl: operator, ID, address, position, structure and the
 * cells, which can be taken from the cells the phone is on right now. Sent to moderation (an
 * administrator's go straight in).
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

    var lat by remember { mutableStateOf("%.6f".format(Locale.ROOT, tower?.lat ?: start.lat)) }
    var lng by remember { mutableStateOf("%.6f".format(Locale.ROOT, tower?.lng ?: start.lng)) }
    val latValue = lat.replace(',', '.').toDoubleOrNull()
    val lngValue = lng.replace(',', '.').toDoubleOrNull()
    val country = if (latValue != null && lngValue != null) Countries.at(latValue, lngValue) else null
    val networks = Operators.networksOf(country?.mcc ?: "260").map { it.btmapName }.distinct()
    var operator by remember { mutableStateOf(op0?.name ?: start.operator?.takeIf { it in networks } ?: networks.first()) }
    if (operator !in networks && !editing) operator = networks.first()
    var stationId by remember { mutableStateOf(tower?.stationId ?: op0?.stationIds?.firstOrNull().orEmpty()) }
    var city by remember { mutableStateOf(address.firstOrNull().orEmpty()) }
    var street by remember { mutableStateOf(address.drop(1).joinToString(", ")) }
    var province by remember { mutableStateOf(tower?.province?.takeIf { it in PROVINCES } ?: "Mazowieckie") }
    var mastType by remember { mutableStateOf(tower?.mastType ?: "Nieznany") }
    var notes by remember { mutableStateOf(tower?.notes.orEmpty()) }
    var source by remember { mutableStateOf("") }
    val cells = remember {
        mutableStateListOf<EditCell>().apply {
            op0?.bands.orEmpty().filter { it.nodeId != null || it.cellId != null || it.pci != null }.forEach { b ->
                val code = bandCode(b.tech, b.band) ?: return@forEach
                add(EditCell(b.tech.uppercase().let { if (it == "IOT") "LTE" else it }, code, b.nodeId?.toString().orEmpty(), b.cellId?.toString().orEmpty(), b.pci?.toString().orEmpty(), b.earfcn?.toString().orEmpty(), b.azimuth?.toString().orEmpty(), mode = b.mode ?: "NSA"))
            }
        }
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }

    // The phone's serving cells on the chosen network: one tap fills the cell list.
    val live = sims.filter { it.operator?.btmapName == operator }.flatMap { s -> s.cells.filter { it.isServing } }.mapNotNull { it.toEditCell() }
    val missingLive = live.filter { l -> cells.none { it.key == l.key } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close")) }
                    Column(Modifier.weight(1f)) {
                        Text(if (editing) tr("Edycja stacji", "Edit station") else tr("Nowa stacja", "New station"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(tr("Trafi do moderacji na btmap.pl", "Goes to moderation on btmap.pl"), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                    Button(
                        onClick = {
                            error = null
                            val la = latValue; val ln = lngValue
                            if (la == null || ln == null) { error = tr("Podaj poprawne współrzędne.", "Enter valid coordinates."); return@Button }
                            busy = true
                            scope.launch {
                                try {
                                    val status = account.submitStation(
                                        StationDraft(
                                            operator = operator, stationId = stationId, city = city, street = street,
                                            province = if (country == Countries.Country.PL || country == null) province else "",
                                            lat = la, lng = ln, mastType = mastType, owner = tower?.owner ?: "Nieznany",
                                            notes = notes, editorNote = source, cells = cells.map { it.toDraft() },
                                            sourceTowerId = tower?.id,
                                        ),
                                    )
                                    done = status
                                } catch (e: Exception) {
                                    error = e.message ?: e.javaClass.simpleName
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Text(tr("Wyślij", "Send"), fontWeight = FontWeight.Bold)
                    }
                }

                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    AnimatedVisibility(error != null) {
                        Surface(shape = RoundedCornerShape(18.dp), color = colors.bad.copy(alpha = 0.14f)) {
                            Text(error.orEmpty(), Modifier.fillMaxWidth().padding(14.dp), color = colors.bad, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                    }

                    Section(tr("Operator", "Operator")) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            networks.forEach { name ->
                                val on = name == operator
                                val brand = colors.brand(Color(operatorArgb(name)))
                                val shape = RoundedCornerShape(18.dp)
                                Row(
                                    Modifier.clip(shape).background(if (on) brand.copy(alpha = 0.18f) else colors.cardRaised)
                                        .border(if (on) 2.dp else 1.dp, if (on) brand else colors.divider, shape)
                                        .clickable(enabled = !editing) { operator = name }
                                        .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OperatorLogo(name, brand, 34.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text(name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (editing) Hint(tr("Operatora edytowanej stacji nie można zmienić.", "The operator of a station being edited cannot change."))
                    }

                    Section(tr("Stacja", "Station")) {
                        Field(stationId, { stationId = it }, tr("Numer stacji (np. BT10374)", "Station ID (e.g. BT10374)"))
                        Field(city, { city = it }, tr("Miejscowość", "Town"))
                        Field(street, { street = it }, tr("Ulica, numer, opis miejsca", "Street, number, place"))
                        if (country == null || country == Countries.Country.PL) Picker(tr("Województwo", "Region"), province, PROVINCES) { province = it }
                        Picker(tr("Konstrukcja", "Structure"), mastType, MAST_TYPES) { mastType = it }
                    }

                    Section(tr("Położenie", "Position")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Field(lat, { lat = it }, tr("Szerokość", "Latitude"), Modifier.weight(1f), numeric = true)
                            Field(lng, { lng = it }, tr("Długość", "Longitude"), Modifier.weight(1f), numeric = true)
                        }
                        if (fix != null) {
                            FilledTonalButton(
                                onClick = { lat = "%.6f".format(Locale.ROOT, fix.lat); lng = "%.6f".format(Locale.ROOT, fix.lng) },
                                shape = RoundedCornerShape(16.dp),
                            ) {
                                Icon(Icons.Outlined.LocationOn, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(fix.accuracyMeters?.let { a -> tr("Moja pozycja (±${a.toInt()} m)", "My position (±${a.toInt()} m)") } ?: tr("Moja pozycja", "My position"))
                            }
                        }
                        Hint(
                            when (country) {
                                null -> tr("Stacja musi być w Polsce, Rumunii albo na Ukrainie.", "The station must be in Poland, Romania or Ukraine.")
                                Countries.Country.PL -> tr("Polska", "Poland")
                                Countries.Country.RO -> tr("Rumunia", "Romania")
                                Countries.Country.UA -> tr("Ukraina", "Ukraine")
                            },
                        )
                    }

                    Section(tr("Komórki", "Cells") + if (cells.isNotEmpty()) " (${cells.size})" else "") {
                        if (missingLive.isNotEmpty()) {
                            Surface(onClick = { cells.addAll(missingLive) }, shape = RoundedCornerShape(18.dp), color = colors.accent.copy(alpha = 0.14f)) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(40.dp).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(tr("Dodaj z mojej sieci", "Add from my network"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.accent)
                                        Text(missingLive.joinToString(" · ") { "${it.tech} ${it.band}" + (it.pci.takeIf(String::isNotEmpty)?.let { p -> " PCI $p" } ?: "") }, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                                    }
                                }
                            }
                        }
                        cells.forEachIndexed { i, cell -> CellEditor(i, cell) { cells.remove(cell) } }
                        OutlinedButton(onClick = { cells.add(EditCell("LTE", "b3")) }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Dodaj komórkę ręcznie", "Add a cell by hand"))
                        }
                        Hint(tr("Wymagane: pasmo, PCI i kanał (EARFCN); dla LTE także CID 1–255.", "Required: band, PCI and channel (EARFCN); for LTE also CID 1–255."))
                    }

                    Section(tr("Uwagi", "Notes")) {
                        Field(notes, { notes = it }, tr("Opis stacji (widoczny na mapie)", "Station description (shown on the map)"), singleLine = false)
                        Field(source, { source = it }, tr("Źródło danych dla moderatora (np. NetMonster, obserwacja)", "Data source for the moderator (e.g. NetMonster, on site)"), singleLine = false)
                    }
                    Spacer(Modifier.height(24.dp))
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CellEditor(index: Int, cell: EditCell, onDelete: () -> Unit) {
    val colors = Btmap.colors
    Surface(shape = RoundedCornerShape(20.dp), color = colors.cardRaised) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Komórka ${index + 1}", "Cell ${index + 1}"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, tr("Usuń komórkę", "Remove cell"), tint = colors.bad) }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                TECHS.forEachIndexed { i, t ->
                    SegmentedButton(
                        selected = cell.tech == t,
                        onClick = { if (cell.tech != t) { cell.tech = t; cell.band = BAND_OPTIONS.getValue(t).first().first } },
                        shape = SegmentedButtonDefaults.itemShape(i, TECHS.size),
                        icon = {},
                    ) { Text(t, style = MaterialTheme.typography.labelLarge) }
                }
            }
            val options = BAND_OPTIONS.getValue(cell.tech)
            Picker(tr("Pasmo", "Band"), options.firstOrNull { it.first == cell.band }?.second ?: cell.band, options.map { it.second }) { label ->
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
}

private fun String.digits() = filter(Char::isDigit).take(12)

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = Btmap.colors.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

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

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = Btmap.colors.muted)
}

/** The live cells' operator for a new station: the data SIM's network. */
internal fun preferredOperator(sims: List<SimState>): String? =
    (sims.firstOrNull { it.isDataSim } ?: sims.firstOrNull())?.operator?.btmapName
