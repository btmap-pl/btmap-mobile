package pl.btmap.mobile.ui.nova

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import pl.btmap.mobile.ui.theme.Btmap

/** Height of the bar above the system's navigation inset. */
internal val NAV_HEIGHT = 68.dp

/** Bottom bar: a pill in the network's colour slides behind the chosen tab. */
@Composable
internal fun <T> NovaNav(tabs: List<Triple<T, String, ImageVector>>, current: T, inset: Dp, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val (pill, onPill) = tones.tile()
    BoxWithConstraints(modifier.fillMaxWidth().background(nova.nav).padding(start = 12.dp, end = 12.dp, bottom = inset).height(NAV_HEIGHT)) {
        val cell = maxWidth / tabs.size
        val index = tabs.indexOfFirst { it.first == current }.coerceAtLeast(0)
        val x by animateDpAsState(cell * index + (cell - 68.dp) / 2, tween(500, easing = NovaEase), label = "nav")
        Box(Modifier.offset(x = x, y = 8.dp).size(68.dp, 34.dp).clip(CircleShape).background(pill))
        Row {
            tabs.forEach { (tab, title, icon) ->
                val on = tab == current
                val tint by animateColorAsState(if (on) onPill else nova.muted, tween(300), label = "navIcon")
                val label by animateColorAsState(if (on) nova.text else nova.muted, tween(300), label = "navLabel")
                Column(
                    Modifier.weight(1f).height(NAV_HEIGHT).clickable(remember { MutableInteractionSource() }, null) { onSelect(tab) }
                        .semantics(mergeDescendants = true) { role = Role.Tab; selected = on }.padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp), tint = tint) }
                    Text(title, style = text(12.5, FontWeight.SemiBold), color = label, maxLines = 1)
                }
            }
        }
    }
}

/** Status bar icons readable on [onColour]'s background while something coloured lies under them; null = the theme's own. */
@Composable
internal fun StatusBarIcons(onColour: Color?) {
    val view = LocalView.current
    val dark = Btmap.colors.isDark
    val darkIcons = onColour?.let { it.luminance() < 0.4f } ?: !dark
    DisposableEffect(darkIcons, dark) {
        val window = (view.context as? android.app.Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = darkIcons
        onDispose { bars?.isAppearanceLightStatusBars = !dark }
    }
}

/** Three-button navigation stands on the app's own bar, in the app's theme. */
@Composable
internal fun NavigationBarColour() {
    val view = LocalView.current
    val dark = Btmap.colors.isDark
    DisposableEffect(dark) {
        (view.context as? android.app.Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !dark
            @Suppress("DEPRECATION")
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        }
        onDispose {}
    }
}
