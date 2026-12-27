package pl.btmap.mobile.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.api.TowerComment
import pl.btmap.core.api.TowerOperator
import pl.btmap.core.model.Rat
import pl.btmap.core.model.SimState
import pl.btmap.mobile.account.loadPhotoJpeg
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap

/** Operators btmap.pl links eNB/gNB numbers for. */
private val LINKABLE = setOf("Orange", "T-Mobile", "Play", "Plus")

/**
 * What a signed-in user can do with a station: edit it (or add a UKE one to BTMap), link the
 * eNB/gNB the phone is on, and report a problem. Signing in is asked for on the first tap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommunityActions(tower: BtmapTower, op: TowerOperator?, sims: List<SimState>, onEdit: (BtmapTower) -> Unit) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val account = rememberAccount()
    val user by account.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var askSignIn by remember { mutableStateOf<String?>(null) }
    var linking by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var reporting by remember { mutableStateOf(false) }
    fun signedIn(reason: String, action: () -> Unit) {
        if (user != null) action() else { pending = action; askSignIn = reason }
    }

    // eNB/gNB of the cells the phone is on, on this station's network, not linked here yet.
    val nodes = if (op?.name in LINKABLE) sims.filter { it.operator?.btmapName == op?.name }
        .flatMap { s -> s.cells.filter { it.isServing } }
        .mapNotNull { c ->
            val id = c.identity
            val tech = when (id.rat) { Rat.LTE -> "LTE"; Rat.NR -> "5G"; else -> null } ?: return@mapNotNull null
            id.nodeId?.let { tech to it }
        }
        .distinct()
        .filter { (tech, node) -> tower.nodeLinks.none { it.tech == tech && it.nodeId == node } }
    else emptyList()

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CommunityChip(Icons.Outlined.Edit, if (tower.isCommunity) tr("Edytuj stację", "Edit station") else tr("Dodaj do BTMap", "Add to BTMap"), colors.accent) {
            signedIn(tr("Zmiany stacji wysyłasz ze swojego konta btmap.pl.", "Station changes are sent from your btmap.pl account.")) { onEdit(tower) }
        }
        nodes.forEach { (tech, node) ->
            CommunityChip(TowerGlyph, tr("Powiąż ${if (tech == "5G") "gNB" else "eNB"} $node", "Link ${if (tech == "5G") "gNB" else "eNB"} $node", "Зв’язати ${if (tech == "5G") "gNB" else "eNB"} $node"), colors.good) {
                signedIn(tr("Powiązanie trafia do moderacji z Twojego konta.", "The link goes to moderation from your account.")) { linking = tech to node }
            }
        }
        if (tower.isCommunity) CommunityChip(Icons.Outlined.Warning, tr("Zgłoś problem", "Report a problem"), colors.poor) {
            signedIn(tr("Uwagi do stacji wysyłasz ze swojego konta.", "Station reports are sent from your account.")) { reporting = true }
        }
    }

    askSignIn?.let { reason ->
        SignInDialog(reason, onDismiss = { askSignIn = null; pending = null }) {
            askSignIn = null
            pending?.invoke(); pending = null
        }
    }
    linking?.let { (tech, node) ->
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) linking = null },
            containerColor = colors.card,
            title = { Text(tr("Powiązać ${if (tech == "5G") "gNB" else "eNB"} $node?", "Link ${if (tech == "5G") "gNB" else "eNB"} $node?", "Зв’язати ${if (tech == "5G") "gNB" else "eNB"} $node?"), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    tr(
                        "Twój telefon jest teraz na tym ${if (tech == "5G") "gNB" else "eNB"} w sieci ${op?.name}. Po akceptacji moderatora stacja ${tower.stationId ?: ""} będzie rozpoznawana po tym numerze.",
                        "Your phone is on this ${if (tech == "5G") "gNB" else "eNB"} of ${op?.name} now. Once a moderator accepts it, station ${tower.stationId ?: ""} is recognised by this number.",
                        "Ваш телефон зараз на цьому ${if (tech == "5G") "gNB" else "eNB"} мережі ${op?.name}. Після схвалення модератором станція ${tower.stationId ?: ""} розпізнаватиметься за цим номером.",
                    ),
                )
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val message = runCatching { account.linkNode(tower.id, op?.name.orEmpty(), tech, node) }.fold(
                            { if (it == "APPROVED") tr("Powiązano", "Linked") else tr("Wysłano do moderacji", "Sent to moderation") },
                            { it.message ?: it.javaClass.simpleName },
                        )
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        busy = false; linking = null
                    }
                }) { Text(tr("Powiąż", "Link"), fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { linking = null }) { Text(tr("Anuluj", "Cancel")) } },
        )
    }
    if (reporting) ReportDialog(tower) { reporting = false }
}

@Composable
private fun CommunityChip(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(14.dp), color = tint.copy(alpha = 0.12f)) {
        Row(Modifier.padding(start = 12.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = tint)
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ReportDialog(tower: BtmapTower, onDismiss: () -> Unit) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val account = rememberAccount()
    val scope = rememberCoroutineScope()
    var category by remember { mutableStateOf("location") }
    var notes by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val categories = listOf("location" to tr("Położenie", "Location"), "bands" to tr("Pasma", "Bands"), "other" to tr("Inne", "Other"))
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = colors.card,
        title = { Text(tr("Zgłoś problem ze stacją", "Report a problem"), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    categories.forEachIndexed { i, (key, label) ->
                        SegmentedButton(selected = category == key, onClick = { category = key }, shape = SegmentedButtonDefaults.itemShape(i, categories.size), icon = {}) { Text(label) }
                    }
                }
                OutlinedTextField(
                    notes, { notes = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 3,
                    label = { Text(tr("Co jest nie tak? (min. 10 znaków)", "What is wrong? (10+ characters)")) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.divider),
                )
                error?.let { Text(it, color = colors.bad, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && notes.trim().length >= 10, onClick = {
                busy = true; error = null
                scope.launch {
                    try {
                        account.report(tower.id, category, notes.trim())
                        Toast.makeText(context, tr("Dziękujemy, zgłoszenie trafiło do moderacji", "Thank you, the report went to moderation"), Toast.LENGTH_LONG).show()
                        onDismiss()
                    } catch (e: Exception) {
                        error = e.message
                    } finally {
                        busy = false
                    }
                }
            }) { Text(tr("Wyślij", "Send"), fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(tr("Anuluj", "Cancel")) } },
    )
}

/** Comments and photos of a BTMap station, newest first, with a composer at the top. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CommentsTab(tower: BtmapTower) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val account = rememberAccount()
    val user by account.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var comments by remember(tower.id) { mutableStateOf<List<TowerComment>?>(null) }
    var loadError by remember(tower.id) { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    LaunchedEffect(tower.id, reload) {
        comments = try { account.comments(tower.id).also { loadError = null } } catch (e: Exception) { loadError = e.message; comments ?: emptyList() }
    }
    var text by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<Uri?>(null) }
    var sending by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<TowerComment?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) photo = uri }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val photos = comments.orEmpty().mapNotNull { it.photoUrl }
        if (photos.isNotEmpty()) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                photos.forEach { url ->
                    AsyncImage(
                        model = account.absoluteUrl(url), contentDescription = tr("Zdjęcie stacji", "Station photo"),
                        modifier = Modifier.size(120.dp).clip(RoundedCornerShape(18.dp)).background(colors.cardRaised).clickable { viewing = url },
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }

        // Composer.
        Surface(shape = RoundedCornerShape(24.dp), color = colors.cardRaised) {
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                if (user == null) {
                    Text(tr("Zaloguj się, aby komentować i dodawać zdjęcia.", "Sign in to comment and add photos."), style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    Spacer(Modifier.height(12.dp))
                    GoogleSignInButton()
                } else {
                    OutlinedTextField(
                        text, { text = it.take(2000) }, Modifier.fillMaxWidth(), minLines = 2,
                        placeholder = { Text(tr("Napisz komentarz…", "Write a comment…")) },
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.divider),
                    )
                    photo?.let { uri ->
                        Spacer(Modifier.height(10.dp))
                        Box {
                            AsyncImage(uri, null, Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(26.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).clickable { photo = null },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Outlined.Close, tr("Usuń zdjęcie", "Remove photo"), tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            shape = RoundedCornerShape(14.dp), color = colors.accent.copy(alpha = 0.12f),
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(PhotoGlyph, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (photo == null) tr("Dodaj zdjęcie", "Add photo") else tr("Zmień zdjęcie", "Change photo"), style = MaterialTheme.typography.labelLarge, color = colors.accent, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Text(tr(if (photo != null) "+15 pkt po akceptacji" else "+5 pkt po akceptacji", if (photo != null) "+15 pts once approved" else "+5 pts once approved"), style = MaterialTheme.typography.labelSmall, color = colors.muted)
                        Spacer(Modifier.width(10.dp))
                        FilledIconButton(
                            enabled = !sending && (text.isNotBlank() || photo != null),
                            onClick = {
                                sending = true; sendError = null
                                scope.launch {
                                    try {
                                        val jpeg = photo?.let { loadPhotoJpeg(context, it) }
                                        val added = account.addComment(tower.id, text.trim(), jpeg)
                                        comments = listOf(added) + comments.orEmpty()
                                        if (added.isPending) Toast.makeText(context, tr("Komentarz czeka na akceptację administratora", "The comment is awaiting approval"), Toast.LENGTH_LONG).show()
                                        text = ""; photo = null
                                        runCatching { account.refresh() }
                                    } catch (e: Exception) {
                                        sendError = e.message ?: e.javaClass.simpleName
                                    } finally {
                                        sending = false
                                    }
                                }
                            },
                        ) {
                            if (sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            else Icon(Icons.Outlined.Send, tr("Wyślij", "Send"))
                        }
                    }
                    sendError?.let { Spacer(Modifier.height(8.dp)); Text(it, color = colors.bad, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        val list = comments
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            list.isEmpty() -> Text(
                loadError ?: tr("Nikt jeszcze nie skomentował tej stacji.", "Nobody has commented on this station yet."),
                Modifier.fillMaxWidth().padding(vertical = 16.dp), color = colors.muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            else -> list.forEach { c ->
                CommentCard(c, canDelete = user?.let { it.nick == c.userNick || it.isAdmin } == true, onPhoto = { viewing = it }, onDelete = { deleting = c })
            }
        }
    }

    viewing?.let { url ->
        Dialog(onDismissRequest = { viewing = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { viewing = null }, contentAlignment = Alignment.Center) {
                AsyncImage(account.absoluteUrl(url), tr("Zdjęcie stacji", "Station photo"), Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
                IconButton(onClick = { viewing = null }, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                    Icon(Icons.Outlined.Close, tr("Zamknij", "Close"), tint = Color.White)
                }
            }
        }
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = colors.card,
            title = { Text(tr("Usunąć komentarz?", "Delete the comment?"), fontWeight = FontWeight.Bold) },
            text = { Text(tr("Komentarz${if (c.photoUrl != null) " i zdjęcie" else ""} znikną na stałe.", "The comment${if (c.photoUrl != null) " and photo" else ""} will be gone for good.", "Коментар${if (c.photoUrl != null) " і фото" else ""} буде видалено назавжди.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { account.deleteComment(tower.id, c.id) }
                            .onSuccess { note ->
                                if (note != null) Toast.makeText(context, note, Toast.LENGTH_LONG).show()
                                else comments = comments.orEmpty().filter { it.id != c.id }
                            }
                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                    }
                }) { Text(tr("Usuń", "Delete"), color = colors.bad) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Anuluj", "Cancel")) } },
        )
    }
}

@Composable
private fun CommentCard(c: TowerComment, canDelete: Boolean, onPhoto: (String) -> Unit, onDelete: () -> Unit) {
    val colors = Btmap.colors
    val account = rememberAccount()
    Surface(shape = RoundedCornerShape(22.dp), color = colors.cardRaised) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(colors.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
                    Text(c.userNick.take(1).uppercase(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black, color = colors.accent)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.userNick, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        c.createdAt.take(10).split('-').reversed().joinToString(".") + if (c.isPending) tr(" · czeka na akceptację", " · awaiting approval") else "",
                        style = MaterialTheme.typography.labelSmall, color = if (c.isPending) Color(0xFFB7791F) else colors.muted,
                    )
                }
                if (canDelete) IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, tr("Usuń", "Delete"), tint = colors.faint) }
            }
            if (c.text.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(c.text, style = MaterialTheme.typography.bodyMedium)
            }
            c.photoUrl?.let { url ->
                Spacer(Modifier.height(10.dp))
                AsyncImage(
                    account.absoluteUrl(url), tr("Zdjęcie stacji", "Station photo"),
                    Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(16.dp)).background(colors.card).clickable { onPhoto(url) },
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

private fun glyph(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(androidx.compose.ui.graphics.vector.addPathNodes(path), fill = androidx.compose.ui.graphics.SolidColor(Color.Black))
    .build()

private val PhotoGlyph = glyph("AddPhoto", "M19,7v2.99s-1.99,0.01 -2,0L17,7h-3s0.01,-1.99 0,-2h3L17,2h2v3h3v2h-3zM16,11L16,8h-3L13,5L5,5c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2v-8h-3zM5,19l3,-4 2,3 3,-4 4,5L5,19z")
private val TowerGlyph = glyph("CellTower", "M7.3,14.7l1.2,-1.2c-1,-1 -1.5,-2.3 -1.5,-3.5c0,-1.3 0.5,-2.6 1.5,-3.5L7.3,5.3c-1.3,1.3 -2,3 -2,4.7S6,13.4 7.3,14.7zM19.1,2.9l-1.2,1.2c1.6,1.6 2.4,3.8 2.4,5.9c0,2.1 -0.8,4.3 -2.4,5.9l1.2,1.2c2,-2 2.9,-4.5 2.9,-7.1C22,7.4 21,4.9 19.1,2.9zM6.1,4.1L4.9,2.9C3,4.9 2,7.4 2,10c0,2.6 1,5.1 2.9,7.1l1.2,-1.2c-1.6,-1.6 -2.4,-3.8 -2.4,-5.9C3.7,7.9 4.5,5.7 6.1,4.1zM16.7,14.7c1.3,-1.3 2,-3 2,-4.7c-0.1,-1.7 -0.7,-3.4 -2,-4.7l-1.2,1.2c1,1 1.5,2.3 1.5,3.5c0,1.3 -0.5,2.6 -1.5,3.5L16.7,14.7zM14.5,10c0,-1.38 -1.12,-2.5 -2.5,-2.5S9.5,8.62 9.5,10c0,0.76 0.34,1.42 0.87,1.88L7,22h2l0.67,-2h4.67L15,22h2l-3.37,-10.12C14.16,11.42 14.5,10.76 14.5,10zM10.33,18L12,13l1.67,5H10.33z")
