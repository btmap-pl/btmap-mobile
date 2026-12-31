package pl.btmap.mobile.tools

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.telephony.AccessNetworkConstants
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import pl.btmap.core.BtmapCore
import pl.btmap.core.model.CellRole
import pl.btmap.core.model.Rat
import pl.btmap.modem.qualcomm.CellLock
import pl.btmap.modem.qualcomm.LockCell
import pl.btmap.modem.qualcomm.LockWatch
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Locks a rooted Qualcomm phone to chosen 4G and 5G cells, with the modem's own commands for it
 * (`celllock.c`); nothing is written to the modem's files (EFS) or NV items.
 *
 * A wrong lock leaves the phone without service, so a new one is on trial ([LockWatch]): it comes off
 * by itself when no service returns, from here and, should BTMap be gone by then, from `celllock.sh`.
 */
class CellLockControl(private val context: Context, private val core: BtmapCore, private val scope: CoroutineScope, private val releaseWhenLost: () -> Boolean) {
    /** What came of the last action, for the page to say. */
    sealed interface Note {
        /** [used]: the phone is on one of the chosen cells. */
        data class Kept(val used: Boolean) : Note
        data object Unlocked : Note
        /** Taken off because the phone found no service with it. */
        data object NoService : Note
        /** Taken off later, when the service was lost. */
        data object ServiceLost : Note
        /** [locked]: it was the unlocking that failed. */
        data class Failed(val reason: CellLock.Result?, val locked: Boolean, val detail: String) : Note
    }

    data class Trial(val slot: Int, /** Of [SystemClock.elapsedRealtime]. */ val endsAt: Long)

    data class State(
        /** What the modem of each SIM is held to; a SIM is missing until it was read. */
        val locks: Map<Int, List<LockCell>> = emptyMap(),
        val busy: Boolean = false,
        val trial: Trial? = null,
        val note: Note? = null,
        /** Why the modem cannot be asked at all. */
        val unavailable: CellLock.Result? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** The cells put together for the next lock, by SIM; kept while other pages are open. */
    val chosen = MutableStateFlow<Map<Int, List<LockCell>>>(emptyMap())

    /** Whether this phone may have a modem the lock is for. */
    var offered = qualcomm()
        internal set

    /** Runs `celllock.sh` with these arguments as root; replaced when screens are looked at with a made-up modem. */
    internal var run: (List<String>) -> Pair<Int, String> = { args -> RootShell.exec("sh", script().path, *args.toTypedArray(), timeoutSeconds = 90) }
    internal var service: (Int) -> Pair<Boolean?, Boolean> = ::phoneService

    private val prefs = context.getSharedPreferences("cell_lock", Context.MODE_PRIVATE)
    private val trialFile = File(context.filesDir, "celllock.trial")
    private val program get() = File(context.applicationInfo.nativeLibraryDir, "libcelllock.so").path
    private val mutex = Mutex()
    private val watches = ConcurrentHashMap<Int, Job>()

    /** Goes on watching the locks set before BTMap was stopped; called once root is there. */
    fun resume() {
        for (slot in 0..1) {
            val sub = prefs.getInt("sub_$slot", -1)
            if (sub < 0 || watches[slot]?.isActive == true) continue
            val age = System.currentTimeMillis() - prefs.getLong("since_$slot", 0)
            val trial = trialFile.takeIf { it.exists() }?.readText() == prefs.getString("id_$slot", "")
            if (trial && age in 0 until LockWatch.GUARD_S * 1000L) {
                val since = SystemClock.elapsedRealtime() - age
                _state.update { it.copy(trial = Trial(slot, since + LockWatch.TRIAL_MS)) }
                watch(slot, sub, LockWatch(since))
            } else if (trial) forget(slot) // its time ran out, the script took it off
            else watch(slot, sub, LockWatch(0, passed = true))
        }
    }

    /** Asks the modem what it is held to; changes nothing. */
    suspend fun read(slot: Int) = working {
        val (code, out) = run(listOf("read", program, slot.toString()))
        if (!answered(slot, out)) _state.update { it.copy(unavailable = CellLock.result(code) ?: CellLock.Result.NO_MODEM) }
        else if (_state.value.locks[slot].isNullOrEmpty() && _state.value.trial?.slot != slot) forget(slot)
    }

    suspend fun lock(slot: Int, sub: Int, cells: List<LockCell>) {
        if (_state.value.trial != null || CellLock.problem(cells) != null) return
        working {
            val (lte, nr) = CellLock.arguments(cells)
            val id = UUID.randomUUID().toString()
            stopWatch(slot)
            // Remembered before the modem is asked: a lock nobody knows of must not come about.
            prefs.edit().putInt("sub_$slot", sub).putLong("since_$slot", System.currentTimeMillis()).putString("id_$slot", id).commit()
            trialFile.writeText(id)
            val (code, out) = run(listOf("lock", program, slot.toString(), lte, nr, trialFile.path, id, LockWatch.GUARD_S.toString()))
            val answered = answered(slot, out)
            if (code == 0 && answered) {
                val since = SystemClock.elapsedRealtime()
                _state.update { it.copy(trial = Trial(slot, since + LockWatch.TRIAL_MS), note = null) }
                watch(slot, sub, LockWatch(since))
            } else {
                if (answered && _state.value.locks[slot].isNullOrEmpty()) forget(slot)
                else watch(slot, sub, LockWatch(SystemClock.elapsedRealtime() - LockWatch.TRIAL_MS)) // half done or unknown: off with it
                fail(code, out, answered, locked = false)
            }
        }
    }

    suspend fun unlock(slot: Int) {
        working { if (release(slot)) _state.update { it.copy(note = Note.Unlocked) } }
    }

    fun dismissNote() = _state.update { it.copy(note = null) }

    /** Takes the lock off; false when the modem did not do it. Only within [working]; [watching]: called by the watch, which ends itself. */
    private fun release(slot: Int, watching: Boolean = false): Boolean {
        val (code, out) = run(listOf("unlock", program, slot.toString()))
        val answered = answered(slot, out)
        if (code != 0 || !answered) return false.also { fail(code, out, answered, locked = true) }
        if (watching) _state.update { it.copy(trial = null) } else stopWatch(slot)
        forget(slot)
        return true
    }

    private fun fail(code: Int, out: String, answered: Boolean, locked: Boolean) {
        // The shell ends with 1 as well when it could not run the program at all.
        val reason = CellLock.result(code)?.takeIf { answered || it != CellLock.Result.REFUSED && it != CellLock.Result.DONE }
        val detail = out.lineSequence().filter { it.isNotBlank() }.toList().takeLast(4).joinToString("\n").take(400)
        _state.update { it.copy(note = Note.Failed(reason, locked, detail)) }
    }

    /** Takes what the modem said last from [out]; false when it said nothing. */
    private fun answered(slot: Int, out: String): Boolean {
        val lock = CellLock.parse(out) ?: return false
        _state.update { it.copy(locks = it.locks + (slot to lock.cells), unavailable = null) }
        return true
    }

    private fun watch(slot: Int, sub: Int, watch: LockWatch) {
        watches.remove(slot)?.cancel()
        watches[slot] = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(if (watch.passed) 10_000 else 1_000)
                val (service, radioOff) = service(sub)
                when (watch.look(SystemClock.elapsedRealtime(), service, radioOff, releaseWhenLost())) {
                    LockWatch.Verdict.WAIT -> Unit
                    LockWatch.Verdict.KEEP -> {
                        trialFile.writeText("kept")
                        _state.update { it.copy(trial = null, note = Note.Kept(onLocked(slot, it.locks[slot].orEmpty()))) }
                    }
                    LockWatch.Verdict.UNLOCK -> {
                        val note = if (watch.passed) Note.ServiceLost else Note.NoService
                        // Not done yet: asked again until the modem lets go.
                        var done = false
                        working(keepNote = true) { done = release(slot, watching = true); if (done) _state.update { it.copy(note = note) } }
                        if (done) return@launch
                        delay(15_000)
                    }
                }
            }
        }
    }

    private fun stopWatch(slot: Int) {
        watches.remove(slot)?.cancel()
        _state.update { if (it.trial?.slot == slot) it.copy(trial = null) else it }
    }

    private fun forget(slot: Int) {
        prefs.edit().remove("sub_$slot").remove("since_$slot").remove("id_$slot").apply()
    }

    private suspend fun working(keepNote: Boolean = false, action: () -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            _state.update { it.copy(busy = true, note = if (keepNote) it.note else null) }
            try { action() } finally { _state.update { it.copy(busy = false) } }
        }
    }

    private fun onLocked(slot: Int, cells: List<LockCell>): Boolean {
        val sim = core.state.value.snapshot.sims.firstOrNull { it.slotIndex == slot } ?: return false
        return sim.cells.any { c ->
            (c.role == CellRole.PRIMARY || c.role == CellRole.SECONDARY && c.rat == Rat.NR) &&
                cells.any { it.rat == c.rat && it.channel == c.identity.channel && (it.pci == null || it.pci == c.identity.physicalId) }
        }
    }

    /** Whether the SIM has service from a mobile network (Wi-Fi calling does not count), and whether the radio is off. */
    @SuppressLint("MissingPermission")
    private fun phoneService(sub: Int): Pair<Boolean?, Boolean> = runCatching {
        val state = context.getSystemService(TelephonyManager::class.java).createForSubscriptionId(sub).serviceState ?: return null to false
        val mobile = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            state.networkRegistrationInfoList.filter { it.transportType == AccessNetworkConstants.TRANSPORT_TYPE_WWAN }
        } else emptyList()
        @Suppress("DEPRECATION")
        val service = if (mobile.isEmpty()) state.state == ServiceState.STATE_IN_SERVICE else mobile.any { it.isRegistered }
        service to (state.state == ServiceState.STATE_POWER_OFF)
    }.getOrDefault(null to false)

    /** The script as it is in this version of BTMap. */
    private fun script(): File = File(context.filesDir, "celllock.sh").also { file ->
        file.writeBytes(context.assets.open("celllock.sh").use { it.readBytes() })
    }

    private fun qualcomm(): Boolean {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else ""
        return listOf("qti", "qualcomm").any { soc.contains(it, ignoreCase = true) } || Build.HARDWARE.equals("qcom", ignoreCase = true)
    }
}
