package pl.btmap.core.telephony

import pl.btmap.core.model.Cell

/** Joins the cells Android lists with those read from the modem's own log, where the phone lets it be read. */
object ModemCells {

    private fun place(c: Cell) = Triple(c.rat, c.identity.channel, c.identity.physicalId)

    /**
     * [listed] stays as it is, with the quality figures Android left out (it gives neighbours no SINR, or 0)
     * filled in; cells only the modem knows of are added after it.
     */
    fun merge(listed: List<Cell>, measured: List<Cell>): List<Cell> {
        if (measured.isEmpty()) return listed
        val byPlace = measured.associateBy(::place)
        val known = listed.mapTo(HashSet(), ::place)
        // Listed without a channel, a cell may be any of those with its PCI.
        val vague = listed.filter { it.identity.channel == null }.mapTo(HashSet()) { it.rat to it.identity.physicalId }
        return listed.map { c ->
            val m = byPlace[place(c)]?.signal ?: return@map c
            val s = c.signal
            c.copy(signal = s.copy(snr = s.snr?.takeIf { it != 0 } ?: m.snr ?: s.snr, rsrq = s.rsrq ?: m.rsrq))
        } + byPlace.values.filter { place(it) !in known && (it.rat to it.identity.physicalId) !in vague }
    }
}
