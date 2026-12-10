package pl.btmap.core.model

/**
 * Something the modem reports as wrong with the SIM or the network: what the status bar shows as
 * "Emergency calls only", "No SIM", "No service" and so on, plus the reason the network gave when
 * it refused the phone ([cause], the 3GPP EMM/5GMM/MM reject cause).
 */
data class NetworkIssue(val kind: Kind, val cause: Int? = null) {

    /** [severe]: the SIM cannot make calls or use data at all. Labels in Polish and English. */
    enum class Kind(val severe: Boolean, val pl: String, val en: String) {
        SIM_ABSENT(true, "brak karty SIM", "no SIM card"),
        SIM_PIN(true, "karta SIM czeka na PIN", "SIM waiting for PIN"),
        SIM_PUK(true, "karta SIM zablokowana (PUK)", "SIM blocked (PUK)"),
        SIM_LOCKED(true, "telefon zablokowany na innego operatora (simlock)", "phone locked to another network (SIM lock)"),
        SIM_ERROR(true, "błąd karty SIM", "SIM card error"),
        RADIO_OFF(true, "radio wyłączone (tryb samolotowy)", "radio off (airplane mode)"),
        REGISTRATION_DENIED(true, "sieć odrzuciła rejestrację", "network rejected registration"),
        EMERGENCY_ONLY(true, "tylko połączenia alarmowe", "emergency calls only"),
        SEARCHING(true, "szukam sieci", "searching for a network"),
        NO_SERVICE(true, "brak zasięgu", "no service"),
        DATA_DENIED(false, "sieć odrzuciła transmisję danych", "network rejected mobile data"),
        VOICE_DENIED(false, "sieć odrzuciła usługi głosowe", "network rejected voice services"),
        DATA_OFF(false, "dane komórkowe wyłączone", "mobile data turned off"),
        DATA_ROAMING_OFF(false, "roaming danych wyłączony", "data roaming turned off"),
    }

    /** "sieć odrzuciła rejestrację (#15 brak odpowiednich komórek w obszarze)". */
    fun label(english: Boolean): String {
        val base = if (english) kind.en else kind.pl
        val c = cause ?: return base
        val reason = RejectCause.describe(c, english)
        return "$base (#$c${reason?.let { " $it" } ?: ""})"
    }
}

/** Reject causes of TS 24.301 (EMM), 24.501 (5GMM) and 24.008 (MM/GMM); the common numbers are shared. */
object RejectCause {
    private val causes = mapOf(
        2 to ("karta nieznana w sieci" to "SIM unknown to the network"),
        3 to ("karta odrzucona przez sieć" to "illegal SIM"),
        5 to ("IMEI odrzucony" to "IMEI not accepted"),
        6 to ("telefon odrzucony przez sieć" to "illegal device"),
        7 to ("usługi LTE/5G niedozwolone" to "LTE/5G services not allowed"),
        8 to ("usługi LTE/5G i 2G/3G niedozwolone" to "LTE/5G and 2G/3G services not allowed"),
        9 to ("sieć nie rozpoznała telefonu" to "device identity cannot be derived"),
        10 to ("odłączony przez sieć" to "implicitly detached"),
        11 to ("ta sieć jest niedozwolona" to "network not allowed"),
        12 to ("obszar niedozwolony" to "tracking area not allowed"),
        13 to ("roaming w tym obszarze niedozwolony" to "roaming not allowed in this area"),
        14 to ("usługi LTE niedozwolone w tej sieci" to "LTE services not allowed in this network"),
        15 to ("brak odpowiednich komórek w obszarze" to "no suitable cells in this area"),
        17 to ("awaria sieci" to "network failure"),
        22 to ("przeciążenie sieci" to "network congestion"),
        25 to ("brak dostępu do tej grupy komórek (CSG)" to "not authorized for this CSG"),
        27 to ("5G (N1) niedozwolone" to "N1 mode (5G) not allowed"),
        31 to ("wymagane przekierowanie do 5G" to "redirection to 5GC required"),
        35 to ("brak usług w tym wycinku sieci" to "requested service not authorized in this network slice"),
        62 to ("brak dostępnych wycinków sieci" to "no network slices available"),
        111 to ("błąd protokołu" to "protocol error"),
    )

    fun describe(cause: Int, english: Boolean): String? = causes[cause]?.let { if (english) it.second else it.first }
}
