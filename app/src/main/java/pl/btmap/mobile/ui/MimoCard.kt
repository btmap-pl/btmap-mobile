package pl.btmap.mobile.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import pl.btmap.core.diag.MimoCarrier
import pl.btmap.core.model.Rat
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.i18n.plural
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.tools.MimoMeter
import pl.btmap.mobile.ui.theme.Btmap
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Outlives the card: leaving the screen must not cut a measurement short. */
private val measuring = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * MIMO on MediaTek phones, measured on request from the modem's own recording ([MimoMeter]): the
 * layers and modulation of each carrier.
 */
@Composable
fun MimoCard(modifier: Modifier = Modifier) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val app = context.applicationContext as BtmapApp
    val state by MimoMeter.state.collectAsStateWithLifecycle()
    val running = state is MimoMeter.State.Running
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.cardBorder, shape)
            .animateContentSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("MIMO · POBIERANIE", "MIMO · DOWNLINK"), style = MaterialTheme.typography.labelMedium, color = colors.muted, modifier = Modifier.weight(1f))
            if (running) PulseDot(colors.good, active = true)
            Text(
                when (val s = state) {
                    MimoMeter.State.Idle, is MimoMeter.State.Failed -> ""
                    is MimoMeter.State.Running -> when (s.step) {
                        MimoMeter.Step.STARTING -> tr("włączam zapis…", "starting…")
                        MimoMeter.Step.RECORDING -> tr("mierzę…", "measuring…")
                        MimoMeter.Step.READING -> tr("odczytuję…", "reading…")
                    }
                    is MimoMeter.State.Done -> tr("pomiar", "measured") + " " + DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(s.at))
                },
                style = MaterialTheme.typography.labelSmall, color = colors.faint,
            )
        }
        when (val s = state) {
            is MimoMeter.State.Done -> s.carriers.forEach { (mimo, band) ->
                Spacer(Modifier.height(12.dp))
                CarrierMimo(mimo, band?.label)
            }
            is MimoMeter.State.Failed -> {
                Spacer(Modifier.height(8.dp))
                Text(
                    when (s.reason) {
                        MimoMeter.Failure.LOGGER_BUSY -> tr("Telefon już nagrywa dziennik modemu. Zatrzymaj go i spróbuj ponownie.", "The phone is already recording a modem log. Stop it and try again.")
                        MimoMeter.Failure.NO_RECORDING -> tr("Rejestrator modemu nie odpowiedział.", "The modem recorder did not respond.")
                        MimoMeter.Failure.NO_DATA -> tr("Za mało danych, żeby pewnie podać MIMO. Włącz dane komórkowe i spróbuj ponownie.", "Not enough data to tell MIMO for sure. Turn on mobile data and try again.")
                    },
                    style = MaterialTheme.typography.bodyMedium, color = colors.poor,
                )
            }
            else -> Unit
        }
        if (state !is MimoMeter.State.Done) {
            Spacer(Modifier.height(8.dp))
            Text(
                tr(
                    "Odczyt warstw prosto z modemu. Trwa ok. 10 sekund i pobiera do 12 MB danych komórkowych; zapis z modemu jest od razu usuwany.",
                    "Reads the layers straight from the modem. Takes about 10 seconds and downloads up to 12 MB of mobile data; the modem recording is deleted right away.",
                ),
                style = MaterialTheme.typography.bodySmall, color = colors.muted,
            )
        }
        Spacer(Modifier.height(12.dp))
        ActionButton(
            if (state is MimoMeter.State.Done) tr("Zmierz ponownie", "Measure again") else tr("Zmierz MIMO", "Measure MIMO"),
            enabled = !running, primary = true,
        ) {
            measuring.launch {
                MimoMeter.measure(app, app.shizuku) {
                    val live = app.core.state.value
                    live.snapshot.sims.firstOrNull { it.isDataSim }?.let(live::carriersOf).orEmpty()
                }
            }
        }
    }
}

@Composable
private fun CarrierMimo(mimo: MimoCarrier, band: String?) {
    val colors = Btmap.colors
    val name = when {
        mimo.rat != Rat.LTE -> "5G"
        mimo.index == 0 -> "LTE · PCell"
        else -> "LTE · SCell" + if (band == null) " ${mimo.index}" else ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(listOfNotNull(name, band).joinToString(" · "), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                mimo.modulation.entries.joinToString("  ") { (bits, share) -> "${modulationName(bits)} ${percent(share)}" },
                style = MaterialTheme.typography.labelSmall, color = colors.muted,
            )
        }
        Text(layersText(mimo.layersMain), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(6.dp))
    val tint = listOf(colors.poor, colors.fair, colors.good, colors.good)
    Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.meterTrack)) {
        mimo.layers.forEach { (n, share) -> if (share > 0) Box(Modifier.weight(share.toFloat()).fillMaxHeight().background(tint[n - 1])) }
    }
    Spacer(Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        mimo.layers.forEach { (n, share) ->
            Text("${layersText(n)}: ${percent(share)}", style = MaterialTheme.typography.labelSmall, color = tint[n - 1])
        }
    }
}

private fun layersText(n: Int) = "$n " + plural(n, "warstwa", "warstwy", "warstw", "layer", "layers")

private fun modulationName(bits: Int) = when (bits) { 2 -> "QPSK"; 4 -> "16QAM"; 6 -> "64QAM"; else -> "256QAM" }

/** Never "0%" for something that did occur. */
private fun percent(share: Double) = if (share < 0.01) "<1%" else "${(share * 100).roundToInt()}%"
