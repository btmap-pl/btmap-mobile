package pl.btmap.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pl.btmap.core.BtmapCore
import pl.btmap.modem.LinkReading
import pl.btmap.core.model.Carrier
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.tools.DiagLive
import pl.btmap.mobile.tools.ModemMeter
import pl.btmap.mobile.tools.ShizukuBridge

/** How this phone lets MIMO and modulation be read; null when it does not (yet). */
enum class MimoSource { MEDIATEK, QUALCOMM }

@Composable
fun mimoSource(shizukuEnabled: Boolean): MimoSource? {
    val context = LocalContext.current
    val shizuku = (context.applicationContext as BtmapApp).shizuku
    val root by shizuku.rootActive.collectAsStateWithLifecycle()
    val status by shizuku.status.collectAsStateWithLifecycle()
    val mediatek = remember { ModemMeter.isSupported(context) }
    return when {
        mediatek -> MimoSource.MEDIATEK.takeIf { root || (shizukuEnabled && status == ShizukuBridge.Status.READY) }
        root -> MimoSource.QUALCOMM
        else -> null
    }
}

/** True while [MimoEffect] is on screen: this phone can tell, so the rows have their place. */
private val mimoWatched = mutableStateOf(false)

/** Keeps [ModemMeter.readings] up to date for as long as it is on screen. */
@Composable
fun MimoEffect(source: MimoSource, core: BtmapCore) {
    DisposableEffect(Unit) {
        mimoWatched.value = true
        onDispose { mimoWatched.value = false }
    }
    val app = LocalContext.current.applicationContext as BtmapApp
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun connection(): ModemMeter.Connection? = core.state.value.let { s ->
        s.snapshot.sims.firstOrNull { it.isDataSim }?.let { sim -> s.carriersOf(sim).takeIf { it.isNotEmpty() }?.let { ModemMeter.Connection(sim.slotIndex, it) } }
    }
    LaunchedEffect(source) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            when (source) {
                MimoSource.MEDIATEK -> ModemMeter.keepMeasuring(app, app.shizuku, ::connection)
                MimoSource.QUALCOMM -> {
                    DiagLive.start()
                    try {
                        DiagLive.state.collect { state ->
                            if (state !is DiagLive.State.Running) return@collect
                            val now = System.currentTimeMillis()
                            val carriers = connection()?.carriers.orEmpty()
                            ModemMeter.publish(
                                listOfNotNull(
                                    state.lte?.let { LinkReading.of(it, Rat.LTE, carriers, now) },
                                    state.nr?.let { LinkReading.of(it, Rat.NR, carriers, now) },
                                ),
                            )
                        }
                    } finally {
                        DiagLive.stop()
                    }
                }
            }
        }
    }
}

/** Label and value rows with what the carrier uses now; a hint while its first measurement runs. */
@Composable
fun mimoRows(sim: SimState?, carrier: Carrier?): List<Pair<String, String?>> {
    if (carrier == null || sim?.isDataSim != true) return emptyList()
    val readings by ModemMeter.readings.collectAsStateWithLifecycle()
    val measuring by ModemMeter.measuring.collectAsStateWithLifecycle()
    // A new state comes with every cell refresh, so the age is checked again then.
    val reading = readings.firstOrNull { it.isFor(carrier, System.currentTimeMillis()) }
    // The first rows stay in place between measurements, so the figures around them do not jump.
    if (reading == null && !(carrier.isPrimary && mimoWatched.value)) return emptyList()
    val missing = if (measuring) tr("mierzę…", "measuring…") else "—"
    return listOf(
        "MIMO" to (reading?.mimoLabel ?: missing),
        tr("Modulacja", "Modulation") to (reading?.modulationLabel ?: missing),
        "MCS" to (reading?.mcs?.toString() ?: missing),
        tr("Błędy odbioru", "Reception errors") to reading?.errorsLabel,
        tr("Mod. wysyłania", "Uplink mod.") to reading?.uplinkLabel,
    ).filter { it.second != null }
}
