package pl.btmap.core.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pl.btmap.core.model.Plmn
import pl.btmap.core.model.Rat
import pl.btmap.core.radio.CellMath

class NodeKeyTest {
    private val play = Plmn("260", "06")
    private val plus = Plmn("260", "01")

    private fun station(id: String, operator: String, linked: Boolean = false) =
        Station(id, id, "", null, 52.0, 21.0, listOf(operator), emptyList(), linked)

    @Test
    fun `play 5G SA cells measured in Warsaw lead to the eNB of their station`() {
        // NCI recorded on routes, and the eNB BTSearch lists on the mast at that place.
        val seen = mapOf(13140589L to 5133L, 14049315L to 5488L, 12858935L to 5023L, 14228515L to 5558L, 14510115L to 5668L)
        for ((nci, enb) in seen) {
            val key = NodeKey(play, Rat.NR, CellMath.splitNci(nci, play).first)
            assertEquals(NodeKey(play, Rat.LTE, enb), key.lteTwin)
        }
    }

    @Test
    fun `only play 5G has an eNB twin`() {
        assertNull(NodeKey(play, Rat.LTE, 5488).lteTwin)
        assertNull(NodeKey(plus, Rat.NR, 54880).lteTwin)
    }

    @Test
    fun `a look-alike station number is not a match`() {
        // What btmap.pl answers for Play's gNB 55580 and 51330.
        val found = listOf(station("55580", "T-Mobile"), station("GOR1013", "Play"))
        assertNull(BtmapApi.pick(found, NodeKey(play, Rat.NR, 55580)))
        val linked = station("WAR2247", "Play", linked = true)
        assertEquals(linked, BtmapApi.pick(found + linked, NodeKey(play, Rat.NR, 55580)))
        val bt = station("BT24102", "Plus")
        assertEquals(bt, BtmapApi.pick(listOf(station("24102", "T-Mobile"), bt), NodeKey(plus, Rat.LTE, 24102)))
    }
}
