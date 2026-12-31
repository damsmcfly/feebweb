package app.beefdroid.core

import java.text.Normalizer

/** Lower case and without accents, so that "Émile" comes right after "Eels". */
fun sortKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase()

/**
 * The first letters of a sorted list, each with the number of its first name: "#" for digits and symbols, A to Z,
 * and with [otherScripts] one sign for each other script. Chinese alone would otherwise add hundreds of entries.
 * Empty if the list is too short for an index to be useful.
 */
fun alphabet(names: List<String>, otherScripts: Boolean): List<Pair<String, Int>> {
    if (names.size < 25) return emptyList()
    val result = LinkedHashMap<String, Int>()
    names.forEachIndexed { i, name ->
        val key = sortKey(name.take(2))
        val first = if (key.isEmpty()) ' '.code else key.codePointAt(0)
        val sign = when {
            first in 'a'.code..'z'.code -> first.toChar().uppercase()
            // Some symbols come after the letters, but the entry for symbols is at the top
            !Character.isLetter(first) -> if (result.isEmpty()) "#" else null
            otherScripts -> scriptSign(first)
            else -> null
        }
        if (sign != null && sign !in result) result[sign] = i
    }
    return if (result.size < 4) emptyList() else result.toList()
}

/** Null for letters without an entry of their own, such as "Ø", which comes right after Z. */
private fun scriptSign(letter: Int): String? = when (val script = Character.UnicodeScript.of(letter)) {
    Character.UnicodeScript.LATIN, Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED -> null
    Character.UnicodeScript.GREEK -> "Ω"
    Character.UnicodeScript.CYRILLIC -> "Я"
    Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> "あ"
    Character.UnicodeScript.HAN -> "漢"
    Character.UnicodeScript.HANGUL -> "한"
    Character.UnicodeScript.ARABIC -> "ع"
    Character.UnicodeScript.HEBREW -> "א"
    Character.UnicodeScript.THAI -> "ก"
    else -> script.name.take(2)
}
