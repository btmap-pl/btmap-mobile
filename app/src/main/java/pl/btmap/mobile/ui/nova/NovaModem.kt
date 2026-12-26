package pl.btmap.mobile.ui.nova

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.btmap.modem.qualcomm.DownlinkStats
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.tools.DiagLive

/** What the data SIM's downlink is doing right now, straight from the modem (root, Qualcomm). */
@Composable
internal fun ModemSection() {
    DisposableEffect(Unit) {
        DiagLive.start()
        onDispose { DiagLive.stop() }
    }
    val state by DiagLive.state.collectAsStateWithLifecycle()
    val running = state as? DiagLive.State.Running
    val radios = listOfNotNull(running?.lte?.let { "LTE" to it }, running?.nr?.let { "5G" to it })
    NovaTitle(tr("Pobieranie z modemu", "Downlink from the modem"))
    if (radios.isEmpty()) Text(
        when (state) {
            is DiagLive.State.Connecting -> tr("Łączę z modemem…", "Connecting to the modem…")
            is DiagLive.State.Failed -> tr("Modem nie odpowiada", "The modem does not answer")
            else -> tr("Czekam na dane", "Waiting for data")
        },
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(nova.card).padding(22.dp), style = text(15.0), color = nova.muted,
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        radios.forEachIndexed { i, (name, stats) -> Radio(name, stats, stackShape(i, radios.size), radios.size > 1) }
    }
}

@Composable
private fun Radio(name: String, stats: DownlinkStats, shape: androidx.compose.ui.graphics.Shape, named: Boolean) {
    Column(Modifier.fillMaxWidth().clip(shape).background(nova.card).padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 19.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%.1f".format(stats.mbps), Modifier.alignByBaseline(), style = text(34.0, FontWeight.Bold, -1.2, 1.1))
            Text(" Mb/s", Modifier.alignByBaseline().weight(1f), style = text(15.0), color = nova.muted)
            if (named) Text(name, Modifier.alignByBaseline(), style = text(15.0, FontWeight.Bold), color = nova.muted)
        }
        Row(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Figure("MCS") { FigureText("%.0f".format(stats.mcsAvg)) }
            Figure("BLER") { FigureText("%.1f%%".format(stats.bler * 100)) }
            Figure("RB") { FigureText("%.0f".format(stats.rbsAvg)) }
            Figure(tr("Warstwy MIMO", "MIMO layers")) { FigureText("%.1f".format(stats.layersAvg)) }
        }
        val shares = listOf(2 to "QPSK", 4 to "16QAM", 6 to "64QAM", 8 to "256QAM").mapNotNull { (bits, label) -> stats.modulation[bits]?.takeIf { it >= 0.005 }?.let { label to it } }
        if (shares.isNotEmpty()) {
            // One colour, stronger with every step of modulation.
            val strength = mapOf("QPSK" to 0.25f, "16QAM" to 0.5f, "64QAM" to 0.75f, "256QAM" to 1f)
            val accent = pl.btmap.mobile.ui.theme.Btmap.colors.accent
            Row(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                shares.forEach { (label, share) ->
                    Box(Modifier.weight(share.toFloat()).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(accent.copy(alpha = strength.getValue(label))))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                shares.forEach { (label, share) -> Text("$label %.0f%%".format(share * 100), style = text(12.5), color = nova.muted) }
            }
        }
    }
}
