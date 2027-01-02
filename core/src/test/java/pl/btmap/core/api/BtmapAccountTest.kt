package pl.btmap.core.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class BtmapAccountTest {
    private class MemoryStore : SessionStore {
        override var token: String? = null
        override var user: String? = null
    }

    /** A tiny HTTP server answering by path; records the Cookie header of each request. */
    private fun serve(answer: (method: String, path: String) -> Pair<Int, Pair<String, String?>>): Pair<String, MutableList<String>> {
        val cookies = mutableListOf<String>()
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    val (method, path) = input.readLine().split(' ').let { it[0] to it[1] }
                    var length = 0
                    var cookie = ""
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", true)) length = line.substringAfter(':').trim().toInt()
                        if (line.startsWith("Cookie:", true)) cookie = line.substringAfter(':').trim()
                    }
                    repeat(length) { input.read() }
                    synchronized(cookies) { cookies += "$method $path $cookie" }
                    val (code, reply) = answer(method, path)
                    val (body, setCookie) = reply
                    val head = "HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\n" +
                        (setCookie?.let { "Set-Cookie: $it\r\n" } ?: "") + "Connection: close\r\n\r\n"
                    sock.getOutputStream().write((head + body).toByteArray())
                }
            }
        }
        return "http://127.0.0.1:${server.localPort}" to cookies
    }

    private val user = """{"id":"u1","email":"a@b.pl","nick":"jurek","role":"ADMIN","points":20,"level":2}"""

    @Test
    fun `google sign-in keeps the session cookie and sends it back`() = runBlocking {
        val (base, seen) = serve { method, path ->
            when {
                path == "/api/auth/google" -> 200 to (user to "btmap_session=abc123; Path=/; HttpOnly")
                path == "/api/auth/me" -> 200 to (user to null)
                path.startsWith("/api/towers/T1/comments") && method == "GET" -> 200 to ("""[{"id":"c1","towerId":"T1","userNick":"jurek","text":"ok","photoUrl":null,"createdAt":"2026-12-19T10:00:00Z"}]""" to null)
                else -> 404 to ("""{"error":"nope"}""" to null)
            }
        }
        val store = MemoryStore()
        val account = BtmapAccount({ base }, store)
        val signed = account.signInWithGoogle("id-token")
        assertEquals("jurek", signed.nick)
        assertEquals("abc123", store.token)
        assertTrue(account.refresh()!!.isAdmin)
        val comments = account.comments("T1")
        assertEquals(1, comments.size)
        assertNull(comments[0].photoUrl)
        assertTrue(seen.any { it.startsWith("GET /api/auth/me") && it.endsWith("btmap_session=abc123") })
    }

    @Test
    fun `profile photos are read and remembered, from btmap only`() = runBlocking {
        var me = """{"id":"u1","nick":"jurek","role":"USER","avatar":"/api/uploads/AVA_1.webp","avatarPending":null}"""
        val (base, _) = serve { _, path ->
            when {
                path == "/api/auth/me" -> 200 to (me to null)
                path.endsWith("/comments") -> 200 to ("""[{"id":"c1","userNick":"ala","userAvatar":"/api/uploads/AVA_2.webp"},{"id":"c2","userNick":"ola","userAvatar":null},{"id":"c3","userNick":"ela","userAvatar":"https://example.org/x.png"}]""" to null)
                else -> 200 to ("""[{"id":"p1","userNick":"ala","url":"/api/uploads/P.webp","userAvatar":"/api/uploads/AVA_2.webp"}]""" to null)
            }
        }
        // Signed in with a version that did not know profile photos yet.
        val store = MemoryStore().apply { token = "abc"; this.user = this@BtmapAccountTest.user }
        val account = BtmapAccount({ base }, store)
        assertNull(account.user.value?.ownAvatar)
        assertEquals("/api/uploads/AVA_1.webp", account.refresh()?.ownAvatar)
        // Known at the next start, before the server answers.
        assertEquals("/api/uploads/AVA_1.webp", BtmapAccount({ base }, store).user.value?.ownAvatar)

        // A new one waits for approval: the owner sees it already.
        me = me.replace("null", "\"/api/uploads/AVA_3.webp\"")
        val waiting = account.refresh()!!
        assertEquals("/api/uploads/AVA_3.webp", waiting.ownAvatar)
        assertEquals("/api/uploads/AVA_1.webp", waiting.avatar)

        assertEquals(listOf("/api/uploads/AVA_2.webp", null, null), account.comments("T1").map { it.userAvatar })
        assertEquals("/api/uploads/AVA_2.webp", account.photos("T1").single().userAvatar)
    }

    @Test
    fun `an expired session signs out locally`() = runBlocking {
        val (base, _) = serve { _, _ -> 401 to ("""{"error":"Zaloguj się"}""" to null) }
        val store = MemoryStore().apply { token = "old"; this.user = this@BtmapAccountTest.user }
        val account = BtmapAccount({ base }, store)
        assertEquals("jurek", account.user.value?.nick)
        assertNull(runCatching { account.refresh() }.getOrNull())
        assertNull(store.token)
        assertNull(account.user.value)
    }
}
