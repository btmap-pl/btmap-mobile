package pl.btmap.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pl.btmap.core.model.Cell
import pl.btmap.core.model.SimState
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.tools.SignalMeter
import pl.btmap.modem.qualcomm.FineSignal
import pl.btmap.modem.qualcomm.of
import kotlin.math.roundToInt

/** What the modem itself measured, by SIM slot; empty where Android's whole numbers are all there is. */
private val LocalFineSignals = compositionLocalOf<Map<Int, List<FineSignal>>> { emptyMap() }

/** Has the modem of a rooted Snapdragon measured for as long as this is on screen. */
@Composable
fun FineSignalEffect(slots: Set<Int>, settings: Settings) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (settings.fineRefreshMs <= 0 || !SignalMeter.offered || slots.isEmpty()) return
    LaunchedEffect(slots, settings.fineRefreshMs) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { SignalMeter.watch(context, slots, settings.fineRefreshMs) }
    }
}

/** Gives the figures below it their tenths; [paused] keeps those of the moment. */
@Composable
fun FineSignals(paused: Boolean, content: @Composable () -> Unit) {
    val live by SignalMeter.readings.collectAsStateWithLifecycle()
    val held = remember(paused) { if (paused) SignalMeter.readings.value else null }
    CompositionLocalProvider(LocalFineSignals provides (held ?: live), content = content)
}

@Composable
internal fun fineOf(sim: SimState, cell: Cell): FineSignal? = LocalFineSignals.current[sim.slotIndex]?.of(cell, sim.cells)

/** Power in whole dBm, for bars and colours: of the figure shown, which is the modem's own when there is one. */
internal fun wholeDbm(cell: Cell?, fine: FineSignal?): Int? = fine?.rsrp?.let { (it / 10.0).roundToInt() } ?: cell?.signal?.mainDbm

/** "-97.2" out of tenths, or the whole number when there are none. */
internal fun figure(whole: Int?, tenths: Int?): String? = if (tenths != null) "%.1f".format(tenths / 10.0) else whole?.toString()
