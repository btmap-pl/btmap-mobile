package pl.btmap.modem.mediatek

/** One record of the modem's trace: [size] bytes of [data] from [from], without the header. */
class MtkRecord(val id: Int, /** SIM slot the record is about; null when the modem does not say. */ val slot: Int?, private val data: ByteArray, private val from: Int, val size: Int) {

    val version: Int get() = byte(0)

    fun byte(at: Int): Int = data[from + at].toInt() and 0xFF

    fun signedByte(at: Int): Int = data[from + at].toInt()

    fun short(at: Int): Int = byte(at) or (byte(at + 1) shl 8)

    fun signedShort(at: Int): Int = short(at).toShort().toInt()

    fun int(at: Int): Int = short(at) or (short(at + 2) shl 16)

    /** [count] bits from bit [bit] after byte [base], least significant first. */
    fun bits(base: Int, bit: Int, count: Int): Int {
        var v = 0
        for (k in 0 until count) {
            val b = bit + k
            v = v or (((byte(base + (b shr 3)) shr (b and 7)) and 1) shl k)
        }
        return v
    }
}

/**
 * Finds the wanted records in an unpacked modem recording, fed in pieces of any size.
 *
 * A record's header is 20 bytes: type/version 0x11, size (24 bit), the SIM as a bit mask in bits 4–5 of
 * the next byte, id, then the id and size + 10 once more, and a clock. Both copies have to agree.
 */
class MtkTrace(private val wanted: Set<Int>, private val sink: (MtkRecord) -> Boolean) {
    private var tail = ByteArray(0)

    /** Records that were read, and those that did not add up. */
    var records = 0
        private set
    var rejected = 0
        private set

    fun feed(chunk: ByteArray) {
        val data = if (tail.isEmpty()) chunk else tail + chunk
        var keepFrom = maxOf(0, data.size - HEADER + 1)
        var at = 0
        while (at <= data.size - HEADER) {
            val id = recordId(data, at)
            if (id == 0) { at++; continue }
            val size = u16(data, at + 1)
            if (at + size > data.size) {
                // The rest of this record comes with the next chunk.
                keepFrom = at
                break
            }
            val slot = when ((u8(data, at + 4) shr 4) and 3) { 1 -> 0; 2 -> 1; else -> null }
            if (sink(MtkRecord(id, slot, data, at + HEADER, size - HEADER))) { records++; at += size } else { rejected++; at++ }
        }
        tail = data.copyOfRange(keepFrom, data.size)
    }

    private fun recordId(d: ByteArray, at: Int): Int {
        if (d[at].toInt() != 0x11 || d[at + 3].toInt() != 0) return 0
        val id = u16(d, at + 6)
        if (id !in wanted) return 0
        val size = u16(d, at + 1)
        val again = size + 10
        if (size <= HEADER || u8(d, at + 9) != again and 0xFF || u16(d, at + 10) != id + (again shr 8)) return 0
        return id
    }

    private fun u8(d: ByteArray, at: Int) = d[at].toInt() and 0xFF
    private fun u16(d: ByteArray, at: Int) = u8(d, at) or (u8(d, at + 1) shl 8)

    private companion object { const val HEADER = 20 }
}
