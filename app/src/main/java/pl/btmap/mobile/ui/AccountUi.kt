package pl.btmap.mobile.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pl.btmap.core.api.BtmapAccount
import pl.btmap.core.api.MySubmission
import pl.btmap.mobile.BtmapApp
import pl.btmap.mobile.account.SignInException
import pl.btmap.mobile.account.signInWithGoogle
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.nova.NovaIcons
import pl.btmap.mobile.ui.theme.Btmap

internal fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** The account the whole app shares. */
@Composable
internal fun rememberAccount(): BtmapAccount = (LocalContext.current.applicationContext as BtmapApp).account

/** "Sign in with Google": runs the Credential Manager flow and reports the outcome. */
@Composable
internal fun GoogleSignInButton(modifier: Modifier = Modifier, onSignedIn: () -> Unit = {}) {
    val context = LocalContext.current
    val account = rememberAccount()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            onClick = {
                val activity = context.findActivity() ?: return@Surface
                busy = true; error = null
                scope.launch {
                    try {
                        if (signInWithGoogle(activity, account) != null) onSignedIn()
                    } catch (e: SignInException) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy,
            shape = RoundedCornerShape(28.dp),
            color = Color.White,
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDADCE0)),
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = Color(0xFF4285F4))
                else GoogleMark(Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(tr("Zaloguj się przez Google", "Sign in with Google"), color = Color(0xFF1F1F1F), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        error?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = Btmap.colors.bad, textAlign = TextAlign.Center)
        }
    }
}

/** The four-colour "G", drawn so no image asset is needed. */
@Composable
private fun GoogleMark(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.minDimension * 0.2f
        val inset = w / 2
        val arc = Size(size.width - w, size.height - w)
        val o = Offset(inset, inset)
        drawArc(Color(0xFFEA4335), 200f, 110f, false, o, arc, style = Stroke(w))
        drawArc(Color(0xFFFBBC05), 135f, 65f, false, o, arc, style = Stroke(w))
        drawArc(Color(0xFF34A853), 45f, 90f, false, o, arc, style = Stroke(w))
        drawArc(Color(0xFF4285F4), -15f, 60f, false, o, arc, style = Stroke(w))
        drawRect(Color(0xFF4285F4), Offset(size.width / 2, size.height / 2 - w / 2), Size(size.width / 2 - inset / 2, w))
    }
}

/** Asks to sign in before an action that needs an account (comment, photo, submission). */
@Composable
internal fun SignInDialog(reason: String, onDismiss: () -> Unit, onSignedIn: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Btmap.colors.card,
        title = { Text(tr("Zaloguj się do BTMap", "Sign in to BTMap"), fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(reason, style = MaterialTheme.typography.bodyMedium, color = Btmap.colors.muted)
                Spacer(Modifier.height(18.dp))
                GoogleSignInButton(onSignedIn = onSignedIn)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Nie teraz", "Not now")) } },
    )
}

/** Settings → Account: sign in, the profile with points and level, and my submissions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountPage() {
    val colors = Btmap.colors
    val account = rememberAccount()
    val user by account.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var submissions by remember { mutableStateOf<List<MySubmission>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(user?.id) {
        if (user == null) { submissions = null; return@LaunchedEffect }
        runCatching { account.refresh() }
        submissions = try { account.mySubmissions().also { loadError = null } } catch (e: Exception) { loadError = e.message; emptyList() }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val u = user
        if (u == null) {
            Surface(shape = RoundedCornerShape(28.dp), color = colors.card) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(colors.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                        Icon(NovaIcons.MapPin, null, Modifier.size(34.dp), tint = colors.accent)
                    }
                    Spacer(Modifier.height(16.dp))
                    Text(tr("Konto BTMap", "BTMap account"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        tr(
                            "To samo konto co na btmap.pl. Po zalogowaniu dodajesz i poprawiasz stacje, piszesz komentarze, wysyłasz zdjęcia i powiązujesz eNB z komórką, na której właśnie jesteś.",
                            "The same account as on btmap.pl. Signed in, you add and correct stations, write comments, send photos and link an eNB to the cell you are on right now.",
                        ),
                        style = MaterialTheme.typography.bodyMedium, color = colors.muted, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(22.dp))
                    GoogleSignInButton()
                }
            }
            Benefits()
            return@Column
        }

        Surface(shape = RoundedCornerShape(28.dp), color = colors.card) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(u.nick, u.ownAvatar, 64.dp, colors.accent, MaterialTheme.colorScheme.onPrimary, MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(u.nick, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        u.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.muted) }
                        if (u.avatarPending != null) Text(
                            tr("Zdjęcie profilowe czeka na akceptację. Na razie widzisz je tylko Ty.", "The profile photo is awaiting approval. For now only you can see it.", "Фото профілю очікує на схвалення. Поки що його бачите лише ви."),
                            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.muted,
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatBox(tr("Poziom", "Level"), u.level.toString(), Modifier.weight(1f))
                    StatBox(tr("Punkty", "Points"), u.points.toString(), Modifier.weight(1f))
                    StatBox(tr("Rola", "Role"), if (u.isAdmin) tr("Admin", "Admin") else if (u.role == "MODERATOR") tr("Moderator", "Moderator", "Модератор") else tr("Użytkownik", "User"), Modifier.weight(1f))
                }
                Spacer(Modifier.height(18.dp))
                OutlinedButton(onClick = { scope.launch { account.signOut() } }, modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(24.dp)) {
                    Text(tr("Wyloguj", "Sign out"), color = colors.bad, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Text(tr("Moje zgłoszenia", "My submissions"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
        Surface(shape = RoundedCornerShape(24.dp), color = colors.card) {
            val list = submissions
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
                list.isEmpty() -> Text(
                    loadError ?: tr("Nie masz jeszcze zgłoszeń. Dodaj stację z mapy albo powiąż eNB w karcie stacji.", "No submissions yet. Add a station from the map or link an eNB on a station card."),
                    Modifier.fillMaxWidth().padding(22.dp), style = MaterialTheme.typography.bodyMedium, color = colors.muted, textAlign = TextAlign.Center,
                )
                else -> Column(Modifier.padding(vertical = 6.dp)) {
                    list.take(50).forEachIndexed { i, s ->
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = colors.divider.copy(alpha = 0.5f))
                        SubmissionRow(s)
                    }
                }
            }
        }
    }
}

@Composable
private fun Benefits() {
    val colors = Btmap.colors
    Surface(shape = RoundedCornerShape(24.dp), color = colors.card) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            listOf(
                NovaIcons.Plus to tr("Dodawanie i edycja stacji, z komórkami z Twojej sieci", "Add and edit stations, with cells from your network"),
                NovaIcons.Link to tr("Powiązanie eNB/gNB jednym dotknięciem", "Link an eNB/gNB with one tap"),
                NovaIcons.Camera to tr("Komentarze i zdjęcia masztów", "Comments and photos of masts"),
                NovaIcons.Star to tr("Punkty i poziomy za pomoc w bazie", "Points and levels for helping the database"),
            ).forEach { (icon, text) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        Icon(icon, null, Modifier.size(20.dp), tint = colors.accent)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier) {
    val colors = Btmap.colors
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(colors.cardRaised).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // A word is smaller than the figures beside it, so that it fits in one line.
        val word = value.length > 7
        Text(value, style = if (word) MaterialTheme.typography.titleSmall.copy(lineHeight = MaterialTheme.typography.titleLarge.lineHeight) else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.muted)
    }
}

@Composable
private fun SubmissionRow(s: MySubmission) {
    val colors = Btmap.colors
    val (label, tint) = when (s.status) {
        "APPROVED" -> tr("Przyjęte", "Approved") to colors.good
        "REJECTED" -> tr("Odrzucone", "Rejected") to colors.bad
        "WITHDRAWN" -> tr("Wycofane", "Withdrawn") to colors.muted
        else -> tr("Czeka", "Pending") to colors.poor
    }
    val type = when (s.type) {
        "NEW_STATION" -> tr("Stacja", "Station")
        "NODE_LINK" -> tr("Powiązanie eNB/gNB", "eNB/gNB link")
        "REPORT" -> tr("Uwaga do stacji", "Station report")
        "COMMENT" -> tr("Komentarz", "Comment")
        "CELL" -> tr("Komórka z logu", "Cell from a log")
        "PHOTO" -> tr("Zdjęcie", "Photo")
        "PHOTO_EDIT" -> tr("Zmiana opisu zdjęcia", "Photo caption change")
        "PHOTO_MAIN" -> tr("Zmiana zdjęcia głównego", "Main photo change")
        "PHOTO_DELETE" -> tr("Usunięcie zdjęcia", "Photo deletion")
        "COMMENT_DELETE" -> tr("Usunięcie komentarza", "Comment deletion")
        else -> s.type
    }
    val date = s.createdAt.take(16).replace('T', ' ').split(' ').let { p -> p[0].split('-').reversed().joinToString(".") + (p.getOrNull(1)?.let { " $it" } ?: "") }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(type, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(date, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Text(
            label,
            Modifier.clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.16f)).border(1.dp, tint.copy(alpha = 0.3f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = tint,
        )
    }
}
