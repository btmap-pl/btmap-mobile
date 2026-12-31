package pl.btmap.mobile.ui

import android.os.SystemClock
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.btmap.core.model.Cell
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.core.radio.Bands
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.tools.CellLockControl
import pl.btmap.mobile.tools.CellLockControl.Note
import pl.btmap.mobile.ui.nova.NovaIcons
import pl.btmap.mobile.ui.nova.networkName
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.modem.qualcomm.CellLock
import pl.btmap.modem.qualcomm.LockCell
import pl.btmap.modem.qualcomm.LockProblem

@Composable
internal fun cellLockOffered(): Boolean = (LocalContext.current.applicationContext as BtmapApp).cellLock.offered

@Composable
internal fun cellLockSummary(): String {
    val app = LocalContext.current.applicationContext as BtmapApp
    val root by app.shizuku.rootActive.collectAsStateWithLifecycle()
    val state by app.cellLock.state.collectAsStateWithLifecycle()
    val count = state.locks.values.sumOf { it.size }
    return when {
        !root -> tr("Wymaga roota", "Requires root")
        count > 0 -> tr("Zablokowane: $count ${cellsWord(count)}", "Locked to $count ${cellsWord(count)}", "Заблоковано: $count ${cellsWord(count)}")
        else -> tr("4G i 5G, na własne ryzyko", "4G and 5G, at your own risk")
    }
}

/** Locking a rooted Qualcomm phone to chosen cells: the risks first, then the cells. */
@Composable
internal fun CellLockPage(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, scroll: ScrollState, onOpenTools: () -> Unit) {
    val app = LocalContext.current.applicationContext as BtmapApp
    val root by app.shizuku.rootActive.collectAsStateWithLifecycle()
    if (!root) {
        Card {
            Heading(tr("Wymaga roota", "Requires root"))
            Hint(tr("Blokada komórek działa tylko na zrootowanych telefonach ze Snapdragonem. Shizuku nie wystarczy.", "Cell locking works only on rooted phones with a Snapdragon. Shizuku is not enough."))
            Spacer(Modifier.height(14.dp))
            WideButton(tr("Przejdź do Narzędzi", "Go to Tools"), primary = true, onClick = onOpenTools)
        }
        return
    }
    if (!settings.cellLockAccepted) {
        Risks { onChange { it.copy(cellLockAccepted = true) } }
        return
    }
    val control = app.cellLock
    val live by app.core.state.collectAsStateWithLifecycle()
    Locking(control, live.snapshot.sims, settings, onChange, scroll)
}

@Composable
private fun Risks(onAccept: () -> Unit) = Card {
    Heading(tr("Najpierw przeczytaj", "Read this first"))
    val points = listOf(
        tr("Telefon będzie używał tylko wybranych komórek. Gdy się od nich oddalisz, możesz stracić zasięg: internet, połączenia, SMS-y, a nawet numer alarmowy 112.", "The phone will use only the cells you choose. When you move away from them you can lose service: internet, calls, texts, even the emergency number."),
        tr("Blokada może zostać po restarcie telefonu i po odinstalowaniu BTMap. Odblokuj komórki, zanim usuniesz aplikację.", "The lock may stay after a restart and after BTMap is uninstalled. Unlock the cells before you remove the app."),
        tr("BTMap używa poleceń modemu do blokowania komórek i nie zapisuje nic w pamięci EFS ani NV. Modem może jednak zareagować inaczej, niż powinien.", "BTMap uses the modem's own commands for locking cells and writes nothing to its EFS or NV storage. Still, a modem may react differently than it should."),
        tr("To nowa, testowa funkcja. Na Twoim modelu mogła jeszcze nie być sprawdzona.", "This is a new, experimental feature. It may not have been tried on your model yet."),
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (p in points) Row {
            Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(Btmap.colors.poor))
            Spacer(Modifier.width(12.dp))
            Text(p, style = MaterialTheme.typography.bodyMedium)
        }
    }
    Spacer(Modifier.height(16.dp))
    Text(tr("Gdy coś pójdzie nie tak", "If something goes wrong"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Hint(
        tr("Jeśli po zablokowaniu telefon przez minutę nie znajdzie zasięgu, blokada sama się zdejmie. Możesz też dotknąć „Odblokuj” albo uruchomić telefon ponownie. Gdy to nie pomoże, zresetuj ustawienia sieci w Androidzie.", "If the phone finds no service for a minute after locking, the lock comes off by itself. You can also tap “Unlock” or restart the phone. If that does not help, reset the network settings in Android."),
    )
    Spacer(Modifier.height(18.dp))
    WideButton(tr("Rozumiem, na własne ryzyko", "I understand, at my own risk"), primary = true, onClick = onAccept)
}

@Composable
private fun Locking(control: CellLockControl, sims: List<SimState>, settings: Settings, onChange: ((Settings) -> Settings) -> Unit, scroll: ScrollState) {
    val scope = rememberCoroutineScope()
    val state by control.state.collectAsStateWithLifecycle()
    val chosenBySim by control.chosen.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf<Int?>(null) }
    val slot = picked ?: sims.firstOrNull { it.isDataSim }?.slotIndex ?: 0
    val sim = sims.firstOrNull { it.slotIndex == slot }
    val chosen = chosenBySim[slot].orEmpty()
    fun choose(cells: List<LockCell>) { control.chosen.value += slot to cells.distinct() }
    var confirm by remember { mutableStateOf(false) }

    LaunchedEffect(slot) { control.read(slot) }

    if (state.unavailable != null) {
        Card {
            Heading(tr("Modem nie odpowiada", "The modem does not answer"))
            Hint(reasonText(state.unavailable))
            Spacer(Modifier.height(14.dp))
            WideButton(tr("Spróbuj ponownie", "Try again")) { scope.launch { control.read(slot) } }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (sims.size > 1) Segmented(sims.map { it.slotIndex to it.networkName }, slot) { picked = it }
        // The button that locks is at the bottom, what comes of it at the top.
        LaunchedEffect(state.trial, state.note) { if (state.trial != null || state.note != null) scroll.animateScrollTo(0) }
        state.note?.let { NoteCard(it) { control.dismissNote() } }
        Status(state, slot) { scope.launch { control.unlock(slot) } }

        Card {
            Label(tr("Komórki w zasięgu", "Cells in range"))
            val seen = sim?.cells.orEmpty().mapNotNull { c -> c.lockCell()?.let { it to c } }.distinctBy { it.first }
            if (seen.isEmpty()) Hint(tr("Telefon nie podaje teraz komórek 4G ani 5G z numerem kanału i PCI. Możesz wpisać je ręcznie.", "The phone names no 4G or 5G cells with their channel and PCI now. You can enter them by hand."))
            else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((cell, c) in seen) CellRow(cell, c, cell in chosen) { choose(if (cell in chosen) chosen - cell else chosen + cell) }
            }
        }
        val others = chosen.filter { c -> sim?.cells.orEmpty().none { it.lockCell() == c } }
        if (others.isNotEmpty()) Card {
            Label(tr("Dodane ręcznie lub poza zasięgiem", "Added by hand or out of range"))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { for (c in others) CellRow(c, null, true) { choose(chosen - c) } }
        }
        ByHand { choose(chosen + it) }

        Card {
            val problem = CellLock.problem(chosen)
            val ready = problem == null && !state.busy && state.trial == null && sim != null
            if (problem != null) Hint(problemText(problem))
            else {
                WideButton(tr("Zablokuj zaznaczone (${chosen.size})", "Lock the ticked ones (${chosen.size})", "Заблокувати позначені (${chosen.size})"), primary = ready) { if (ready) confirm = true }
                Spacer(Modifier.height(10.dp))
                Hint(tr("Na własne ryzyko: z blokadą telefon może stracić zasięg, także dla numeru 112.", "At your own risk: with a lock the phone can lose service, also for emergency calls."))
            }
        }
        Card {
            ToggleRow(
                tr("Odblokuj, gdy zniknie zasięg", "Unlock when service is lost"),
                tr("Po minucie bez zasięgu, dopóki BTMap działa", "After a minute without service, while BTMap is running"),
                settings.cellLockRelease,
            ) { on -> onChange { it.copy(cellLockRelease = on) } }
        }
        Hint(tr("Komórek 2G i 3G nie da się tak zablokować: modem nie ma do tego znanego polecenia.", "2G and 3G cells cannot be locked this way: the modem has no known command for it."))
        Spacer(Modifier.height(8.dp))
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(tr("Zablokować zaznaczone (${chosen.size})?", "Lock the ticked ones (${chosen.size})?", "Заблокувати позначені (${chosen.size})?")) },
        text = { Text(tr("Telefon będzie używał tylko ich i możesz stracić zasięg, także dla numeru alarmowego 112. Jeśli zasięg nie wróci przez minutę, blokada sama się zdejmie. Robisz to na własne ryzyko.", "The phone will use only these and you can lose service, also for emergency calls. If service does not return within a minute, the lock comes off by itself. You do this at your own risk.")) },
        confirmButton = { TextButton(onClick = { confirm = false; sim?.let { s -> scope.launch { control.lock(slot, s.subscriptionId, chosen) } } }) { Text(tr("Zablokuj", "Lock"), color = Btmap.colors.bad) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(tr("Anuluj", "Cancel")) } },
        containerColor = Btmap.colors.card,
    )
}

/** What the modem is held to now, and the way out of it. */
@Composable
private fun Status(state: CellLockControl.State, slot: Int, onUnlock: () -> Unit) = Card {
    val cells = state.locks[slot]
    val trial = state.trial?.takeIf { it.slot == slot }
    Heading(
        when {
            state.busy -> tr("Pytam modem…", "Asking the modem…")
            trial != null -> tr("Sprawdzam zasięg", "Checking the service")
            cells.isNullOrEmpty() -> tr("Brak blokady", "No lock")
            else -> tr("Zablokowane: ${cells.size} ${cellsWord(cells.size)}", "Locked to ${cells.size} ${cellsWord(cells.size)}", "Заблоковано: ${cells.size} ${cellsWord(cells.size)}")
        },
    )
    if (trial != null) {
        val left by produceState(0L, trial) { while (true) { value = ((trial.endsAt - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0); delay(500) } }
        Hint(tr("Jeśli zasięg nie wróci, blokada zdejmie się za $left s.", "If service does not return, the lock comes off in $left s.", "Якщо зв’язок не повернеться, блокування зніметься за $left с."))
    } else if (cells.isNullOrEmpty()) Hint(tr("Modem sam wybiera komórki.", "The modem picks cells itself."))
    if (!cells.isNullOrEmpty()) {
        Spacer(Modifier.height(6.dp))
        for (c in cells) Text(cellText(c), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        WideButton(tr("Odblokuj", "Unlock"), primary = true) { if (!state.busy) onUnlock() }
    }
}

@Composable
private fun NoteCard(note: Note, onClose: () -> Unit) {
    val good = note is Note.Kept && note.used || note is Note.Unlocked
    val tint = if (good) Btmap.colors.good else Btmap.colors.poor
    val (title, text) = when (note) {
        is Note.Kept -> if (note.used) tr("Blokada działa", "The lock works") to tr("Telefon jest na jednej z wybranych komórek.", "The phone is on one of the chosen cells.")
        else tr("Jest zasięg, ale z innej komórki", "There is service, but from another cell") to tr("Modem przyjął blokadę, a telefon nie używa teraz wybranych komórek. Mogą być za daleko albo telefon przeszedł na inną sieć, na przykład 3G.", "The modem took the lock, but the phone does not use the chosen cells now. They may be too far away, or the phone moved to another network, such as 3G.")
        Note.Unlocked -> tr("Odblokowano", "Unlocked") to tr("Modem znów sam wybiera komórki.", "The modem picks cells itself again.")
        Note.NoService -> tr("Zdjęto blokadę", "The lock was taken off") to tr("Z wybranymi komórkami telefon przez minutę nie znalazł zasięgu.", "With the chosen cells the phone found no service for a minute.")
        Note.ServiceLost -> tr("Zdjęto blokadę", "The lock was taken off") to tr("Telefon stracił zasięg na minutę.", "The phone lost service for a minute.")
        is Note.Failed -> (if (note.locked) tr("Nie udało się odblokować", "Could not unlock") else tr("Nie udało się zablokować", "Could not lock")) to
            reasonText(note.reason, note.locked) + if (note.locked) " " + tr("Spróbuj jeszcze raz albo uruchom telefon ponownie.", "Try again or restart the phone.") else ""
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Btmap.colors.card).padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Box(Modifier.padding(top = 7.dp).size(9.dp).clip(CircleShape).background(tint))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Hint(text)
            if (note is Note.Failed && note.detail.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(note.detail, style = MaterialTheme.typography.labelSmall, color = Btmap.colors.faint) }
        }
        val close = tr("Zamknij", "Close")
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClose).semantics { contentDescription = close; role = Role.Button }, contentAlignment = Alignment.Center) {
            Icon(NovaIcons.X, null, Modifier.size(18.dp), tint = Btmap.colors.muted)
        }
    }
}

/** One cell to tick; [heard]: with its signal when the phone hears it now. */
@Composable
private fun CellRow(cell: LockCell, heard: Cell?, on: Boolean, onClick: () -> Unit) {
    val colors = Btmap.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.cardRaised)
            .border(2.dp, if (on) colors.accent else Color.Transparent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).semantics { role = Role.Checkbox; selected = on }.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)).background(if (on) colors.accent else colors.meterTrack), contentAlignment = Alignment.Center) {
            if (on) Text("✓", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = onAccent())
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(bandName(cell), cell.pci?.let { "PCI $it" } ?: tr("każde PCI", "any PCI")).joinToString(" · "), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(channelName(cell), style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        heard?.let { c ->
            Column(horizontalAlignment = Alignment.End) {
                c.signal.mainDbm?.let { Text("$it dBm".replace('-', '−'), style = MaterialTheme.typography.titleSmall) }
                if (c.isServing) Text(tr("używana", "in use"), style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
        }
    }
}

/** A channel with one or more PCIs typed in. */
@Composable
private fun ByHand(onAdd: (List<LockCell>) -> Unit) = Card {
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        WideButton(tr("Wpisz komórkę ręcznie", "Enter a cell by hand")) { open = true }
        return@Card
    }
    var nr by rememberSaveable { mutableStateOf(false) }
    var channel by rememberSaveable { mutableStateOf("") }
    var pcis by rememberSaveable { mutableStateOf("") }
    var band by rememberSaveable { mutableStateOf("") }
    var scs by rememberSaveable { mutableStateOf<Int?>(null) }
    val number = channel.toIntOrNull()
    val bandNumber = if (nr) band.toIntOrNull() ?: Bands.nr(number)?.number else Bands.lte(number)?.number
    val spacing = scs ?: CellLock.usualScs(bandNumber)
    val list = pcis.split(',', ' ', ';', '.').filter { it.isNotBlank() }.map { it.toIntOrNull() }
    val cells = if (number == null || null in list) emptyList()
    else if (nr) list.ifEmpty { listOf(null) }.map { LockCell(Rat.NR, number, it, bandNumber.takeIf { _ -> it != null }, spacing) }
    else list.map { LockCell(Rat.LTE, number, it, bandNumber) }
    val problem = CellLock.problem(cells)

    Label(tr("Wpisz komórkę ręcznie", "Enter a cell by hand"))
    Segmented(listOf(false to "4G", true to "5G"), nr) { nr = it }
    Spacer(Modifier.height(10.dp))
    Number(channel, { channel = it.filter(Char::isDigit).take(7) }, if (nr) "NR-ARFCN" else "EARFCN")
    Spacer(Modifier.height(8.dp))
    Number(pcis, { pcis = it.filter { c -> c.isDigit() || c in ",; ." }.take(300) }, tr("PCI, kilka po przecinku", "PCI, several with commas"))
    if (nr) {
        Spacer(Modifier.height(8.dp))
        Number(band, { band = it.filter(Char::isDigit).take(3) }, bandNumber?.takeIf { band.isEmpty() }?.let { tr("Pasmo (n$it)", "Band (n$it)", "Діапазон (n$it)") } ?: tr("Pasmo", "Band"))
        Spacer(Modifier.height(10.dp))
        Segmented(listOf(15 to "15 kHz", 30 to "30 kHz"), spacing) { scs = it }
        Spacer(Modifier.height(8.dp))
        Hint(tr("Odstęp nośnych: zwykle 15 kHz w pasmach FDD (n1, n28), a 30 kHz w TDD (n78). Bez PCI blokowany jest cały kanał.", "Carrier spacing: usually 15 kHz in FDD bands (n1, n28) and 30 kHz in TDD (n78). Without a PCI the whole channel is locked."))
    }
    Spacer(Modifier.height(12.dp))
    if (channel.isNotEmpty() && problem != null && problem != LockProblem.EMPTY) { Hint(problemText(problem)); Spacer(Modifier.height(10.dp)) }
    WideButton(tr("Dodaj do listy", "Add to the list"), primary = problem == null) { if (problem == null) { onAdd(cells); channel = ""; pcis = ""; band = ""; scs = null; open = false } }
}

@Composable
private fun Number(value: String, onValue: (String) -> Unit, label: String) = OutlinedTextField(
    value, onValue, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Btmap.colors.divider),
)

/** Readable on the accent, which is light in dark themes. */
@Composable
private fun onAccent() = if (Btmap.colors.accent.luminance() > 0.4f) Color.Black else Color.White

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
}

/** Only from numbers the phone reports: neither channel nor PCI is ever worked out. */
private fun Cell.lockCell(): LockCell? {
    val channel = identity.channel ?: return null
    val pci = identity.physicalId ?: return null
    val band = identity.band?.number
    val cell = when (rat) {
        Rat.LTE -> LockCell(Rat.LTE, channel, pci, band)
        Rat.NR -> LockCell(Rat.NR, channel, pci, band, CellLock.usualScs(band))
        else -> return null
    }
    return cell.takeIf { CellLock.problem(listOf(it)) == null }
}

private fun bandName(cell: LockCell): String? = if (cell.rat == Rat.NR) cell.band?.let { "n$it" } ?: "5G" else (cell.band ?: Bands.lte(cell.channel)?.number)?.let { "B$it" } ?: "4G"

private fun channelName(cell: LockCell) = if (cell.rat == Rat.NR) "NR-ARFCN ${cell.channel}, ${cell.scsKhz} kHz" else "EARFCN ${cell.channel}"

private fun cellText(cell: LockCell) = listOfNotNull(bandName(cell), cell.pci?.let { "PCI $it" }, channelName(cell)).joinToString(" · ")

private fun problemText(problem: LockProblem): String = when (problem) {
    LockProblem.EMPTY -> tr("Zaznacz komórki, których telefon ma używać.", "Tick the cells the phone should use.")
    LockProblem.LTE_NEEDS_PCI -> tr("W 4G trzeba podać PCI. Możesz wpisać kilka po przecinku.", "4G needs a PCI. You can enter several with commas.")
    LockProblem.WRONG_NUMBER -> tr("Taki numer kanału lub PCI nie istnieje.", "There is no such channel number or PCI.")
    LockProblem.NR_NEEDS_BAND -> tr("Wpisz numer pasma 5G.", "Enter the number of the 5G band.")
    LockProblem.NR_MIXED -> tr("W 5G wybierz albo całe kanały, albo komórki z PCI, nie jedno i drugie.", "In 5G choose either whole channels or cells with a PCI, not both.")
    LockProblem.TOO_MANY -> tr("Za dużo komórek: najwyżej 60 w 4G i 8 na kanał w 5G.", "Too many cells: at most 60 in 4G and 8 on each 5G channel.")
}

private fun reasonText(reason: CellLock.Result?, unlocking: Boolean = false): String = when (reason) {
    CellLock.Result.REFUSED -> if (unlocking) tr("Modem odrzucił polecenie.", "The modem refused.")
    else tr("Modem odrzucił blokadę i jej nie założył. Starsze modemy przyjmują mniej komórek naraz.", "The modem refused the lock and did not set it. Older modems take fewer cells at once.")
    CellLock.Result.LTE_IN_USE -> tr("Ten modem zmienia blokadę tylko w trybie samolotowym. Włącz go i spróbuj ponownie.", "This modem changes the lock only in airplane mode. Turn it on and try again.")
    CellLock.Result.NO_MODEM -> tr("Ten telefon nie udostępnia połączenia z modemem, którego potrzebuje blokada.", "This phone does not offer the connection to the modem that the lock needs.")
    CellLock.Result.NO_ANSWER -> tr("Modem nie odpowiedział na czas.", "The modem did not answer in time.")
    else -> tr("Nie udało się uruchomić polecenia przez root.", "The command could not be run with root.")
}
