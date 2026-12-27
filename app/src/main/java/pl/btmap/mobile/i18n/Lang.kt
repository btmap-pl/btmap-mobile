package pl.btmap.mobile.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** App language setting; SYSTEM follows the phone: Polish, Ukrainian (also for Russian and Belarusian phones), else English. */
enum class AppLanguage { SYSTEM, PL, EN, UK }

/**
 * The language the UI is drawn in. Backed by Compose state, so screens redraw as soon as the
 * setting changes; plain code (notification, workers) reads the same value. [english] is true for
 * every language other than Polish: Ukrainian falls back to English wherever it has no text.
 */
object Lang {
    var ukrainian by mutableStateOf(systemLanguage() == AppLanguage.UK)
        private set
    var english by mutableStateOf(systemLanguage() != AppLanguage.PL)
        private set

    val locale: Locale get() = if (ukrainian) Locale("uk") else if (english) Locale.ENGLISH else Locale("pl")

    fun apply(language: AppLanguage) {
        val resolved = if (language == AppLanguage.SYSTEM) systemLanguage() else language
        ukrainian = resolved == AppLanguage.UK
        english = resolved != AppLanguage.PL
    }

    private fun systemLanguage(): AppLanguage = when (Locale.getDefault().language) {
        "pl" -> AppLanguage.PL
        "uk", "ru", "be" -> AppLanguage.UK
        else -> AppLanguage.EN
    }
}

/** Text in the current language; Ukrainian comes from [UK_TEXTS], keyed by the English. */
fun tr(pl: String, en: String): String = when {
    !Lang.english -> pl
    Lang.ukrainian -> UK_TEXTS[en] ?: en
    else -> en
}

/** Text in the current language, for sentences built around values (not in [UK_TEXTS]). */
fun tr(pl: String, en: String, uk: String): String = when {
    !Lang.english -> pl
    Lang.ukrainian -> uk
    else -> en
}

/**
 * English text built by the core library (network issues, cell history, errors) in Ukrainian:
 * the whole text, or its known start ("no SIM card (#…)", "Missing permission: …"); otherwise as is.
 */
fun ukrainianOf(english: String): String {
    if (!Lang.ukrainian) return english
    UK_TEXTS[english]?.let { return it }
    val head = UK_TEXTS.keys.filter { it.length >= 4 && english.startsWith(it) }.maxByOrNull { it.length } ?: return english
    return UK_TEXTS.getValue(head) + english.removePrefix(head)
}

/** Polish plural: 1 komórka, 2–4 komórki, 5+ komórek; English: 1 cell, n cells. */
fun plural(n: Int, one: String, few: String, many: String, enOne: String, enMany: String): String =
    if (Lang.english) {
        // Ukrainian: the English noun is looked up, so a translated pair gives the right form.
        val en = if (n == 1) enOne else enMany
        if (Lang.ukrainian) UK_TEXTS[en] ?: en else en
    } else when {
        n == 1 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }

/** Ukrainian plural for sentences built around values: 1 and 21 сота, 2–4 соти, 5+ сот. */
fun ukPlural(n: Int, one: String, few: String, many: String): String = when {
    n % 10 == 1 && n % 100 != 11 -> one
    n % 10 in 2..4 && n % 100 !in 12..14 -> few
    else -> many
}

/** Cell history entries are stored in Polish by the core; shown translated. */
fun translateChange(change: String): String {
    if (!Lang.english) return change
    pl.btmap.mobile.ui.translateIssueChange(change)?.let { return it }
    return ukrainianOf(when (change) {
        "utrata zasięgu" -> "service lost"
        "odzyskano zasięg" -> "service restored"
        "zmiana konfiguracji" -> "configuration change"
        else -> if (change.startsWith("komórka ")) "cell " + change.removePrefix("komórka ") else change
    })
}

/** Messages that come from the core library, which speaks Polish. */
fun translateMessage(message: String): String {
    if (!Lang.english) return message
    return ukrainianOf(when {
        message == "Limit zapytań BTSearch" -> "BTSearch request limit"
        message.startsWith("Serwer nie odpowiada") -> "Server not responding" + message.removePrefix("Serwer nie odpowiada")
        message == "Brak połączenia" -> "No connection"
        message == "Nie wybrano operatorów" -> "No operators selected"
        message == "Brak danych" -> "No data"
        message == "Brak komórek z lokalizacją w pliku" -> "No cells with a location in the file"
        message == "Własną bazę wczytuje się z pliku" -> "The own database is imported from a file"
        message.startsWith("Brak uprawnień: ") -> "Missing permission: " + message.removePrefix("Brak uprawnień: ")
        message.startsWith("Modem: błąd ") -> "Modem: error " + message.removePrefix("Modem: błąd ")
        else -> message
    })
}
