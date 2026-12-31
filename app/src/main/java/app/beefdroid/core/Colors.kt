package app.beefdroid.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Calculations with opaque colors, 0xAARRGGBB as in Android. */
object Colors {
    /** From 1 (the same) to 21 (black and white). */
    fun contrast(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** [color], made only as much lighter or darker as it takes to be visible on [background]. */
    fun readable(color: Int, background: Int): Int {
        val towards = if (contrast(WHITE, background) > contrast(BLACK, background)) WHITE else BLACK
        for (step in 0..20) {
            val mixed = mix(color, towards, step / 20.0)
            if (contrast(mixed, background) >= MIN_CONTRAST) return mixed
        }
        return towards
    }

    /** The position of the most similar one in [candidates]; the hue counts more than the brightness. */
    fun nearest(color: Int, candidates: List<Int>): Int = candidates.indices.minByOrNull { i ->
        val d = abs(hue(color) - hue(candidates[i]))
        min(d, 360 - d)
    } ?: 0

    /** Reads "#RRGGBB", with or without the "#"; null if it is anything else. */
    fun parse(text: String): Int? = text.trim().removePrefix("#")
        .takeIf { it.length == 6 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
        ?.let { it.toInt(16) or BLACK }

    fun format(color: Int) = "#%06X".format(color and 0xFFFFFF)

    fun of(red: Int, green: Int, blue: Int) = BLACK or (red shl 16) or (green shl 8) or blue

    /** Red, green and blue, from 0 to 255. */
    fun parts(color: Int) = listOf(color shr 16 and 255, color shr 8 and 255, color and 255)

    /** The hue of [color] with another saturation and lightness, from 0 to 1. Greys stay grey. */
    fun shade(color: Int, saturation: Double, lightness: Double): Int {
        val range = parts(color).let { it.max() - it.min() }
        val s = if (range < 20) 0.0 else saturation
        val a = s * min(lightness, 1 - lightness)
        fun part(n: Int): Int {
            val k = (n + hue(color) / 30) % 12
            return ((lightness - a * maxOf(-1.0, minOf(k - 3, 9 - k, 1.0))) * 255).roundToInt()
        }
        return of(part(0), part(8), part(4))
    }

    private fun mix(a: Int, b: Int, share: Double): Int {
        val (red, green, blue) = parts(a).zip(parts(b)) { x, y -> (x + (y - x) * share).roundToInt() }
        return of(red, green, blue)
    }

    private fun luminance(color: Int): Double {
        val (red, green, blue) = parts(color).map { val v = it / 255.0; if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue
    }

    private fun hue(color: Int): Double {
        val (r, g, b) = parts(color).map { it / 255.0 }
        val top = maxOf(r, g, b)
        val range = top - minOf(r, g, b)
        return when {
            range == 0.0 -> 0.0
            top == r -> ((g - b) / range * 60 + 360) % 360
            top == g -> (b - r) / range * 60 + 120
            else -> (r - g) / range * 60 + 240
        }
    }

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val MIN_CONTRAST = 3.0
}
