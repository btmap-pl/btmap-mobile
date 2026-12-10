package pl.btmap.core.telephony

import pl.btmap.core.model.NetworkIssue
import pl.btmap.core.model.NetworkIssue.Kind

/**
 * Turns what Android reports about a SIM (SIM state, ServiceState, network registrations, data
 * settings) into [NetworkIssue]s. Kept free of Android types so it can be tested on the JVM.
 */
object NetworkStatus {

    enum class Sim { READY, ABSENT, PIN, PUK, NETWORK_LOCKED, ERROR, UNKNOWN }

    enum class Service { IN_SERVICE, OUT_OF_SERVICE, EMERGENCY_ONLY, POWER_OFF, UNKNOWN }

    /** One cellular (WWAN) registration: circuit-switched (voice/SMS) and/or packet-switched (data). */
    data class Registration(
        val cs: Boolean,
        val ps: Boolean,
        val registered: Boolean,
        val searching: Boolean,
        /** 3GPP reject cause; 0 when the network did not refuse. */
        val rejectCause: Int,
        /** The network offers emergency calls on this registration. */
        val emergency: Boolean,
    )

    data class Input(
        val sim: Sim,
        val service: Service,
        val registrations: List<Registration>,
        val isDataSim: Boolean,
        val roaming: Boolean,
        val dataEnabled: Boolean?,
        val dataRoamingEnabled: Boolean?,
    )

    fun issues(input: Input): List<NetworkIssue> {
        when (input.sim) {
            Sim.ABSENT -> return listOf(NetworkIssue(Kind.SIM_ABSENT))
            Sim.PIN -> return listOf(NetworkIssue(Kind.SIM_PIN))
            Sim.PUK -> return listOf(NetworkIssue(Kind.SIM_PUK))
            Sim.NETWORK_LOCKED -> return listOf(NetworkIssue(Kind.SIM_LOCKED))
            Sim.ERROR -> return listOf(NetworkIssue(Kind.SIM_ERROR))
            Sim.READY, Sim.UNKNOWN -> Unit
        }
        if (input.service == Service.POWER_OFF) return listOf(NetworkIssue(Kind.RADIO_OFF))
        // Without registration info (not delivered yet) nothing can be said.
        if (input.registrations.isEmpty() && input.service == Service.UNKNOWN) return emptyList()

        val regs = input.registrations
        val out = mutableListOf<NetworkIssue>()
        if (regs.none { it.registered }) {
            regs.firstOrNull { it.rejectCause != 0 }?.let { out += NetworkIssue(Kind.REGISTRATION_DENIED, it.rejectCause) }
            out += when {
                input.service == Service.EMERGENCY_ONLY || regs.any { it.emergency } -> NetworkIssue(Kind.EMERGENCY_ONLY)
                out.isNotEmpty() -> return out
                regs.any { it.searching } -> NetworkIssue(Kind.SEARCHING)
                else -> NetworkIssue(Kind.NO_SERVICE)
            }
            return out
        }

        // Registered, but one domain refused.
        regs.firstOrNull { it.ps && !it.registered && it.rejectCause != 0 }?.let { out += NetworkIssue(Kind.DATA_DENIED, it.rejectCause) }
        regs.firstOrNull { it.cs && !it.ps && !it.registered && it.rejectCause != 0 }?.let { out += NetworkIssue(Kind.VOICE_DENIED, it.rejectCause) }

        // Data settings matter only on the SIM that carries mobile data.
        if (input.isDataSim) {
            if (input.dataEnabled == false) out += NetworkIssue(Kind.DATA_OFF)
            else if (input.roaming && input.dataRoamingEnabled == false) out += NetworkIssue(Kind.DATA_ROAMING_OFF)
        }
        return out
    }
}
