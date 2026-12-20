package pl.btmap.mobile.account

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pl.btmap.core.api.BtmapAccount
import pl.btmap.core.api.BtmapUser
import pl.btmap.core.api.SessionStore
import pl.btmap.mobile.i18n.tr
import java.io.ByteArrayOutputStream

/** The btmap.pl session in app-private preferences; the app has backups off, so it never leaves the phone. */
class PrefsSessionStore(context: Context) : SessionStore {
    private val prefs = context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)
    override var token: String?
        get() = prefs.getString("session", null)
        set(value) { prefs.edit().putString("session", value).apply() }
    override var user: String?
        get() = prefs.getString("user", null)
        set(value) { prefs.edit().putString("user", value).apply() }
}

/** Sign-in failed in a way worth telling the user about (cancelling is not one). */
class SignInException(message: String) : Exception(message)

/**
 * Google sign-in through Credential Manager. The ID token is issued for btmap.pl's own (web) client
 * ID, so the server accepts it exactly like a sign-in on the website. Returns null when cancelled.
 */
suspend fun signInWithGoogle(activity: Activity, account: BtmapAccount): BtmapUser? {
    val clientId = runCatching { account.googleClientId() }.getOrElse {
        throw SignInException(tr("Brak połączenia z btmap.pl.", "Cannot reach btmap.pl."))
    } ?: throw SignInException(tr("Logowanie przez Google jest wyłączone na serwerze.", "Google sign-in is turned off on the server."))
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build())
        .build()
    val credential = try {
        CredentialManager.create(activity).getCredential(activity, request).credential
    } catch (e: GetCredentialCancellationException) {
        return null
    } catch (e: NoCredentialException) {
        throw SignInException(tr("Brak konta Google na telefonie.", "No Google account on this phone."))
    } catch (e: GetCredentialException) {
        // "Developer console is not set up correctly" (28444): the app's Android OAuth client is missing.
        val setup = e.message.orEmpty().contains("28444") || e.message.orEmpty().contains("developer console", ignoreCase = true)
        throw SignInException(
            if (setup) tr("Ta wersja aplikacji nie jest jeszcze zarejestrowana w Google (klient OAuth dla Androida).", "This build is not registered with Google yet (Android OAuth client).")
            else tr("Logowanie Google nie powiodło się: ${e.message}", "Google sign-in failed: ${e.message}", "Не вдалося увійти через Google: ${e.message}"),
        )
    }
    if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        throw SignInException(tr("Nieobsługiwany rodzaj logowania.", "Unsupported sign-in type."))
    }
    val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
    return try {
        account.signInWithGoogle(idToken)
    } catch (e: Exception) {
        throw SignInException(e.message ?: e.javaClass.simpleName)
    }
}

/** A picked photo as a JPEG at most [maxSide] px on its longer side, for upload. */
suspend fun loadPhotoJpeg(context: Context, uri: Uri, maxSide: Int = 1920): ByteArray = withContext(Dispatchers.IO) {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val w = info.size.width; val h = info.size.height
        val scale = maxSide.toFloat() / maxOf(w, h)
        if (scale < 1f) decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
        bitmap.recycle()
        out.toByteArray()
    }
}
