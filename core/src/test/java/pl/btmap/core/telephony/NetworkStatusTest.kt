package pl.btmap.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test
import pl.btmap.core.CellEventLog
import pl.btmap.core.model.NetworkIssue
import pl.btmap.core.model.NetworkIssue.Kind
import pl.btmap.core.telephony.NetworkStatus.Registration
import pl.btmap.core.telephony.NetworkStatus.Service
import pl.btmap.core.telephony.NetworkStatus.Sim

class NetworkStatusTest {

    private fun reg(registered: Boolean, cs: Boolean = true, ps: Boolean = true, searching: Boolean = false, reject: Int = 0, emergency: Boolean = false) =
        Registration(cs, ps, registered, searching, reject, emergency)

    private fun input(
        vararg regs: Registration,
        sim: Sim = Sim.READY,
        service: Service = Service.IN_SERVICE,
        dataSim: Boolean = true,
        roaming: Boolean = false,
        data: Boolean? = true,
        dataRoaming: Boolean? = false,
    ) = NetworkStatus.Input(sim, service, regs.toList(), dataSim, roaming, data, dataRoaming)

    private fun kinds(i: NetworkStatus.Input) = NetworkStatus.issues(i).map { it.kind }

    @Test
    fun `registered with data on is fine`() {
        assertEquals(emptyList<Kind>(), kinds(input(reg(true))))
    }

    @Test
    fun `not registered but emergency calls offered is emergency only`() {
        assertEquals(listOf(Kind.EMERGENCY_ONLY), kinds(input(reg(false, emergency = true), service = Service.OUT_OF_SERVICE)))
        assertEquals(listOf(Kind.EMERGENCY_ONLY), kinds(input(reg(false), service = Service.EMERGENCY_ONLY)))
    }

    @Test
    fun `a rejected registration carries the network's cause`() {
        val issues = NetworkStatus.issues(input(reg(false, reject = 15, emergency = true), service = Service.OUT_OF_SERVICE))
        assertEquals(listOf(NetworkIssue(Kind.REGISTRATION_DENIED, 15), NetworkIssue(Kind.EMERGENCY_ONLY)), issues)
        assertEquals("sieć odrzuciła rejestrację (#15 brak odpowiednich komórek w obszarze)", issues[0].label(english = false))
        assertEquals("network rejected registration (#15 no suitable cells in this area)", issues[0].label(english = true))
        // A cause without a known description still shows its number.
        assertEquals("network rejected registration (#99)", NetworkIssue(Kind.REGISTRATION_DENIED, 99).label(english = true))
    }

    @Test
    fun `searching and no service`() {
        assertEquals(listOf(Kind.SEARCHING), kinds(input(reg(false, searching = true), service = Service.OUT_OF_SERVICE)))
        assertEquals(listOf(Kind.NO_SERVICE), kinds(input(reg(false), service = Service.OUT_OF_SERVICE)))
    }

    @Test
    fun `sim and radio problems come first and alone`() {
        assertEquals(listOf(Kind.SIM_PIN), kinds(input(reg(false, emergency = true), sim = Sim.PIN)))
        assertEquals(listOf(Kind.RADIO_OFF), kinds(input(reg(false), service = Service.POWER_OFF)))
    }

    @Test
    fun `data refused while voice works`() {
        val issues = NetworkStatus.issues(input(reg(true, ps = false), reg(false, cs = false, reject = 7)))
        assertEquals(listOf(NetworkIssue(Kind.DATA_DENIED, 7)), issues)
    }

    @Test
    fun `data settings count only on the data sim`() {
        assertEquals(listOf(Kind.DATA_OFF), kinds(input(reg(true), data = false)))
        assertEquals(emptyList<Kind>(), kinds(input(reg(true), data = false, dataSim = false)))
        assertEquals(listOf(Kind.DATA_ROAMING_OFF), kinds(input(reg(true), roaming = true, dataRoaming = false)))
        assertEquals(emptyList<Kind>(), kinds(input(reg(true), roaming = true, dataRoaming = true)))
    }

    @Test
    fun `no information yet says nothing`() {
        assertEquals(emptyList<Kind>(), kinds(input(service = Service.UNKNOWN)))
    }

    @Test
    fun `issue changes are described for the history`() {
        assertEquals(listOf("⚠ tylko połączenia alarmowe"), CellEventLog.describeIssues(emptyList(), listOf("tylko połączenia alarmowe")))
        assertEquals(listOf("koniec: tylko połączenia alarmowe"), CellEventLog.describeIssues(listOf("tylko połączenia alarmowe"), emptyList()))
    }
}
