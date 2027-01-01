package pl.btmap.mobile.ui.nova

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.btmap.mobile.i18n.AppLanguage
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.settings.Settings
import pl.btmap.mobile.ui.theme.Btmap
import pl.btmap.mobile.ui.theme.Design
import pl.btmap.mobile.ui.theme.ThemeMode

/** One entry of the settings menu. */
internal class MenuEntry(val icon: ImageVector, val title: String, val summary: String, val open: () -> Unit)

/** The settings menu: the account on top, the rest in groups of related pages. */
@Composable
internal fun NovaSettingsMenu(nick: String?, account: String, onAccount: () -> Unit, groups: List<List<MenuEntry>>) {
    val p = tones
    Column {
        Row(
            Modifier.fillMaxWidth().tap(RoundedCornerShape(38.dp), onClick = onAccount).background(p.base).padding(start = 22.dp, end = 24.dp, top = 20.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp).clip(CircleShape).background(p.on), contentAlignment = Alignment.Center) {
                Icon(NovaIcons.User, null, Modifier.size(28.dp), tint = p.base)
            }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(nick ?: tr("Konto BTMap", "BTMap account"), style = text(21.0, FontWeight.Bold, -0.4, 1.2), color = p.on, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(account, style = text(14.5), color = p.soft, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(NovaIcons.ChevronRight, null, Modifier.size(22.dp), tint = p.on)
        }
        groups.forEach { group ->
            Spacer(Modifier.height(10.dp))
            group.forEachIndexed { i, e ->
                NovaRow(i, group.size, e.title, e.summary, Modifier.padding(bottom = if (i < group.lastIndex) 4.dp else 0.dp), tile = { IconTile(e.icon) }, onClick = e.open) {
                    Icon(NovaIcons.ChevronRight, null, Modifier.size(20.dp), tint = nova.muted)
                }
            }
        }
    }
}

/** Head of a page of the settings: back and its name. */
@Composable
internal fun PageHead(title: String, top: androidx.compose.ui.unit.Dp, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = top + 8.dp, bottom = 12.dp, start = 6.dp, end = 6.dp).height(56.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(NovaIcons.ChevronLeft, tr("Wstecz", "Back"), size = 50.dp, onClick = onBack)
        Text(title, Modifier.padding(start = 14.dp), style = text(27.0, FontWeight.Bold, -0.7, 1.15), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A stack of related settings: each on its own card, large corners at the ends. */
@Composable
internal fun SettingsStack(vararg rows: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEachIndexed { i, row -> Box(Modifier.fillMaxWidth().clip(stackShape(i, rows.size)).background(nova.card)) { row() } }
    }
}

/** Names the type of a row that is only there under a condition. */
internal fun row(content: @Composable () -> Unit): @Composable () -> Unit = content

/** A caption and a choice under it. */
@Composable
internal fun Setting(label: String, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp)) {
        Text(label, Modifier.padding(start = 4.dp, bottom = 9.dp), style = text(14.0), color = nova.muted)
        content()
        hint?.let { Text(it, Modifier.padding(start = 4.dp, end = 4.dp, top = 9.dp), style = text(13.0), color = nova.muted) }
    }
}

@Composable
internal fun <T> Choice(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) =
    NovaSwitch(options, selected, onSelect, height = 50.dp, background = nova.raised)

@Composable
internal fun SwitchRow(title: String, subtitle: String?, on: Boolean, padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 18.dp, top = 14.dp, bottom = 14.dp), onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().tap(RoundedCornerShape(10.dp)) { onChange(!on) }.padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = text(16.0, FontWeight.Bold, -0.1))
            subtitle?.let { Text(it, style = text(13.5), color = nova.muted) }
        }
        NovaToggle(on)
    }
}

/** Looks, colours, language and what the Live screen shows. */
@Composable
internal fun NovaAppearance(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, mimoHint: String, modem: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Triple(Design.NOVA, tr("Nowy", "New"), tr("kolor sieci", "network colour")),
                Triple(Design.M3, tr("Poprzedni", "Previous"), "Material 3"),
                Triple(Design.CLASSIC, tr("Klasyczny", "Classic"), tr("pierwsza wersja", "first version")),
            ).forEach { (design, title, note) ->
                StyleCard(design, title, note, settings.design == design, Modifier.weight(1f)) { onChange { it.copy(design = design) } }
            }
        }
        SettingsStack(
            *listOfNotNull<@Composable () -> Unit>(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) row {
                    Setting(tr("Kolor aplikacji", "App colour")) {
                        Choice(listOf(false to tr("Kolor sieci", "Network colour"), true to tr("Z tapety", "From wallpaper")), settings.dynamicColor) { on -> onChange { it.copy(dynamicColor = on) } }
                    }
                } else null,
                {
                    Setting(tr("Motyw", "Theme")) {
                        Choice(listOf(ThemeMode.SYSTEM to tr("Auto", "Auto"), ThemeMode.LIGHT to tr("Jasny", "Light"), ThemeMode.DARK to tr("Ciemny", "Dark")), settings.theme) { m -> onChange { it.copy(theme = m) } }
                    }
                },
                {
                    Setting(tr("Język", "Language")) {
                        Choice(listOf(AppLanguage.SYSTEM to tr("Auto", "Auto"), AppLanguage.PL to "PL", AppLanguage.EN to "EN", AppLanguage.UK to "UA"), settings.language) { l -> onChange { it.copy(language = l) } }
                    }
                },
            ).toTypedArray(),
        )
        SettingsStack(
            *listOfNotNull<@Composable () -> Unit>(
                { SwitchRow(tr("Sąsiednie komórki", "Neighbour cells"), tr("Lista na ekranie Live", "The list on the Live screen"), settings.showNeighbours) { on -> onChange { it.copy(showNeighbours = on) } } },
                { SwitchRow(tr("MIMO i modulacja", "MIMO and modulation"), mimoHint, settings.showMimo) { on -> onChange { it.copy(showMimo = on) } } },
                if (modem) row { SwitchRow(tr("Pobieranie z modemu", "Download from the modem"), tr("Mb/s, MCS i BLER na ekranie Live", "Mb/s, MCS and BLER on the Live screen"), settings.modemOnLive) { on -> onChange { it.copy(modemOnLive = on) } } } else null,
            ).toTypedArray(),
        )
    }
}

/** A look of the app as a small picture of its Live screen. */
@Composable
private fun StyleCard(design: Design, title: String, note: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ring by animateColorAsState(if (selected) (if (Btmap.colors.isDark) tones.light else tones.base) else Color.Transparent, tween(300), label = "style")
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier.tap(shape, onClick = onClick).background(nova.card).border(2.5.dp, ring, shape).padding(start = 9.dp, end = 9.dp, top = 11.dp, bottom = 13.dp)
            .semantics { role = Role.RadioButton; this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(142.dp).clip(RoundedCornerShape(16.dp))) {
            when (design) {
                Design.NOVA -> NovaPicture()
                Design.M3 -> OldPicture(Color(0xFF101A16), Color(0xFF1B2A24), Color(0xFF7FDAB8), Color(0xFF2C3E37), 12)
                Design.CLASSIC -> OldPicture(Color(0xFF0C1218), Color(0xFF141E27), Color(0xFF35C28E), Color(0xFF263440), 6)
            }
        }
        Text(title, Modifier.padding(top = 10.dp), style = text(14.5, FontWeight.Bold), maxLines = 1)
        Text(note, style = text(11.5), color = nova.muted, maxLines = 1, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Bar(width: Int, height: Int, color: Color, radius: Int = height / 2) =
    Box(Modifier.size(width.dp, height.dp).clip(RoundedCornerShape(radius.dp)).background(color))

@Composable
private fun NovaPicture() {
    val p = tones
    Column(Modifier.fillMaxWidth().height(142.dp).background(nova.background)) {
        Box(Modifier.fillMaxWidth().height(48.dp).background(nova.raised)) {
            Box(Modifier.padding(start = 20.dp, top = 12.dp).size(11.dp).clip(CircleShape).background(p.pin))
            Box(Modifier.padding(start = 62.dp, top = 28.dp).size(8.dp).clip(CircleShape).background(Color(0xFF4C9BFF)))
        }
        Column(Modifier.padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(13.dp)).background(p.base).padding(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Bar(38, 9, p.on)
                Bar(24, 5, p.soft)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.weight(1f).height(16.dp).clip(CircleShape).background(p.light))
                Box(Modifier.weight(1.6f).height(16.dp).clip(CircleShape).background(nova.card))
            }
            Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(nova.card))
        }
    }
}

@Composable
private fun OldPicture(background: Color, card: Color, accent: Color, line: Color, radius: Int) {
    Column(Modifier.fillMaxWidth().height(142.dp).background(background).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.fillMaxWidth().height(98.dp).clip(RoundedCornerShape(radius.dp)).background(card).padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { Bar(12, 12, accent, radius / 2); Bar(30, 5, Color.White) }
            Bar(40, 11, accent, radius / 2)
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(line))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(line))
            Bar(34, 4, line)
        }
        Box(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(radius.dp)).background(card), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.padding(start = 10.dp)) { Bar(16, 8, accent, 4) }
        }
    }
}
