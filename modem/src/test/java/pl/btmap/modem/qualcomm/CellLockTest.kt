package pl.btmap.modem.qualcomm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.btmap.core.model.Rat

class CellLockTest {
    private fun lte(channel: Int, pci: Int?) = LockCell(Rat.LTE, channel, pci)
    private fun nr(channel: Int, pci: Int?, band: Int? = 78, scs: Int = 30) = LockCell(Rat.NR, channel, pci, band, scs)
    private fun mask(band: Int) = ByteArray(64).also { it[(band - 1) / 8] = (1 shl (band - 1) % 8).toByte() }.joinToString("") { "%02x".format(it) }

    @Test fun lteCellsOnDifferentChannels() {
        val (lte, nr) = CellLock.arguments(listOf(lte(1300, 236), lte(71000, 12)))
        assertEquals("010d00" + "02" + "ec00" + "14050000" + "0c00" + "58150100" + "10010001", lte)
        assertEquals("-", nr)
    }

    @Test fun oneNrCell() {
        val (lte, nr) = CellLock.arguments(listOf(nr(426970, 236, 1, 15)))
        assertEquals("-", lte)
        assertEquals("010400" + "00000000" + "104a00" + "ec00" + "00000000" + "da830600" + mask(1), nr)
    }

    @Test fun severalNrCells() {
        val (_, nr) = CellLock.arguments(listOf(nr(640000, 5), nr(640000, 6), nr(426970, 236, 1, 15)))
        val a = "02" + "0500" + "0600" + "0200" + "00c40900" + mask(78)
        val b = "01" + "ec00" + "0100" + "da830600" + mask(1)
        assertEquals("010400" + "03000000" + "129500" + "02" + a + b, nr)
    }

    @Test fun nrChannelOnly() {
        assertEquals("010400" + "01000000" + "110900" + "01" + "00c40900" + "01000000", CellLock.arguments(listOf(nr(640000, null))).second)
    }

    @Test fun whatIsSentIsReadBack() {
        // The modem gives the 5G lists back under numbers one higher.
        fun back(cells: List<LockCell>): ModemLock? {
            val (lte, nr) = CellLock.arguments(cells)
            val l = if (lte == "-") "100100" + "00" else "10" + lte.substring(2, lte.length - 8)
            val n = if (nr == "-") "100400" + "02000000" else "10" + nr.substring(2, 14) + "%02x".format(nr.substring(14, 16).toInt(16) + 1) + nr.substring(16)
            return CellLock.parse("0045 0 0 02040000000000\n015a 0 0 02040000000000$l\n010f 0 0 02040000000000$n\n")
        }
        for (cells in listOf(
            listOf(lte(1300, 236), lte(71000, 12)),
            listOf(nr(426970, 236, 1, 15)),
            listOf(lte(1300, 1), nr(640000, 5), nr(640000, 6), nr(426970, 236, 1, 15)),
            listOf(nr(640000, null, null)),
        )) assertEquals(cells, back(cells)?.cells)
    }

    @Test fun shortChannelsOfOlderModems() {
        val lock = CellLock.parse("015a 1 71 02040001004700\n00d7 0 0 02040000000000100500010c005815\n010f 1 71 02040001004700")!!
        assertTrue(lock.shortChannels)
        assertTrue(lock.holds(lte(71000, 12)))
        assertFalse(lock.holds(lte(71000, 13)))
        assertFalse(lock.holds(nr(5464, 12)))
    }

    @Test fun nothingLockedAndNothingSaid() {
        assertEquals(emptyList<LockCell>(), CellLock.parse("015a 0 0 02040000000000\n010f 0 0 0204000000000010040002000000")!!.cells)
        assertNull(CellLock.parse("no QRTR socket: Permission denied"))
        assertNull(CellLock.parse("015a 1 1 02040001000100\n010f 1 1 02040001000100"))
        // Cut short: nothing is made up.
        assertEquals(emptyList<LockCell>(), CellLock.parse("015a 0 0 100400020c0058")!!.cells)
    }

    @Test fun theLastAnswerCounts() {
        val before = "015a 0 0 100700010c0014050000"
        assertEquals(1, CellLock.parse(before)!!.cells.size)
        assertEquals(0, CellLock.parse("$before\n00d8 0 0 02040000000000\n015a 0 0 10010000")!!.cells.size)
    }

    @Test fun listsThatCannotBeLocked() {
        assertEquals(LockProblem.EMPTY, CellLock.problem(emptyList()))
        assertEquals(LockProblem.LTE_NEEDS_PCI, CellLock.problem(listOf(lte(1300, null))))
        assertEquals(LockProblem.WRONG_NUMBER, CellLock.problem(listOf(lte(1300, 504))))
        assertEquals(LockProblem.WRONG_NUMBER, CellLock.problem(listOf(lte(-1, 5))))
        assertEquals(LockProblem.WRONG_NUMBER, CellLock.problem(listOf(LockCell(Rat.WCDMA, 10564, 5))))
        assertEquals(LockProblem.WRONG_NUMBER, CellLock.problem(listOf(nr(640000, 1008))))
        assertEquals(LockProblem.NR_NEEDS_BAND, CellLock.problem(listOf(nr(640000, 5, null))))
        assertEquals(LockProblem.NR_MIXED, CellLock.problem(listOf(nr(640000, 5), nr(640000, null))))
        assertEquals(LockProblem.TOO_MANY, CellLock.problem(List(9) { nr(640000, it) }))
        assertEquals(LockProblem.TOO_MANY, CellLock.problem(List(61) { lte(1300, it) }))
        assertNull(CellLock.problem(List(60) { lte(1300, it) } + List(8) { nr(640000, it) }))
    }

    @Test fun usualSpacing() {
        assertEquals(listOf(15, 15, 30, 30, 120), listOf(1, 28, 78, 38, 258).map(CellLock::usualScs))
    }
}
