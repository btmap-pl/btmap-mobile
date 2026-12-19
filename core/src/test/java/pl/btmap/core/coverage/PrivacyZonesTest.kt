package pl.btmap.core.coverage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

class PrivacyZonesTest {
    private val minute = 60_000L
    // ~111 m per 0.001° of latitude.
    private val home = 52.4192 to 21.3044

    @Test
    fun `the start of a trip is private, the road further on is not`() {
        val z = PrivacyZones(null)
        z.onFix(home.first, home.second, 0)
        assertTrue(z.isPrivate(home.first + 0.0008, home.second, 100))   // ~90 m away
        assertFalse(z.isPrivate(home.first + 0.0015, home.second, 100))  // ~170 m away
        assertTrue(z.isPrivate(home.first + 0.0015, home.second, 200))
        assertFalse(z.isPrivate(home.first + 0.0030, home.second, 300))  // ~330 m away
    }

    @Test
    fun `a long stop at the end of a trip becomes private, a short one does not`() {
        val z = PrivacyZones(null)
        // Drive north, one fix a minute, ~220 m apart.
        for (i in 0..5) z.onFix(52.0 + i * 0.002, 21.0, i * minute)
        val traffic = 52.0 + 5 * 0.002
        z.onFix(traffic, 21.0, 8 * minute) // 3 minutes at the lights
        z.onFix(traffic + 0.002, 21.0, 9 * minute)
        assertFalse(z.isPrivate(traffic, 21.0, 100))
        // Arrive and stay 12 minutes with GPS drifting.
        val stop = traffic + 0.004
        for (i in 0..12) z.onFix(stop + (if (i % 2 == 0) 0.0003 else -0.0003), 21.0, (10 + i) * minute)
        assertTrue(z.isPrivate(stop, 21.0, 100))
        assertEquals(2, z.count) // the trip start and the stop
    }

    @Test
    fun `the same place every day is kept once and survives a restart`() {
        val file = File.createTempFile("private", ".json").apply { delete(); deleteOnExit() }
        val z = PrivacyZones(file)
        z.onFix(home.first, home.second, 0)
        z.onFix(home.first + 0.0002, home.second, 24 * 60 * minute) // next morning, a new trip
        assertEquals(1, z.count)
        z.flush()
        assertTrue(PrivacyZones(file).isPrivate(home.first, home.second, 100))
    }

    @Test
    fun `uploads wait 15 minutes and never include private places`() = runBlocking {
        var now = 100 * minute
        val dir = createTempDir()
        val queue = File(dir, "coverage-queue.json")
        // Three samples measured at t=100 min: at home, 500 m away, and one far away measured later.
        queue.writeText(
            """[{"lat":${home.first},"lng":${home.second},"mcc":"260","mnc":"01","tech":"LTE","band":"1800","rsrp":-90,"t":${now}},""" +
                """{"lat":${home.first + 0.0045},"lng":${home.second},"mcc":"260","mnc":"01","tech":"LTE","band":"1800","rsrp":-95,"t":${now}},""" +
                """{"lat":${home.first + 0.01},"lng":${home.second},"mcc":"260","mnc":"01","tech":"LTE","band":"1800","rsrp":-99,"t":${now + 10 * minute}}]""",
        )
        val recorder = CoverageRecorder(queue) { now }
        recorder.privacy.onFix(home.first, home.second, now)
        val received = mutableListOf<String>()
        // A minimal HTTP server: reads each request body and answers 200.
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { sock ->
                    val input = sock.getInputStream().bufferedReader()
                    var length = 0
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", ignoreCase = true)) length = line.substringAfter(':').trim().toInt()
                    }
                    val body = CharArray(length).also { var read = 0; while (read < length) { val n = input.read(it, read, length - read); if (n < 0) break; read += n } }
                    synchronized(received) { received += String(body) }
                    sock.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{}".toByteArray())
                }
            }
        }
        val base = "http://127.0.0.1:${server.localPort}"
        try {
            assertEquals(0, recorder.upload(base)) // nothing is old enough yet
            now += 16 * minute
            assertEquals(1, recorder.upload(base)) // only the one 500 m away; the one at home is gone
            assertFalse(received.single().contains("\"t\""))   // no timestamps leave the phone
            assertEquals(1, recorder.pending) // the later one still waits
        } finally {
            server.close()
        }
    }
}
