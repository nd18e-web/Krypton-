package app.krypton.browser

private val IPV4 = Regex("""((25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(25[0-5]|2[0-4]\d|1?\d?\d)""")
private val IPV6 = Regex("""\[[0-9a-fA-F:.]+\]""")
private val PORT = Regex(""":\d{1,5}$""")
private val ORIGIN = Regex("""https?://(\[[0-9a-fA-F:.]+]|[\p{L}\p{M}\p{N}._-]+)""")

fun originIn(text: String?): String? = text?.let { ORIGIN.find(it)?.value }

fun addressFrom(text: String): String? {
    if (text.startsWith("http://", true) || text.startsWith("https://", true)) return text
    if (text.any { it.isWhitespace() }) return null
    val authority = text.takeWhile { it != '/' && it != '?' && it != '#' }
    if ('@' in authority && authority == text) return null
    val host = authority.substringAfterLast('@').replace(PORT, "")
    return "https://$text".takeIf { isHost(host) }
}

private fun isHost(host: String): Boolean {
    if (host.equals("localhost", true) || IPV4.matches(host) || IPV6.matches(host)) return true
    val labels = host.removeSuffix(".").split('.')
    if (labels.size < 2) return false
    if (labels.any { label -> label.isEmpty() || !label.all(::isHostChar) }) return false
    val end = labels.last()
    return end.length >= 2 && end.any { it.isLetter() }
}

private fun isHostChar(char: Char) =
    char.isLetterOrDigit() || char == '-' || char == '_' ||
        char.category == CharCategory.NON_SPACING_MARK || char.category == CharCategory.COMBINING_SPACING_MARK
