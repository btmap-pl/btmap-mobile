package pl.btmap.mobile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pl.btmap.core.LiveState
import pl.btmap.core.LogEntry
import pl.btmap.core.api.Station
import pl.btmap.core.model.CellIdentity
import pl.btmap.mobile.ui.nova.NAV_HEIGHT
import pl.btmap.mobile.ui.nova.NovaIcons
import pl.btmap.mobile.ui.nova.NovaLive
import pl.btmap.mobile.ui.nova.NovaLog
import pl.btmap.mobile.ui.nova.NovaNav
import pl.btmap.mobile.ui.nova.SignalHistory
import pl.btmap.mobile.ui.theme.Btmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.btmap.core.BtmapCore
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.i18n.tr

private enum class Tab(private val pl: String, private val en: String) {
    LIVE("Live", "Live"), MODEM("Modem", "Modem"), MAP("Mapa", "Map"), LOG("Log", "Log"), SETTINGS("Ustawienia", "Settings");

    val title: String get() = tr(pl, en)

    /** In the new look. */
    val icon: androidx.compose.ui.graphics.vector.ImageVector
        get() = when (this) {
            LIVE, MODEM -> NovaIcons.Live
            MAP -> NovaIcons.Map
            LOG -> NovaIcons.ScrollText
            SETTINGS -> NovaIcons.Settings2
        }
}

/** What fills the content area: a tab, or the details of one log entry. */
private sealed interface Screen {
    val depth: Int
    data class TabScreen(val tab: Tab) : Screen { override val depth = 0 }
    data class Detail(val key: String) : Screen { override val depth = 1 }
}

@Composable
fun AppShell(
    state: LiveState,
    log: List<LogEntry>,
    settings: Settings,
    onSettingsChange: ((Settings) -> Settings) -> Unit,
    core: BtmapCore,
    stationUrl: (Station) -> String,
    onClearLog: () -> Unit,
    onNeedStation: (LogEntry) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.LIVE) }
    androidx.compose.runtime.LaunchedEffect(state.snapshot) { SignalHistory.add(state) }
    // The Modem tab exists only with root (Qualcomm DIAG); without it the app falls back to Live.
    val context = androidx.compose.ui.platform.LocalContext.current
    val shizuku = (context.applicationContext as pl.btmap.mobile.BtmapApp).shizuku
    val rootActive by shizuku.rootActive.collectAsStateWithLifecycle()
    val nova = Btmap.colors.nova
    // The new look shows the modem's figures on the Live screen instead.
    val tabs = if (rootActive && !nova) Tab.entries else Tab.entries - Tab.MODEM
    if (tab !in tabs) tab = Tab.LIVE
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    val screen: Screen = detailKey?.let { Screen.Detail(it) } ?: Screen.TabScreen(tab)
    BackHandler(enabled = detailKey != null) { detailKey = null }
    if (settings.showMimo && tab == Tab.LIVE && detailKey == null) mimoSource(settings.shizukuEnabled)?.let { MimoEffect(it, core) }

    val nav = WindowInsets.navigationBars.asPaddingValues()
    val tabPadding = PaddingValues(top = 4.dp, bottom = nav.calculateBottomPadding() + if (nova) NAV_HEIGHT + 24.dp else 96.dp)
    val detailPadding = PaddingValues(top = 4.dp, bottom = nav.calculateBottomPadding() + 24.dp)

    Box(Modifier.fillMaxSize()) {
        // The new look draws under the status bar; its screens keep their distance themselves.
        val underBar = nova && detailKey == null
        Column(Modifier.fillMaxSize().then(if (underBar) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))) {
            // The Live screen starts straight with the SIM cards: no title bar.
            AnimatedVisibility(
                visible = detailKey != null || (tab != Tab.LIVE && !nova),
                enter = expandVertically(tween(260)) + fadeIn(tween(260)),
                exit = shrinkVertically(tween(220)) + fadeOut(tween(160)),
            ) {
                TopBar(
                    title = if (detailKey != null) tr("Szczegóły", "Details") else tab.title,
                    running = state.running,
                )
            }
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val initial = initialState
                    val target = targetState
                    when {
                        // Push / pop to details: slide over, with depth.
                        target.depth > initial.depth ->
                            (slideInHorizontally(tween(340, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(260))) togetherWith
                                (fadeOut(tween(180)) + scaleOut(tween(300), targetScale = 0.94f))
                        target.depth < initial.depth ->
                            (fadeIn(tween(260)) + scaleIn(tween(300), initialScale = 0.94f)) togetherWith
                                (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { it / 3 } + fadeOut(tween(220)))
                        // Tab switch: slide in the direction of the tab.
                        else -> {
                            val forward = (target as Screen.TabScreen).tab.ordinal > (initial as Screen.TabScreen).tab.ordinal
                            val dir = if (forward) 1 else -1
                            (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { dir * it / 5 } + fadeIn(tween(240))) togetherWith
                                (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -dir * it / 5 } + fadeOut(tween(160)))
                        }
                    }
                },
                contentKey = { if (it is Screen.TabScreen) it.tab.name else "detail" },
                label = "screen",
            ) { target ->
                when (target) {
                    is Screen.TabScreen -> when (target.tab) {
                        Tab.LIVE -> if (nova) Box(Modifier.fillMaxSize().padding(bottom = nav.calculateBottomPadding() + NAV_HEIGHT)) {
                            NovaLive(state, settings, onSettingsChange, stationUrl, showModem = rootActive && settings.modemOnLive)
                        } else LiveScreen(
                            state, stationUrl, PaddingValues(top = 12.dp, bottom = tabPadding.calculateBottomPadding()), settings.showNeighbours,
                            showModem = rootActive && settings.modemOnLive,
                            onOpenModem = { tab = Tab.MODEM },
                        )
                        Tab.MODEM -> ModemScreen(settings, onSettingsChange, tabPadding)
                        Tab.MAP -> MapScreen(state, settings.apiBaseUrl, stationUrl, tabPadding)
                        Tab.SETTINGS -> SettingsScreen(settings, onSettingsChange, core, log.size, tabPadding)
                        Tab.LOG -> {
                            val events by core.events.events.collectAsStateWithLifecycle()
                            if (nova) NovaLog(log, events, state, tabPadding.calculateBottomPadding(), { detailKey = it.key }, onClearLog, onNeedStation)
                            else LogTabs(events, tabPadding) { pad -> LogScreen(log, state, pad, { detailKey = it.key }, onClearLog, onNeedStation) }
                        }
                    }
                    is Screen.Detail -> {
                        // Keep showing the last known entry even if the log was cleared meanwhile.
                        val entry = log.firstOrNull { it.key == target.key }
                        if (entry != null) LogDetailScreen(entry, state, stationUrl, { detailKey = null }, detailPadding)
                    }
                }
            }
        }
        val m3 = Btmap.colors.m3
        AnimatedVisibility(
            visible = detailKey == null,
            enter = slideInVertically(tween(300)) { it } + fadeIn(),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(if (m3) Modifier else Modifier.padding(bottom = nav.calculateBottomPadding() + 14.dp)),
        ) {
            if (nova) pl.btmap.mobile.ui.nova.NavigationBarColour()
            if (nova) NovaNav(tabs.map { Triple(it, it.title, it.icon) }, tab, nav.calculateBottomPadding()) { tab = it }
            else if (m3) M3NavigationBar(tabs, current = tab, onSelect = { tab = it })
            else BottomBar(tabs, current = tab, onSelect = { tab = it })
        }
        // The station form, over everything.
        AnimatedVisibility(
            visible = EditorHost.request != null,
            enter = slideInVertically(tween(320)) { it / 3 } + fadeIn(tween(240)),
            exit = slideOutVertically(tween(260)) { it / 3 } + fadeOut(tween(200)),
        ) {
            EditorHost.request?.let { start ->
                androidx.compose.runtime.key(start) {
                    StationEditor(start, state.snapshot.sims, state.fix, onDismiss = EditorHost::close, onDone = EditorHost::finish)
                }
            }
        }
    }
}

@Composable
private fun TopBar(title: String, running: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = title,
            transitionSpec = {
                (slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(260))) togetherWith
                    (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(160))) using
                    SizeTransform(clip = false)
            },
            label = "title",
        ) { Text(it, style = MaterialTheme.typography.headlineMedium) }
        Spacer(Modifier.width(4.dp))
        PulseDot(if (running) Btmap.colors.good else Btmap.colors.faint, active = running)
    }
}

@Composable
private fun TabIcon(tab: Tab, color: Color) {
    when (tab) {
        Tab.LIVE -> LiveIcon(color)
        Tab.MODEM -> ModemIcon(color)
        Tab.MAP -> MapIcon(color)
        Tab.LOG -> LogIcon(color)
        Tab.SETTINGS -> SettingsIcon(color)
    }
}

@Composable
private fun TabLabel(tab: Tab) {
    Text(tab.title, style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible)
}

/** Material 3 navigation bar: full width, tonal container, pill indicator behind the selected icon. */
@Composable
private fun M3NavigationBar(tabs: List<Tab>, current: Tab, onSelect: (Tab) -> Unit) {
    androidx.compose.material3.NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        tabs.forEach { tab ->
            NavigationBarItem(
                selected = tab == current,
                onClick = { onSelect(tab) },
                icon = { TabIcon(tab, androidx.compose.material3.LocalContentColor.current) },
                label = { TabLabel(tab) },
                colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

@Composable
private fun BottomBar(tabs: List<Tab>, current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val colors = Btmap.colors
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier
            .shadow(16.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .clip(shape)
            .background(if (colors.isDark) colors.cardRaised else MaterialTheme.colorScheme.surface)
            .border(1.dp, colors.divider, shape)
            .padding(6.dp),
    ) {
        tabs.forEach { tab ->
            val selected = tab == current
            val bg by animateColorAsState(if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent, tween(250), label = "tabBg")
            val fg by animateColorAsState(if (selected) colors.accent else colors.muted, tween(250), label = "tabFg")
            val interaction = remember { MutableInteractionSource() }
            Column(
                Modifier
                    .pressScale(interaction)
                    .clip(RoundedCornerShape(18.dp))
                    .background(bg)
                    .clickable(interaction, LocalIndication.current) { onSelect(tab) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (tab) {
                    Tab.LIVE -> LiveIcon(fg)
                    Tab.MODEM -> ModemIcon(fg)
                    Tab.MAP -> MapIcon(fg)
                    Tab.LOG -> LogIcon(fg)
                    Tab.SETTINGS -> SettingsIcon(fg)
                }
                Text(tab.title, style = MaterialTheme.typography.labelMedium, color = fg)
            }
        }
    }
}

