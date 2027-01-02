package pl.btmap.core.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Where the btmap.pl session token is kept between app starts (app-private storage). */
interface SessionStore {
    var token: String?
    var user: String?
}

/** A profile photo's address. Only photos kept by btmap.pl are shown, never an address from elsewhere. */
private fun JSONObject.avatar(key: String): String? = optString(key).takeIf { it.startsWith("/api/uploads/") }

data class BtmapUser(
    val id: String, val email: String?, val nick: String, val role: String, val points: Int, val level: Int, val inRanking: Boolean = false,
    val avatar: String? = null,
    /** A new profile photo an administrator has not approved yet: only its owner sees it. */
    val avatarPending: String? = null,
) {
    val isAdmin: Boolean get() = role == "ADMIN"
    /** The photo the owner of the account sees. */
    val ownAvatar: String? get() = avatarPending ?: avatar

    fun toJson(): String = JSONObject().put("id", id).put("email", email).put("nick", nick).put("role", role).put("points", points).put("level", level).put("inRanking", inRanking)
        .put("avatar", avatar).put("avatarPending", avatarPending).toString()

    companion object {
        fun parse(o: JSONObject) = BtmapUser(
            id = o.getString("id"),
            email = o.optString("email").takeIf { it.isNotBlank() && it != "null" },
            nick = o.optString("nick"),
            role = o.optString("role").ifBlank { "USER" },
            points = o.optInt("points"),
            level = o.optInt("level", 1),
            inRanking = o.optBoolean("inRanking"),
            avatar = o.avatar("avatar"),
            avatarPending = o.avatar("avatarPending"),
        )
    }
}

data class TowerComment(
    val id: String, val towerId: String, val userNick: String, val text: String, val photoUrl: String?, val createdAt: String,
    /** "PENDING" while an administrator has not approved it (only its author sees it then). */
    val status: String = "APPROVED",
    /** The author's profile photo. */
    val userAvatar: String? = null,
) {
    val isPending: Boolean get() = status == "PENDING"
}

/** A station photo: [takenAt] is the month it was taken ("2026-08"), as its author gave it. */
data class TowerPhoto(
    val id: String,
    val towerId: String,
    val userNick: String,
    val url: String,
    val caption: String?,
    val createdAt: String,
    val takenAt: String?,
    val isMain: Boolean,
    /** "PENDING" while an administrator has not approved it (only its author sees it then). */
    val status: String = "APPROVED",
    /** What the server says about the change, e.g. that it waits for an administrator. */
    val note: String? = null,
    /** The author's profile photo. */
    val userAvatar: String? = null,
) {
    val isPending: Boolean get() = status == "PENDING"
}

data class MySubmission(val id: String, val type: String, val status: String, val createdAt: String)

/**
 * The signed-in side of btmap.pl: Google sign-in, comments with photos and submissions (new
 * stations, edits, eNB/gNB links, reports). The server keeps the session in a cookie, which is
 * sent back by hand here.
 */
class BtmapAccount(private val baseUrl: () -> String, private val store: SessionStore) {
    private val _user = MutableStateFlow(store.user?.let { runCatching { BtmapUser.parse(JSONObject(it)) }.getOrNull() })
    /** The signed-in user, or null. Known offline too (remembered from the last check). */
    val user: StateFlow<BtmapUser?> = _user.asStateFlow()

    val isSignedIn: Boolean get() = store.token != null

    /** Google OAuth client the server verifies tokens for; null when Google sign-in is off. */
    suspend fun googleClientId(): String? =
        request("GET", "/api/auth/config").optString("googleClientId").takeIf { it.isNotBlank() && it != "null" }

    /** Signs in with a Google ID token (issued for the server's client ID). */
    suspend fun signInWithGoogle(idToken: String): BtmapUser {
        val o = request("POST", "/api/auth/google", JSONObject().put("credential", idToken), keepSession = true)
        return remember(BtmapUser.parse(o))
    }

    /** Re-reads the account (points, role); signs out locally when the session has expired. */
    suspend fun refresh(): BtmapUser? {
        if (store.token == null) return null
        val o = requestAny("GET", "/api/auth/me")
        if (o !is JSONObject) { forget(); return null }
        return remember(BtmapUser.parse(o))
    }

    suspend fun signOut() {
        runCatching { request("POST", "/api/auth/logout", JSONObject()) }
        forget()
    }

    suspend fun comments(towerId: String): List<TowerComment> =
        (requestAny("GET", "/api/towers/${enc(towerId)}/comments") as? JSONArray).objects().map(::comment)

    /** Adds a comment; [imageJpeg] is sent as a data URL and stored by the server as WebP. */
    suspend fun addComment(towerId: String, text: String, imageJpeg: ByteArray?): TowerComment {
        val body = JSONObject().put("text", text)
        if (imageJpeg != null) body.put("imageBase64", "data:image/jpeg;base64," + android.util.Base64.encodeToString(imageJpeg, android.util.Base64.NO_WRAP))
        return comment(request("POST", "/api/towers/${enc(towerId)}/comments", body, timeoutMs = 180_000))
    }

    /** Deletes a comment; returns a note when the deletion waits for an administrator instead. */
    suspend fun deleteComment(towerId: String, commentId: String): String? =
        request("DELETE", "/api/towers/${enc(towerId)}/comments/${enc(commentId)}").takeIf { it.optBoolean("pending") }?.optString("message")

    /** The station's photos, the main one first. Public: no account needed. */
    suspend fun photos(towerId: String): List<TowerPhoto> =
        (requestAny("GET", "/api/towers/${enc(towerId)}/photos") as? JSONArray).objects().map(::photo)

    suspend fun addPhoto(towerId: String, jpeg: ByteArray, caption: String, takenAt: String?, makeMain: Boolean = false): TowerPhoto {
        val body = JSONObject()
            .put("makeMain", makeMain)
            .put("imageBase64", "data:image/jpeg;base64," + android.util.Base64.encodeToString(jpeg, android.util.Base64.NO_WRAP))
            .put("caption", caption)
            .put("takenAt", takenAt ?: JSONObject.NULL)
        return photo(request("POST", "/api/towers/${enc(towerId)}/photos", body, timeoutMs = 180_000))
    }

    /** Edits the caption and the month taken (POST: Android's HTTP client has no PATCH). */
    suspend fun editPhoto(towerId: String, photoId: String, caption: String, takenAt: String?): TowerPhoto =
        photo(request("POST", "/api/towers/${enc(towerId)}/photos/${enc(photoId)}", JSONObject().put("caption", caption).put("takenAt", takenAt ?: "")))

    suspend fun setMainPhoto(towerId: String, photoId: String): TowerPhoto =
        photo(request("POST", "/api/towers/${enc(towerId)}/photos/${enc(photoId)}/main", JSONObject()))

    /** Deletes a photo; returns a note when the deletion waits for an administrator instead. */
    suspend fun deletePhoto(towerId: String, photoId: String): String? =
        request("DELETE", "/api/towers/${enc(towerId)}/photos/${enc(photoId)}").takeIf { it.optBoolean("pending") }?.optString("message")

    /** Session for coverage uploads: only when the user chose to be counted in the ranking. */
    val rankingSession: String? get() = store.token?.takeIf { _user.value?.inRanking == true }

    /** Shows or hides the user in the public ranking of contributors. */
    suspend fun setRanking(on: Boolean): BtmapUser =
        remember(BtmapUser.parse(request("POST", "/api/my/ranking", JSONObject().put("enabled", on))))

    /** Stores a route on the user's account (see [pl.btmap.core.track.RouteUploader.encode]). */
    suspend fun uploadTrip(body: JSONObject) {
        request("POST", "/api/tracks", body, timeoutMs = 60_000)
    }

    suspend fun mySubmissions(): List<MySubmission> =
        (requestAny("GET", "/api/my/submissions") as? JSONArray).objects().map {
            MySubmission(it.optString("id"), it.optString("type"), it.optString("status"), it.optString("createdAt"))
        }

    /** Sends a station (new, or an update of [StationDraft.sourceTowerId]) to moderation. Returns the status. */
    suspend fun submitStation(draft: StationDraft): String =
        request("POST", "/api/submit", JSONObject().put("type", "NEW_STATION").put("data", draft.toJson()), timeoutMs = if (draft.photos.isEmpty()) 15_000 else 180_000).optString("status")

    /** Links an eNB (LTE) or gNB (5G) to a BTMap station. */
    suspend fun linkNode(towerId: String, operator: String, tech: String, nodeId: Long, notes: String = ""): String =
        request(
            "POST", "/api/submit",
            JSONObject().put("type", "NODE_LINK").put("data", JSONObject().put("towerId", towerId).put("operator", operator).put("tech", tech).put("nodeId", nodeId).put("notes", notes)),
        ).optString("status")

    /** Reports a problem with a station: category "location", "bands" or "other". */
    suspend fun report(towerId: String, category: String, notes: String): String =
        request(
            "POST", "/api/submit",
            JSONObject().put("type", "REPORT").put("data", JSONObject().put("towerId", towerId).put("category", category).put("notes", notes)),
        ).optString("status")

    fun absoluteUrl(path: String): String = if (path.startsWith("http")) path else baseUrl().trimEnd('/') + path

    private fun remember(user: BtmapUser): BtmapUser {
        store.user = user.toJson()
        _user.value = user
        return user
    }

    private fun forget() {
        store.token = null
        store.user = null
        _user.value = null
    }

    private fun photo(o: JSONObject) = TowerPhoto(
        id = o.optString("id"),
        towerId = o.optString("towerId"),
        userNick = o.optString("userNick"),
        url = o.optString("url"),
        caption = o.optString("caption").takeIf { it.isNotBlank() && it != "null" },
        createdAt = o.optString("createdAt"),
        takenAt = o.optString("takenAt").takeIf { it.matches(Regex("\\d{4}-\\d{2}")) },
        isMain = o.optBoolean("isMain") || o.optInt("isMain") == 1,
        status = o.optString("status").ifBlank { "APPROVED" },
        note = o.optString("note").takeIf { it.isNotBlank() && it != "null" },
        userAvatar = o.avatar("userAvatar"),
    )

    private fun comment(o: JSONObject) = TowerComment(
        id = o.optString("id"),
        towerId = o.optString("towerId"),
        userNick = o.optString("userNick"),
        text = o.optString("text").takeIf { it != "null" }.orEmpty(),
        photoUrl = o.optString("photoUrl").takeIf { it.isNotBlank() && it != "null" },
        createdAt = o.optString("createdAt"),
        status = o.optString("status").ifBlank { "APPROVED" },
        userAvatar = o.avatar("userAvatar"),
    )

    private suspend fun request(method: String, path: String, body: JSONObject? = null, keepSession: Boolean = false, timeoutMs: Int = 15_000): JSONObject =
        requestAny(method, path, body, keepSession, timeoutMs) as? JSONObject ?: JSONObject()

    private suspend fun requestAny(method: String, path: String, body: JSONObject? = null, keepSession: Boolean = false, timeoutMs: Int = 15_000): Any? =
        withContext(Dispatchers.IO) {
            val conn = URL(baseUrl().trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 10_000
                conn.readTimeout = timeoutMs
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "BTMap-Mobile")
                store.token?.let { conn.setRequestProperty("Cookie", "btmap_session=$it") }
                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = conn.responseCode
                if (keepSession) {
                    conn.headerFields["Set-Cookie"].orEmpty().firstNotNullOfOrNull { c ->
                        c.split(';').first().trim().takeIf { it.startsWith("btmap_session=") }?.substringAfter('=')
                    }?.let { store.token = it }
                }
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code == 401) forget()
                if (code !in 200..299) {
                    val message = runCatching { JSONObject(text).optString("error") }.getOrNull()
                    throw BtmapApiException(code, message?.takeIf { it.isNotBlank() } ?: "HTTP $code")
                }
                if (text.isBlank()) null else when (text.trimStart().first()) {
                    '[' -> JSONArray(text)
                    '{' -> JSONObject(text)
                    else -> null
                }
            } finally {
                conn.disconnect()
            }
        }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
}

/** One cell of a station submission, in the server's format. */
data class CellDraft(
    val tech: String,
    /** Band code the server's band plan knows: "b3", "n78", "B1" (UMTS), "900 GSM"… */
    val band: String,
    val nodeId: Long? = null,
    val cellId: Long? = null,
    val pci: Int? = null,
    val earfcn: Int? = null,
    val azimuth: Int? = null,
    val tac: Int? = null,
    val lac: Int? = null,
    val mode: String? = null,
    val isIot: Boolean = false,
    val cellType: String = "macro",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("tech", tech); put("band", band); put("isIot", isIot); put("cellType", cellType)
        nodeId?.let { put("nodeId", it) }
        cellId?.let { put("cellId", it) }
        pci?.let { put("pci", it) }
        earfcn?.let { put("earfcn", it) }
        azimuth?.let { put("azimuth", it) }
        tac?.let { put("tac", it) }
        lac?.let { put("lac", it) }
        mode?.let { put("mode", it) }
    }
}

/** A station as sent to moderation: a new one, or an update of [sourceTowerId]. */
data class StationDraft(
    val operator: String,
    val stationId: String,
    val city: String,
    val street: String,
    val province: String,
    val lat: Double,
    val lng: Double,
    val mastType: String = "Nieznany",
    val owner: String = "Nieznany",
    val notes: String = "",
    val editorNote: String = "",
    val cells: List<CellDraft>,
    val sourceTowerId: String? = null,
    /** JPEG photos (at most 10) that join the station once the submission is approved. */
    val photos: List<ByteArray> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("operator", operator)
        put("stationId", stationId.trim())
        put("city", city.trim())
        put("address", listOf(city.trim(), street.trim()).filter { it.isNotEmpty() }.joinToString(", "))
        put("province", province)
        put("lat", lat)
        put("lng", lng)
        put("mastType", mastType)
        put("owner", owner)
        put("backhaul", "Nieznany")
        if (notes.isNotBlank()) put("notes", notes.trim())
        if (editorNote.isNotBlank()) put("editorNote", editorNote.trim())
        val azimuths = cells.mapNotNull { it.azimuth }.distinct().sorted()
        put("azimuths", JSONArray(azimuths))
        put("technologies", JSONArray(cells.map { it.tech }.distinct()))
        put("cells", JSONArray(cells.map { it.toJson() }))
        put("sourceTowerId", sourceTowerId ?: JSONObject.NULL)
        put("photos", JSONArray(photos.take(10).map { JSONObject().put("imageBase64", "data:image/jpeg;base64," + android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)) }))
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
