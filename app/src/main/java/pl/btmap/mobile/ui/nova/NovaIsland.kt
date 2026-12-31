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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pl.btmap.core.LiveState
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.service.Island
import pl.btmap.mobile.service.IslandContent
import pl.btmap.mobile.service.IslandSim
import pl.btmap.mobile.service.IslandView
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.tools.ShizukuBridge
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
    // The phone's own island and chip have the place and size the phone gives them.
    val drawn = kind == Island.Kind.OVERLAY || kind == Island.Kind.NEEDS_PERMISSION

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        IslandPicture(content, settings.island, drawn && settings.islandBelow, settings.islandLarge)
        SettingsStack(
            *listOfNotNull<@Composable () -> Unit>(
                {
                    SwitchRow(tr("Dynamiczna wyspa", "Dynamic island"), tr("Operator i pasmo u góry ekranu, gdy BTMap działa w tle", "Network and band at the top of the screen while BTMap works in the background"), settings.island) { on ->
                        onChange { it.copy(island = on) }
                        if (on && kind == Island.Kind.NEEDS_PERMISSION) allow()
                    }
                },
                if (settings.island && (kind == Island.Kind.NEEDS_PERMISSION || kind == Island.Kind.CHIP)) row { AllowIsland(kind == Island.Kind.CHIP, allow) } else null,
                if (drawn) row {
                    Setting(tr("Miejsce", "Place"), tr("Pod paskiem nie zasłoni jej zegar ani ikony telefonu.", "Under the bar, the clock and the phone's icons do not cover it.")) {
                        Choice(listOf(false to tr("Przy aparacie", "At the camera"), true to tr("Pod paskiem", "Under the bar")), settings.islandBelow) { on -> onChange { it.copy(islandBelow = on) } }
                    }
                } else null,
                if (drawn) row {
                    Setting(tr("Wielkość", "Size")) {
                        Choice(listOf(false to tr("Mała", "Small"), true to tr("Duża", "Large")), settings.islandLarge) { on -> onChange { it.copy(islandLarge = on) } }
                    }
                } else null,
                if (sims.size > 1) row {
                    Setting(tr("Karty na wyspie", "SIMs on the island")) {
                        Choice(sims.take(2).map { it.slotIndex to it.networkName } + (-1 to tr("Obie", "Both")), settings.islandSim) { slot -> onChange { it.copy(islandSim = slot) } }
                    }
                } else null,
                {
                    Setting(tr("Obok operatora", "Beside the network")) {
                        Choice(listOf(0 to "MHz", 1 to "B3 / n78", 2 to tr("Sygnał", "Signal")), if (settings.islandSignal) 2 else if (settings.islandNumbers) 1 else 0) { v ->
                            onChange { it.copy(islandSignal = v == 2, islandNumbers = if (v == 2) it.islandNumbers else v == 1) }
                        }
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

/**
 * How to let the island show. Android keeps the switch deep in its settings (Samsung calls it "Appear on
 * top") and greys it out for apps installed from a file, so both are said here; with root or Shizuku
 * BTMap turns it on itself. [chip]: Android shows a chip instead, which some phones never do.
 */
@Composable
private fun AllowIsland(chip: Boolean, allow: () -> Unit) {
    val context = LocalContext.current
    val shizuku = (context.applicationContext as BtmapApp).shizuku
    val root by shizuku.rootActive.collectAsStateWithLifecycle()
    val status by shizuku.status.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            if (chip) tr("Na tym telefonie wyspę pokazuje Android, jako mały napis na pasku. Jeśli jej nie widzisz, pozwól BTMap wyświetlać się nad innymi aplikacjami, wtedy narysuje ją sam.", "On this phone Android shows the island, as a small label on the bar. If you do not see it, let BTMap display over other apps and it will draw the island itself.")
            else tr("Android musi pozwolić BTMap wyświetlać się nad innymi aplikacjami. Bez tego wyspy nie widać.", "Android has to let BTMap display over other apps. Without it the island does not show."),
            style = text(14.0), color = nova.muted,
        )
        if ((root || status == ShizukuBridge.Status.READY) && !failed) {
            NovaButton(if (root) tr("Włącz przez root", "Turn on with root") else tr("Włącz przez Shizuku", "Turn on with Shizuku"), Modifier.fillMaxWidth(), primary = true) {
                scope.launch { failed = !shizuku.allowOverlay() }
            }
            return@Column
        }
        NovaButton(tr("Zezwól", "Allow"), Modifier.fillMaxWidth(), primary = true, onClick = allow)
        Text(
            tr("Znajdź BTMap na liście i włącz przełącznik. Samsung nazywa to „Wyświetlanie na wierzchu”.", "Find BTMap on the list and turn the switch on. Samsung calls it “Appear on top”."),
            style = text(13.0), color = nova.muted,
        )
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            Text(
                tr("Przełącznik jest szary? Otwórz informacje o aplikacji, dotknij trzech kropek w rogu i wybierz „Zezwól na ustawienia z ograniczeniami”.", "Is the switch grey? Open the app info, tap the three dots in the corner and choose “Allow restricted settings”."),
                style = text(13.0), color = nova.muted,
            )
            NovaButton(tr("Informacje o aplikacji", "App info"), Modifier.fillMaxWidth()) {
                runCatching { context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
            }
        }
    }
}

/** Without a network yet, the picture shows what it could look like. */
private fun sample(settings: Settings): IslandContent {
    fun sim(slot: Int, name: String, band: String, dbm: Int) = Palettes.of(name, null).let { IslandSim(slot, name, band, listOf(band), "LTE", dbm, it.base.toArgb(), it.on.toArgb(), it.light.toArgb()) }
    val n = settings.islandNumbers
    return IslandContent(listOf(sim(0, "Play", if (n) "B3" else "1800", -92), sim(1, "Plus", if (n) "n78" else "3500", -78)).filter { settings.islandSim == -1 || it.slot == settings.islandSim }, settings.islandSignal)
}

@Composable
private fun IslandPicture(content: IslandContent, on: Boolean, below: Boolean, large: Boolean) {
    Box(Modifier.fillMaxWidth().height(144.dp).clip(RoundedCornerShape(34.dp)).background(Color(0xFF5D5F63))) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(54.dp)) {
            Text("14:25", Modifier.align(Alignment.CenterStart), style = text(14.0, FontWeight.Bold), color = Color.White)
            Text("78%", Modifier.align(Alignment.CenterEnd), style = text(14.0, FontWeight.Bold), color = Color.White)
            if (!below) IslandDrawing(content, on, large, lens = true, Modifier.align(Alignment.Center))
        }
        if (below) IslandDrawing(content, on, large, lens = false, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
        Text(
            if (on) tr("Widać ją, gdy BTMap działa w tle", "It shows while BTMap works in the background") else tr("Podgląd, wyspa jest wyłączona", "A preview, the island is off"),
            Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), style = text(14.0, FontWeight.SemiBold), color = Color.White,
        )
    }
}

/** [lens]: with a camera to hold in the middle. */
@Composable
private fun IslandDrawing(content: IslandContent, on: Boolean, large: Boolean, lens: Boolean, modifier: Modifier) {
    val density = LocalDensity.current
    AndroidView(factory = { IslandView(it) }, modifier = modifier.alpha(if (on) 1f else 0.45f)) {
        it.lens = lens
        it.holdsCamera = lens
        it.gap = with(density) { (if (lens) 28.dp else 10.dp).roundToPx() }
        it.large = large
        it.content = content
    }
}
