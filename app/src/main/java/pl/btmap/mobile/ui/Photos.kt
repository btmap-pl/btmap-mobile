package pl.btmap.mobile.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.btmap.core.api.BtmapTower
import pl.btmap.core.api.TowerPhoto
import pl.btmap.mobile.account.loadPhotoJpeg
import pl.btmap.mobile.i18n.tr
import pl.btmap.mobile.ui.theme.Btmap
import java.util.Calendar

private val MONTHS_PL = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")
private val MONTHS_EN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val MONTHS_FULL_PL = listOf("styczeń", "luty", "marzec", "kwiecień", "maj", "czerwiec", "lipiec", "sierpień", "wrzesień", "październik", "listopad", "grudzień")
private val MONTHS_FULL_EN = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

/** "sie 2026" from "2026-08"; the upload month when the author gave none. */
internal fun photoMonth(p: TowerPhoto): String {
    val ym = p.takenAt ?: p.createdAt.take(7)
    val m = ym.drop(5).take(2).toIntOrNull() ?: return ym
    return "${tr(MONTHS_PL[m - 1], MONTHS_EN[m - 1])} ${ym.take(4)}"
}

/** The month a photo was taken, from its EXIF data ("2026-08"), when the file has it. */
private suspend fun exifMonth(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = android.media.ExifInterface(input)
            val raw = exif.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif.getAttribute(android.media.ExifInterface.TAG_DATETIME)
            raw?.takeIf { it.length >= 7 }?.let { "${it.take(4)}-${it.substring(5, 7)}" }?.takeIf { it.matches(Regex("(19|20)\\d{2}-(0[1-9]|1[0-2])")) }
        }
    }.getOrNull()
}

/** The main photo across the top of the station card, with its caption, author and month. */
@Composable
internal fun PhotoHero(photo: TowerPhoto, count: Int, onClick: () -> Unit) {
    val account = rememberAccount()
    Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(26.dp)).background(Btmap.colors.cardRaised).clickable(onClick = onClick)) {
        AsyncImage(account.absoluteUrl(photo.url), photo.caption ?: tr("Zdjęcie stacji", "Station photo"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))))
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            photo.caption?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            Text("@${photo.userNick} · ${photoMonth(photo)}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
        }
        if (count > 1) Text(
            tr("$count zdjęć", "$count photos", "$count фото"),
            Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 5.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
        )
    }
}

/** The station's photos in a two-column grid, with "add photo" first. */
@Composable
internal fun PhotosTab(tower: BtmapTower, photos: List<TowerPhoto>?, onChanged: () -> Unit) {
    val colors = Btmap.colors
    val account = rememberAccount()
    val user by account.user.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf<Uri?>(null) }
    var viewing by remember { mutableStateOf<Int?>(null) }
    var askSignIn by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) adding = uri }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (photos == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp)) }
            return@Column
        }
        val tiles: List<TowerPhoto?> = listOf(null) + photos
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { p ->
                    Box(Modifier.weight(1f)) {
                        if (p == null) AddTile { if (user != null) pick() else askSignIn = true }
                        else PhotoTile(p) { viewing = photos.indexOf(p) }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (photos.isEmpty()) Text(
            tr("Ta stacja nie ma jeszcze zdjęć. Dodaj pierwsze: zostanie zdjęciem głównym.", "This station has no photos yet. Add the first: it becomes the main photo."),
            Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = colors.muted, textAlign = TextAlign.Center,
        )
    }

    adding?.let { uri ->
        PhotoDetailsDialog(tower, newPhoto = uri, existing = null, onDismiss = { adding = null }) { adding = null; onChanged() }
    }
    viewing?.let { start ->
        if (photos != null && photos.isNotEmpty()) PhotoViewer(tower, photos, start.coerceIn(0, photos.lastIndex), onDismiss = { viewing = null }, onChanged = onChanged)
    }
    if (askSignIn) SignInDialog(tr("Zdjęcia dodajesz ze swojego konta btmap.pl.", "Photos are added from your btmap.pl account."), onDismiss = { askSignIn = false }) {
        askSignIn = false; pick()
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    val colors = Btmap.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(colors.accent.copy(alpha = 0.10f))
            .border(1.5.dp, colors.accent.copy(alpha = 0.5f), shape).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Spacer(Modifier.height(10.dp))
        Text(tr("Dodaj zdjęcie", "Add photo"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.accent)
        Text(tr("+15 pkt po akceptacji", "+15 pts once approved"), style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}

@Composable
private fun PhotoTile(p: TowerPhoto, onClick: () -> Unit) {
    val account = rememberAccount()
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)).background(Btmap.colors.cardRaised).clickable(onClick = onClick)) {
        AsyncImage(account.absoluteUrl(p.url), p.caption, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))))
        if (p.isPending) Text(
            tr("Czeka na akceptację", "Awaiting approval"),
            Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFB7791F)).padding(horizontal = 8.dp, vertical = 4.dp),
            color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
        ) else if (p.isMain) Row(
            Modifier.align(Alignment.TopStart).padding(8.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC94D), modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(tr("Główne", "Main"), color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
            p.caption?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(photoMonth(p), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** Full-screen photos with swiping; the caption, author, month and the main-photo star below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoViewer(tower: BtmapTower, photos: List<TowerPhoto>, start: Int, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val account = rememberAccount()
    val user by account.user.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = start) { photos.size }
    var editing by remember { mutableStateOf<TowerPhoto?>(null) }
    var deleting by remember { mutableStateOf<TowerPhoto?>(null) }
    val current = photos.getOrNull(pager.currentPage)
    val canEdit = current != null && user?.let { it.nick == current.userNick || it.isAdmin } == true

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AsyncImage(account.absoluteUrl(photos[page].url), photos[page].caption, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit)
                }
            }
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, tr("Zamknij", "Close"), tint = Color.White) }
                Text("${pager.currentPage + 1} / ${photos.size}", color = Color.White, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (canEdit) {
                    IconButton(onClick = { editing = current }) { Icon(Icons.Outlined.Edit, tr("Edytuj opis", "Edit caption"), tint = Color.White) }
                    IconButton(onClick = { deleting = current }) { Icon(Icons.Outlined.Delete, tr("Usuń", "Delete"), tint = Color.White) }
                }
            }
            current?.let { p ->
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.35f to Color.Black.copy(alpha = 0.85f)))
                        .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 36.dp, bottom = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    p.caption?.let { Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(Btmap.colors.accent), contentAlignment = Alignment.Center) {
                            Text(p.userNick.take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("@${p.userNick}", color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelLarge)
                        Dot()
                        Icon(CameraGlyph, null, tint = Color.White.copy(alpha = 0.75f), modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(photoMonth(p), color = Color.White.copy(alpha = 0.9f), style = MaterialTheme.typography.labelLarge)
                        Dot()
                        if (p.isPending) Text(tr("Czeka na akceptację administratora", "Awaiting approval"), color = Color(0xFFFFC94D), style = MaterialTheme.typography.labelLarge)
                        else Row(
                            // Anyone signed in may propose the main photo (an administrator's choice applies at once).
                            Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = user != null && !p.isMain) {
                                scope.launch {
                                    runCatching { account.setMainPhoto(tower.id, p.id) }
                                        .onSuccess { Toast.makeText(context, it.note ?: tr("Ustawiono jako zdjęcie główne", "Set as the main photo"), Toast.LENGTH_LONG).show(); onChanged() }
                                        .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                                }
                            }.padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(if (p.isMain) Icons.Filled.Star else StarOutline, null, tint = Color(0xFFFFC94D), modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (p.isMain) tr("Główne zdjęcie", "Main photo") else if (user != null) tr("Ustaw jako główne", "Set as main") else tr("Zdjęcie", "Photo"),
                                color = Color(0xFFFFC94D), style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
    editing?.let { p -> PhotoDetailsDialog(tower, newPhoto = null, existing = p, onDismiss = { editing = null }) { editing = null; onChanged() } }
    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Btmap.colors.card,
            title = { Text(tr("Usunąć zdjęcie?", "Delete the photo?"), fontWeight = FontWeight.Bold) },
            text = { Text(tr("Zdjęcie zniknie ze stacji na stałe.", "The photo will be gone from the station for good.")) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        runCatching { account.deletePhoto(tower.id, p.id) }
                            .onSuccess { note ->
                                // A published photo stays until an administrator approves the deletion.
                                Toast.makeText(context, note ?: tr("Zdjęcie usunięte", "Photo deleted"), Toast.LENGTH_LONG).show()
                                if (note == null && photos.size <= 1) onDismiss()
                                onChanged()
                            }
                            .onFailure { Toast.makeText(context, it.message, Toast.LENGTH_LONG).show() }
                    }
                }) { Text(tr("Usuń", "Delete"), color = Btmap.colors.bad) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Anuluj", "Cancel")) } },
        )
    }
}

@Composable
private fun Dot() {
    Text("  ·  ", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelLarge)
}

/**
 * A new photo (its caption, the month taken, read from the file when it has it, and whether it is
 * the main one) or an existing photo's caption and month.
 */
@Composable
private fun PhotoDetailsDialog(tower: BtmapTower, newPhoto: Uri?, existing: TowerPhoto?, onDismiss: () -> Unit, onSaved: () -> Unit) {
    val colors = Btmap.colors
    val context = LocalContext.current
    val account = rememberAccount()
    val scope = rememberCoroutineScope()
    val now = Calendar.getInstance()
    var caption by remember { mutableStateOf(existing?.caption.orEmpty()) }
    var year by remember { mutableStateOf(existing?.takenAt?.take(4)?.toIntOrNull() ?: now.get(Calendar.YEAR)) }
    var month by remember { mutableStateOf(existing?.takenAt?.drop(5)?.toIntOrNull() ?: (now.get(Calendar.MONTH) + 1)) }
    var fromExif by remember { mutableStateOf(false) }
    var main by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(newPhoto) {
        val ym = newPhoto?.let { exifMonth(context, it) } ?: return@LaunchedEffect
        year = ym.take(4).toInt(); month = ym.drop(5).toInt(); fromExif = true
    }
    val future = year > now.get(Calendar.YEAR) || (year == now.get(Calendar.YEAR) && month > now.get(Calendar.MONTH) + 1)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = colors.card,
        title = { Text(if (existing == null) tr("Nowe zdjęcie stacji", "New station photo") else tr("Opis zdjęcia", "Photo details"), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                AsyncImage(
                    newPhoto ?: existing?.url?.let(account::absoluteUrl), null,
                    Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(18.dp)).background(colors.cardRaised),
                    contentScale = ContentScale.Crop,
                )
                OutlinedTextField(
                    caption, { caption = it.take(500) }, Modifier.fillMaxWidth(),
                    label = { Text(tr("Opis (np. wieża przed dowieszeniem Plusa)", "Caption (e.g. the mast before Plus was added)")) },
                    shape = RoundedCornerShape(14.dp), minLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.divider),
                )
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(CameraGlyph, null, tint = colors.muted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Kiedy zrobione", "When it was taken"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (fromExif) Text(tr("z pliku", "from the file"), style = MaterialTheme.typography.labelSmall, color = colors.muted)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MenuField(tr(MONTHS_FULL_PL[month - 1], MONTHS_FULL_EN[month - 1]), Modifier.weight(1.4f), (1..12).map { tr(MONTHS_FULL_PL[it - 1], MONTHS_FULL_EN[it - 1]) }) { month = it + 1; fromExif = false }
                        val years = (now.get(Calendar.YEAR) downTo 2000).toList()
                        MenuField(year.toString(), Modifier.weight(1f), years.map { it.toString() }) { year = years[it]; fromExif = false }
                    }
                    if (future) Text(tr("Ta data jest w przyszłości.", "This date is in the future."), color = colors.bad, style = MaterialTheme.typography.bodySmall)
                }
                if (existing == null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Zdjęcie główne", "Main photo"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(tr("Pokazywane jako pierwsze na karcie stacji", "Shown first on the station card"), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                    Switch(main, { main = it })
                }
                error?.let { Text(it, color = colors.bad, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && !future, onClick = {
                busy = true; error = null
                val takenAt = "%04d-%02d".format(year, month)
                scope.launch {
                    try {
                        val saved = if (existing != null) {
                            account.editPhoto(tower.id, existing.id, caption.trim(), takenAt)
                        } else {
                            // The main-photo wish travels with the photo; it applies once the photo is approved.
                            account.addPhoto(tower.id, loadPhotoJpeg(context, newPhoto!!), caption.trim(), takenAt, makeMain = main)
                                .also { runCatching { account.refresh() } }
                        }
                        Toast.makeText(context, saved.note ?: if (existing != null) tr("Zapisano", "Saved") else tr("Dodano zdjęcie (+15 pkt)", "Photo added (+15 pts)"), Toast.LENGTH_LONG).show()
                        onSaved()
                    } catch (e: Exception) {
                        error = e.message ?: e.javaClass.simpleName
                    } finally {
                        busy = false
                    }
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(if (existing == null) tr("Dodaj", "Add") else tr("Zapisz", "Save"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(tr("Anuluj", "Cancel")) } },
    )
}

@Composable
private fun MenuField(value: String, modifier: Modifier, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(onClick = { open = true }, shape = RoundedCornerShape(14.dp), color = Btmap.colors.cardRaised, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text("▾", color = Btmap.colors.muted)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(i); open = false }) }
        }
    }
}

private fun glyph(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.Black))
    .build()

private val CameraGlyph = glyph("PhotoCamera", "M12,15.2m-3.2,0a3.2,3.2 0,1 1,6.4 0a3.2,3.2 0,1 1,-6.4 0M9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5z")
private val StarOutline = glyph("StarOutline", "M22,9.24l-7.19,-0.62L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21 12,17.27 18.18,21l-1.63,-7.03L22,9.24zM12,15.4l-3.76,2.27 1,-4.28 -3.32,-2.88 4.38,-0.38L12,6.1l1.71,4.04 4.38,0.38 -3.32,2.88 1,4.28L12,15.4z")
