package app.beefdroid.core

/** The order of the items in the bottom bar, as it is saved: names separated by commas. */
object BarItems {
    /** More don't fit on a phone. */
    const val MAX = 6

    /** Skips names which don't exist (anymore). Without any valid one, it is the [default]. */
    fun <T : Enum<T>> parse(text: String?, all: List<T>, default: List<T>): List<T> =
        text.orEmpty().split(',').mapNotNull { name -> all.find { it.name == name } }.distinct().take(MAX).ifEmpty { default }

    fun <T : Enum<T>> format(items: List<T>) = items.joinToString(",") { it.name }
}
