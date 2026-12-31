package app.beefdroid.core

import java.text.Normalizer

/** Lower case and without accents, so that "Émile" comes right after "Eels". */
fun sortKey(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }.lowercase()

/**
 * The first letters of a sorted list, each with the number of its first name; "#" stands for digits and symbols.
 * Empty if the list is too short for an index to be useful.
 */
fun alphabet(names: List<String>): List<Pair<String, Int>> {
    if (names.size < 25) return emptyList()
    val result = LinkedHashMap<String, Int>()
    names.forEachIndexed { i, name ->
        val first = sortKey(name.take(2)).firstOrNull()
        val letter = if (first != null && first.isLetter()) first.uppercase() else "#"
        if (letter !in result) result[letter] = i
    }
    return if (result.size < 4) emptyList() else result.toList()
}
