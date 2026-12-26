package pl.btmap.modem.mediatek

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Unpacks a MediaTek modem recording (`.muxz`), as made by the phone's own DebugLoggerUI: a header,
 * then blocks of up to 256 KB, each `unpacked size (3 bytes) · packed size (3 bytes) · Snappy data`.
 * Every few megabytes there is a 32-byte mark between two blocks.
 */
object MtkLogFile {

    private val MAGIC = byteArrayOf('M'.code.toByte(), 'U'.code.toByte(), 'Z'.code.toByte(), 0x1A)
    private const val MAX_HEADER = 4096
    private const val MAX_BLOCK = 1 shl 20
    /** Both sizes in front of a block. */
    private const val HEAD = 6

    /** Reads the recording to its end and hands every unpacked block to [sink]; returns their number. */
    fun read(input: InputStream, sink: (ByteArray) -> Unit): Int {
        val data = DataInputStream(input.buffered(1 shl 17))
        skipHeader(data)
        return readPart(data, sink)
    }

    /**
     * Reads a piece of a recording, which may start and end in the middle of a block. Whatever is not
     * a block is skipped byte by byte until one starts that unpacks to the size it announces.
     */
    fun readPart(input: InputStream, sink: (ByteArray) -> Unit): Int {
        var buffer = ByteArray(1 shl 19)
        var at = 0
        var end = 0
        var blocks = 0

        /** Makes [count] bytes from [at] on available; false when the input has fewer. */
        fun need(count: Int): Boolean {
            if (end - at >= count) return true
            if (at + count > buffer.size) {
                val target = if (count > buffer.size) ByteArray(maxOf(count, buffer.size * 2)) else buffer
                System.arraycopy(buffer, at, target, 0, end - at)
                buffer = target
                end -= at
                at = 0
            }
            while (end - at < count) {
                val n = input.read(buffer, end, buffer.size - end)
                if (n < 0) return false
                end += n
            }
            return true
        }

        while (need(HEAD + 1)) {
            val size = u24(buffer, at)
            val packed = u24(buffer, at + 3)
            // Snappy never makes a block longer than this, and repeats the size at its start.
            val plausible = size in 1..MAX_BLOCK && packed in 1..size + size / 6 + 32 &&
                buffer[at + HEAD] == (if (size < 0x80) size else size and 0x7F or 0x80).toByte()
            val block = if (!plausible || !need(HEAD + packed)) null else try {
                snappy(buffer.copyOfRange(at + HEAD, at + HEAD + packed), size)
            } catch (e: IOException) {
                null
            }
            if (block == null) {
                at++
            } else {
                at += HEAD + packed
                blocks++
                sink(block)
            }
        }
        return blocks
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
