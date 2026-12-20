package pl.btmap.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.btmap.core.model.NetworkIssue
import pl.btmap.core.model.NetworkIssue.Kind
import pl.btmap.mobile.i18n.Lang
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap

/** An issue as shown to the user: "Emergency calls only", with the network's reason when it gave one. */
fun NetworkIssue.text(): String = pl.btmap.mobile.i18n.ukrainianOf(label(Lang.english)).replaceFirstChar { it.uppercase() }

/** What the user can do about an issue, when there is something to do. */
private fun NetworkIssue.hint(): String? = when (kind) {
    Kind.SIM_PIN -> tr("Odblokuj kartę na ekranie blokady.", "Unlock the SIM on the lock screen.")
    Kind.SIM_PUK -> tr("Potrzebny kod PUK od operatora.", "You need the PUK code from the operator.")
    Kind.RADIO_OFF -> tr("Wyłącz tryb samolotowy.", "Turn off airplane mode.")
    Kind.EMERGENCY_ONLY -> tr("Telefon widzi sieć, ale nie jest w niej zarejestrowany.", "The phone sees a network but is not registered on it.")
    Kind.SEARCHING -> tr("Modem szuka sieci, w której może się zarejestrować.", "The modem is looking for a network to register on.")
    Kind.DATA_OFF -> tr("Internet mobilny jest wyłączony w ustawieniach telefonu.", "Mobile data is turned off in the phone settings.")
    Kind.DATA_ROAMING_OFF -> tr("Jesteś w roamingu, a roaming danych jest wyłączony.", "You are roaming and data roaming is off.")
    else -> null
}

/** Issues reported by the modem for one SIM, most serious first. */
@Composable
fun IssueList(issues: List<NetworkIssue>, modifier: Modifier = Modifier) {
    if (issues.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        issues.sortedByDescending { it.kind.severe }.forEach { issue ->
            val color = if (issue.kind.severe) Btmap.colors.bad else Btmap.colors.poor
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(color.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(issue.text(), color = color, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    issue.hint()?.let {
                        Text(it, color = Btmap.colors.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/** A stored history entry about an issue ("⚠ tylko połączenia alarmowe", "koniec: …") in the app language. */
fun translateIssueChange(change: String): String? {
    val ended = change.startsWith("koniec: ")
    val body = change.removePrefix("⚠ ").removePrefix("koniec: ")
    if (!ended && !change.startsWith("⚠ ")) return null
    val kind = Kind.entries.firstOrNull { body.startsWith(it.pl) } ?: return null
    val cause = Regex("""\(#(\d+)""").find(body)?.groupValues?.get(1)?.toIntOrNull()
    val text = pl.btmap.mobile.i18n.ukrainianOf(NetworkIssue(kind, cause).label(Lang.english))
    return if (ended) tr("koniec: ", "ended: ") + text else "⚠ $text"
}
