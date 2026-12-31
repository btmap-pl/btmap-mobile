package pl.btmap.mobile.tools

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import pl.btmap.modem.qualcomm.CellLock
import pl.btmap.modem.qualcomm.FineSignal
import pl.btmap.modem.qualcomm.FineSignalReader
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Signal to a tenth of a decibel several times a second, on rooted phones with a Qualcomm modem. While
 * the Live screen is open `cellmeter.c` asks the modem for it; that program only reads.
 */
object SignalMeter {
    private val _readings = MutableStateFlow<Map<Int, List<FineSignal>>>(emptyMap())
    /** The cells of each SIM slot as measured a moment ago; a slot without news is missing. */
    val readings: StateFlow<Map<Int, List<FineSignal>>> = _readings.asStateFlow()

    private val _problem = MutableStateFlow<CellLock.Result?>(null)
    /** Why the modem gave nothing the last time it was asked; null when it did. */
    val problem: StateFlow<CellLock.Result?> = _problem.asStateFlow()

    /** The slots the modem has told about since the app started. */
    private val heard: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    /** Whether this phone may have such a modem; it answers only with root. */
    internal var offered = qualcommPhone()

    /** Starts the program for a SIM slot; replaced when screens are looked at with a made-up modem. */
    internal var start: (Context, Int, Long) -> Process? = { context, slot, periodMs ->
        RootShell.stream(File(context.applicationInfo.nativeLibraryDir, "libcellmeter.so").path, slot.toString(), periodMs.toString())
    }

    /** Reads until cancelled. */
    suspend fun watch(context: Context, slots: Set<Int>, periodMs: Long) = coroutineScope {
        for (slot in slots) launch { follow(context.applicationContext, slot, periodMs) }
    }

    private suspend fun follow(context: Context, slot: Int, periodMs: Long) {
        try {
            while (currentCoroutineContext().isActive) {
                val code = read(context, slot, periodMs)
                _readings.update { it - slot }
                val result = CellLock.result(code)
                Log.i(TAG, "SIM slot $slot ended with $code")
                _problem.value = result?.takeIf { it != CellLock.Result.DONE } ?: CellLock.Result.NO_ANSWER
                // One that was busy or restarted may answer later. One that never did is left alone until Live is
                // opened again: root managers show a message for every command.
                if (result == CellLock.Result.REFUSED || slot !in heard) return
                delay(RETRY_MS)
            }
        } finally {
            _readings.update { it - slot }
        }
    }

    /** Runs the program until it ends; returns its exit code. */
    private suspend fun read(context: Context, slot: Int, periodMs: Long): Int = coroutineScope {
        val running = AtomicReference<Process?>()
        val last = AtomicLong(SystemClock.elapsedRealtime())
        val lines = async(Dispatchers.IO) {
            val process = start(context, slot, periodMs) ?: return@async CellLock.Result.NO_MODEM.code
            running.set(process)
            try {
                // Cancelled while it was starting: nobody else would end it.
                ensureActive()
                val reader = FineSignalReader()
                process.inputStream.bufferedReader().forEachLine { line ->
                    val cells = reader.line(line) ?: return@forEachLine
                    last.set(SystemClock.elapsedRealtime())
                    if (cells.isNotEmpty()) { _problem.value = null; heard += slot }
                    if (isActive) _readings.update { it + (slot to cells) }
                }
                process.waitFor()
            } catch (e: IOException) {
                CellLock.Result.NO_ANSWER.code
            } finally {
                process.destroy()
            }
        }
        val stale = launch {
            while (true) {
                delay(1_000)
                // Figures that no longer change would pass for a steady signal.
                if (SystemClock.elapsedRealtime() - last.get() > STALE_MS + periodMs) _readings.update { it - slot }
            }
        }
        try {
            lines.await()
        } finally {
            stale.cancel()
            running.get()?.destroy() // ends the reading above, which cannot be interrupted
        }
    }

    private const val TAG = "SignalMeter"
    private const val RETRY_MS = 15_000L
    private const val STALE_MS = 2_500L
}

/** Whether this phone may have a Qualcomm modem. */
internal fun qualcommPhone(): Boolean {
    val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else ""
    return listOf("qti", "qualcomm").any { soc.contains(it, ignoreCase = true) } || Build.HARDWARE.equals("qcom", ignoreCase = true)
}
