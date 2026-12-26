package pl.btmap.core.diag

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * Unpacks a MediaTek modem recording (`.muxz`), as made by the phone's own DebugLoggerUI: a header,
 * then blocks of up to 64 KB, each `unpacked size (3 bytes) · packed size (3 bytes) · Snappy data`.
 */
object MtkModemLog {

    private val MAGIC = byteArrayOf('M'.code.toByte(), 'U'.code.toByte(), 'Z'.code.toByte(), 0x1A)
    private const val MAX_HEADER = 4096
    private const val MAX_BLOCK = 1 shl 20

    /** Reads the recording to its end and hands every unpacked block to [sink]; returns their number. */
    fun read(input: InputStream, sink: (ByteArray) -> Unit): Int {
        val data = DataInputStream(input.buffered(1 shl 17))
        skipHeader(data)
        var blocks = 0
        val head = ByteArray(6)
        while (true) {
            val first = data.read()
            if (first < 0) return blocks
            head[0] = first.toByte()
            // A recording cut off in the middle of a block is still good up to there.
            try {
                data.readFully(head, 1, 5)
                val size = u24(head, 0)
                val packed = u24(head, 3)
                if (size !in 1..MAX_BLOCK || packed !in 1..MAX_BLOCK * 2) throw IOException("not a block")
                val body = ByteArray(packed)
                data.readFully(body)
                sink(snappy(body, size))
                blocks++
            } catch (e: EOFException) {
                return blocks
            }
        }
    }

    /** The header starts and ends with the magic; its fields in between are not needed. */
    private fun skipHeader(data: DataInputStream) {
        val start = ByteArray(4)
        data.readFully(start)
        if (!start.contentEquals(MAGIC)) throw IOException("not a modem recording")
        var matched = 0
        repeat(MAX_HEADER) {
            val b = data.readByte()
            matched = if (b == MAGIC[matched]) matched + 1 else if (b == MAGIC[0]) 1 else 0
            if (matched == MAGIC.size) return
        }
        throw IOException("modem recording without end of header")
    }

    private fun u24(b: ByteArray, at: Int) =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16)

    /** Snappy block format (github.com/google/snappy, format_description.txt). */
    internal fun snappy(src: ByteArray, expected: Int): ByteArray {
        var i = 0
        fun byte(): Int {
            if (i >= src.size) throw IOException("snappy: data ends too early")
            return src[i++].toInt() and 0xFF
        }
        fun number(bytes: Int): Int {
            var v = 0
            for (k in 0 until bytes) v = v or (byte() shl (8 * k))
            return v
        }
        var size = 0
        var shift = 0
        while (true) {
            val b = byte()
            size = size or ((b and 0x7F) shl shift)
            if (b < 0x80) break
            shift += 7
            if (shift > 28) throw IOException("snappy: bad size")
        }
        if (size != expected) throw IOException("snappy: size $size instead of $expected")
        val out = ByteArray(size)
        var o = 0
        while (i < src.size) {
            val tag = byte()
            if (tag and 3 == 0) {
                var length = tag shr 2
                if (length >= 60) length = number(length - 59)
                length++
                if (length <= 0 || length > src.size - i || length > size - o) throw IOException("snappy: bad literal")
                System.arraycopy(src, i, out, o, length)
                i += length
                o += length
            } else {
                val length: Int
                val offset: Int
                when (tag and 3) {
                    1 -> { length = ((tag shr 2) and 7) + 4; offset = ((tag shr 5) shl 8) or byte() }
                    2 -> { length = (tag shr 2) + 1; offset = number(2) }
                    else -> { length = (tag shr 2) + 1; offset = number(4) }
                }
                if (offset <= 0 || offset > o || length > size - o) throw IOException("snappy: bad copy")
                // The source may overlap what is being written, so byte by byte.
                for (k in 0 until length) out[o + k] = out[o + k - offset]
                o += length
            }
        }
        if (o != size) throw IOException("snappy: block too short")
        return out
    }
}
