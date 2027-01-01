package app.beefdroid.core

/** The usual names of accent colors. [stand] is used where a palette has no color of that name. */
enum class Tone(val stand: Tone? = null) {
    RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE, TEAL(BLUE), PINK(RED)
}

/**
 * The colors of the app for light or dark mode. [accents] is empty if the app's own accent colors go with it,
 * or else has at least the first six of [Tone].
 */
class Palette(
    val id: String, val name: String, val night: Boolean,
    background: Int, surface: Int, text: Int, dim: Int, faint: Int, vararg accents: Int
) {
    val background = opaque(background)
    /** For badges, cards and placeholders. */
    val surface = opaque(surface)
    val text = opaque(text)
    val dim = opaque(dim)
    val faint = opaque(faint)
    val accents: Map<Tone, Int> = Tone.values().toList().zip(accents.map(::opaque)).toMap()

    fun accent(tone: Tone): Int? = accents[tone] ?: tone.stand?.let { accents[it] }

    companion object {
        const val DEFAULT_DARK = "monokai_pro"
        const val DEFAULT_LIGHT = "monokai_light"
        const val TINTED = "tinted"

        private fun opaque(color: Int) = color or (0xFF shl 24)

        /** The fixed ones. Monokai Pro is by Wimer Hazenberg (monokai.pro), Gruvbox by Pavel Pertsev (github.com/morhetz/gruvbox). */
        val all = listOf(
            Palette("warm", "Warm", true, 0x171210, 0x261E1A, 0xF5EBE5, 0xB5A299, 0x55463E),
            Palette("neutral", "Neutral", true, 0x141414, 0x242424, 0xF2F2F2, 0xABABAB, 0x505050),
            Palette("pure", "Pure black", true, 0x000000, 0x1A1A1A, 0xF5F5F5, 0xA8A8A8, 0x4A4A4A),
            Palette("monokai_pro", "Monokai Pro", true, 0x2D2A2E, 0x403E41, 0xFCFCFA, 0xC1C0C0, 0x727072, 0xFF6188, 0xFC9867, 0xFFD866, 0xA9DC76, 0x78DCE8, 0xAB9DF2),
            Palette("monokai_classic", "Monokai Classic", true, 0x272822, 0x3B3C35, 0xFDFFF1, 0xC0C1B5, 0x6E7066, 0xF92672, 0xFD971F, 0xE6DB74, 0xA6E22E, 0x66D9EF, 0xAE81FF),
            Palette("monokai_machine", "Monokai Pro Machine", true, 0x273136, 0x3A4449, 0xF2FFFC, 0xB8C4C3, 0x6B7678, 0xFF6D7E, 0xFFB270, 0xFFED72, 0xA2E57B, 0x7CD5F1, 0xBAA0F8),
            Palette("monokai_octagon", "Monokai Pro Octagon", true, 0x282A3A, 0x3A3D4B, 0xEAF2F1, 0xB2B9BD, 0x696D77, 0xFF657A, 0xFF9B5E, 0xFFD76D, 0xBAD761, 0x9CD1BB, 0xC39AC9),
            Palette("monokai_ristretto", "Monokai Pro Ristretto", true, 0x2C2525, 0x403838, 0xFFF1F3, 0xC3B7B8, 0x72696A, 0xFD6883, 0xF38D70, 0xF9CC6C, 0xADDA78, 0x85DACC, 0xA8A9EB),
            Palette("monokai_spectrum", "Monokai Pro Spectrum", true, 0x222222, 0x363537, 0xF7F1FF, 0xBAB6C0, 0x69676C, 0xFC618D, 0xFD9353, 0xFCE566, 0x7BD88F, 0x5AD4E6, 0x948AE3),
            Palette("gruvbox_hard", "Gruvbox Dark Hard", true, 0x1D2021, 0x3C3836, 0xEBDBB2, 0xBDAE93, 0x7C6F64, 0xFB4934, 0xFE8019, 0xFABD2F, 0xB8BB26, 0x83A598, 0xD3869B, 0x8EC07C),
            Palette("gruvbox_medium", "Gruvbox Dark", true, 0x282828, 0x3C3836, 0xEBDBB2, 0xBDAE93, 0x7C6F64, 0xFB4934, 0xFE8019, 0xFABD2F, 0xB8BB26, 0x83A598, 0xD3869B, 0x8EC07C),
            Palette("gruvbox_soft", "Gruvbox Dark Soft", true, 0x32302F, 0x3C3836, 0xEBDBB2, 0xBDAE93, 0x7C6F64, 0xFB4934, 0xFE8019, 0xFABD2F, 0xB8BB26, 0x83A598, 0xD3869B, 0x8EC07C),
            Palette("warm", "Warm", false, 0xFBF6F3, 0xF0E6E0, 0x241A16, 0x6E5D55, 0xC4B3AA),
            Palette("neutral", "Neutral", false, 0xF8F8F8, 0xEAEAEA, 0x1E1E1E, 0x626262, 0xBDBDBD),
            Palette("pure", "Pure white", false, 0xFFFFFF, 0xEFEFEF, 0x161616, 0x636363, 0xBFBFBF),
            Palette("monokai_light", "Monokai Pro Light", false, 0xFAF4F2, 0xEDE7E5, 0x29242A, 0x706B6E, 0xBFB9BA, 0xE14775, 0xE16032, 0xCC7A0A, 0x269D69, 0x1C8CA8, 0x7058BE),
            Palette("gruvbox_hard", "Gruvbox Light Hard", false, 0xF9F5D7, 0xEBDBB2, 0x3C3836, 0x665C54, 0xBDAE93, 0x9D0006, 0xAF3A03, 0xB57614, 0x79740E, 0x076678, 0x8F3F71, 0x427B58),
            Palette("gruvbox_medium", "Gruvbox Light", false, 0xFBF1C7, 0xEBDBB2, 0x3C3836, 0x665C54, 0xBDAE93, 0x9D0006, 0xAF3A03, 0xB57614, 0x79740E, 0x076678, 0x8F3F71, 0x427B58),
            Palette("gruvbox_soft", "Gruvbox Light Soft", false, 0xF2E5BC, 0xEBDBB2, 0x3C3836, 0x665C54, 0xBDAE93, 0x9D0006, 0xAF3A03, 0xB57614, 0x79740E, 0x076678, 0x8F3F71, 0x427B58)
        )

        /** Backgrounds and texts in shades of [accent]. */
        fun tinted(night: Boolean, accent: Int): Palette {
            fun shade(saturation: Double, lightness: Double) = Colors.shade(accent, saturation, lightness)
            return if (night) Palette(TINTED, "Accent color", true, shade(.30, .085), shade(.26, .16), shade(.25, .94), shade(.16, .69), shade(.18, .32))
            else Palette(TINTED, "Accent color", false, shade(.60, .97), shade(.45, .91), shade(.30, .12), shade(.16, .36), shade(.22, .73))
        }

        fun find(id: String, night: Boolean): Palette =
            all.find { it.night == night && it.id == id } ?: all.first { it.night == night && it.id == if (night) DEFAULT_DARK else DEFAULT_LIGHT }
    }
}
