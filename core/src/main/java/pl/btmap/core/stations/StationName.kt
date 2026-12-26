package pl.btmap.core.stations

/**
 * A station's address as a short name and its town: "Cigacice - gm. Sulechów, ul. Kolejowa 4 - wieża
 * kratowa" → "Kolejowa 4", "Cigacice". Where the address has no street, the town is the name and what
 * describes the place ("maszt Cellnex na terenie Bazy Paliw") is left to the full address.
 */
data class StationName(val title: String, val town: String?) {
    companion object {
        private val STREET = Regex(
            """^(ul|al|pl|os|str|bd|bul|вул|пр|просп|пл)\.\s?.+|^(ulica|aleja|aleje|plac|osiedle|rondo|skwer|bulwar|strada|calea|bulevardul|șoseaua|вулиця|проспект|площа)\s.+""",
            RegexOption.IGNORE_CASE,
        )
        /** "Długa 5", "Jana Pawła II 12a", "3 Maja 1/3", "Długa, 5" without its comma. */
        private val NUMBERED = Regex("""^[\p{L}\d][\p{L}\d .'’\-]*\s\d+\s?\p{L}?([/\-]\d+\p{L}?)?$""")
        private val PREFIX = Regex("""^(ul|вул|str)\.\s?""", RegexOption.IGNORE_CASE)

        fun of(address: String): StationName {
            val text = address.trim()
            val town = text.substringBefore(", ").substringBefore(" - ").trim()
            val rest = text.substringAfter(", ", "").trim()
            // "ul. Kolejowa 4 - wieża kratowa", "Długa 5, dach budynku"
            val street = listOf(rest.substringBefore(" - "), rest.substringBefore(", ").substringBefore(" - "))
                .map(String::trim).firstOrNull { it.isNotEmpty() && (STREET.matches(it) || NUMBERED.matches(it)) }
                ?.substringBefore(", ")
            return if (street == null || town.isEmpty()) StationName(town.ifEmpty { text }, null)
            else StationName(street.replace(PREFIX, "").replaceFirstChar { it.uppercase() }, town)
        }
    }
}
