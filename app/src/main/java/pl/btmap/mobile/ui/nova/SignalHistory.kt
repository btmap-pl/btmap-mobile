package pl.btmap.mobile.ui.nova

import androidx.compose.runtime.mutableStateMapOf
import pl.btmap.core.LiveState

/** Signal of every SIM's serving cell over the last minute, for the chart on the Live screen. */
object SignalHistory {
    const val WINDOW_MS = 60_000L

    /** Subscription → (time, dBm), oldest first. */
    private val samples = mutableStateMapOf<Int, List<Pair<Long, Int>>>()

    fun of(subscriptionId: Int): List<Pair<Long, Int>> = samples[subscriptionId].orEmpty()

    fun add(state: LiveState) {
        for (sim in state.snapshot.sims) {
            val at = sim.updatedAtMillis
            val old = samples[sim.subscriptionId].orEmpty()
            if (old.lastOrNull()?.first == at) continue
            val dbm = sim.primary?.signal?.mainDbm ?: continue
            samples[sim.subscriptionId] = old.filter { at - it.first in 1..WINDOW_MS + 5_000 } + (at to dbm)
        }
    }
}
