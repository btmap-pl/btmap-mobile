package pl.btmap.mobile.ui.nova

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import pl.btmap.core.LiveState
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.service.Island
import pl.btmap.mobile.service.IslandContent
import pl.btmap.mobile.service.IslandSim
import pl.btmap.mobile.service.IslandView
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.ui.theme.Palettes

/** The dynamic island, with a picture of it, and what the ordinary notification says. */
@Composable
internal fun NovaNotification(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, state: LiveState) {
    val context = LocalContext.current
    var kind by remember { mutableStateOf(Island.kind(context)) }
    // Comes back from the phone's settings with the permission given, or not.
    LaunchedEffect(Unit) { while (true) { delay(1_000); kind = Island.kind(context) } }
    val allow = {
        runCatching { context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
            .onFailure { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION)) } }
        Unit
    }
    val content = Island.of(state, settings).takeIf { it.sims.isNotEmpty() } ?: sample(settings)
    val sims = state.snapshot.sims.filter { it.primary != null }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IslandPicture(content, settings.island)
        SettingsStack(
            *listOfNotNull<@Composable () -> Unit>(
                {
                    SwitchRow(tr("Dynamiczna wyspa", "Dynamic island"), tr("Operator i pasmo u góry ekranu, gdy BTMap działa w tle", "Network and band at the top of the screen while BTMap works in the background"), settings.island) { on ->
                        onChange { it.copy(island = on) }
                        if (on && kind == Island.Kind.NEEDS_PERMISSION) allow()
                    }
                },
                if (settings.island && kind == Island.Kind.NEEDS_PERMISSION) row {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(tr("Android musi pozwolić BTMap wyświetlać się nad innymi aplikacjami. Bez tego wyspy nie widać.", "Android has to let BTMap display over other apps. Without it the island does not show."), style = text(14.0), color = nova.muted)
                        NovaButton(tr("Zezwól", "Allow"), Modifier.fillMaxWidth(), primary = true, onClick = allow)
                    }
                } else null,
                if (sims.size > 1) row {
                    Setting(tr("Karty na wyspie", "SIMs on the island")) {
                        Choice(sims.take(2).map { it.slotIndex to it.networkName } + (-1 to tr("Obie", "Both")), settings.islandSim) { slot -> onChange { it.copy(islandSim = slot) } }
                    }
                } else null,
                {
                    Setting(tr("Obok operatora", "Beside the network")) {
                        Choice(listOf(false to tr("Pasmo", "Band"), true to tr("Sygnał", "Signal")), settings.islandSignal) { on -> onChange { it.copy(islandSignal = on) } }
                    }
                },
                if (kind != Island.Kind.HYPER && kind != Island.Kind.CHIP) row {
                    SwitchRow(tr("Zmiana pasma", "Band change"), tr("Wyspa na chwilę pokazuje nowe pasmo", "The island shows the new band for a moment"), settings.islandFlash) { on -> onChange { it.copy(islandFlash = on) } }
                } else null,
            ).toTypedArray(),
        )
        Text(tr("Zwykłe powiadomienie", "Ordinary notification"), Modifier.padding(start = 14.dp, top = 8.dp), style = text(19.0, FontWeight.Bold, -0.3))
        SettingsStack(
            { SwitchRow(tr("Sygnał", "Signal"), tr("Przybliżone RSRP w treści", "Approximate RSRP in the text"), settings.notificationSignal) { on -> onChange { it.copy(notificationSignal = on) } } },
            { SwitchRow(tr("Stacja BTMap", "BTMap station"), tr("Adres i odległość zamiast numeru eNB", "Address and distance instead of the eNB number"), settings.notificationStation) { on -> onChange { it.copy(notificationStation = on) } } },
            { SwitchRow(tr("Druga karta SIM", "Second SIM"), tr("Skrót drugiej karty w nagłówku", "Second SIM summary in the header"), settings.notificationOtherSim) { on -> onChange { it.copy(notificationOtherSim = on) } } },
        )
    }
}

/** Without a network yet, the picture shows what it could look like. */
private fun sample(settings: Settings): IslandContent {
    fun sim(slot: Int, name: String, band: String, dbm: Int) = Palettes.of(name, null).let { IslandSim(slot, name, band, listOf(band), "LTE", dbm, it.base.toArgb(), it.on.toArgb(), it.light.toArgb()) }
    return IslandContent(listOf(sim(0, "Play", "1800", -92), sim(1, "Plus", "3500", -78)).filter { settings.islandSim == -1 || it.slot == settings.islandSim }, settings.islandSignal)
}

@Composable
private fun IslandPicture(content: IslandContent, on: Boolean) {
    Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(34.dp)).background(Brush.verticalGradient(listOf(Color(0xFF2F4C5C), Color(0xFF5B8290))))) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(54.dp)) {
            Text("14:25", Modifier.align(Alignment.CenterStart), style = text(14.0, FontWeight.Bold), color = Color.White)
            Text("78%", Modifier.align(Alignment.CenterEnd), style = text(14.0, FontWeight.Bold), color = Color.White)
            AndroidView(factory = { IslandView(it).apply { lens = true } }, modifier = Modifier.align(Alignment.Center).alpha(if (on) 1f else 0.45f)) { it.content = content }
        }
        Text(
            if (on) tr("Widać ją, gdy BTMap działa w tle", "It shows while BTMap works in the background") else tr("Podgląd, wyspa jest wyłączona", "A preview, the island is off"),
            Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), style = text(14.0, FontWeight.SemiBold), color = Color.White,
        )
    }
}
