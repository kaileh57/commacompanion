package app.comma.core

private val schemes = listOf("geo:", "google.navigation:")
private val keys = listOf("destination", "daddr", "q", "address")

private fun decode(text: String, plus: Boolean): String {
    val bytes = ArrayList<Byte>(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        val value = if (c == '%' && i + 2 < text.length) text.substring(i + 1, i + 3).toIntOrNull(16) else null
        when {
            value != null -> { bytes += value.toByte(); i += 3 }
            c == '+' && plus -> { bytes += ' '.code.toByte(); i++ }
            else -> { c.toString().encodeToByteArray().forEach { bytes += it }; i++ }
        }
    }
    return bytes.toByteArray().decodeToString()
}

private fun labelFrom(link: String): String? {
    val query = link.substringAfter('?', "").substringBefore('#')
    val params = query.split('&').filter { '=' in it }
        .associate { it.substringBefore('=').lowercase() to it.substringAfter('=') }
    keys.firstNotNullOfOrNull { params[it]?.takeIf(String::isNotBlank) }?.let { return decode(it, true) }
    val scheme = schemes.firstOrNull { link.startsWith(it, true) }
    return when {
        scheme != null -> decode(link.substring(scheme.length).substringAfter("q=").substringBefore('&')
            .substringBefore('?'), true)
        "/place/" in link -> decode(link.substringAfter("/place/").substringBefore('/').substringBefore('?'), true)
        else -> null
    }
}

/**
 * Turn shared text or a map link into a destination without touching the network.
 * Short links are never resolved: the words shared beside them, then [subject], name the place.
 */
fun sharedPlace(text: String?, subject: String? = null): Place? {
    val raw = text?.trim()?.take(2048)?.takeIf { it.isNotBlank() } ?: return null
    val tokens = raw.split(Regex("\\s+"))
    val link = tokens.lastOrNull { t -> "://" in t || schemes.any { t.startsWith(it, true) } }
    val beside = if (link == null) raw else raw.substringBefore(link).lines().firstOrNull { it.isNotBlank() }
    val label = link?.let(::labelFrom)?.takeIf { it.isNotBlank() }
        ?: beside?.takeIf { it.isNotBlank() }
        ?: subject?.takeIf { it.isNotBlank() }
        ?: "Shared location"
    val name = tidy(label).ifBlank { "Shared location" }
    return destinations.firstOrNull { name.contains(it.name, true) } ?: customPlace(name, "Shared location")
}
