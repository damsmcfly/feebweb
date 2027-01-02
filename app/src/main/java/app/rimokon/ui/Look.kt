package app.rimokon.ui

import android.graphics.Color
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import app.rimokon.R
import app.rimokon.Settings
import app.rimokon.core.Colors
import app.rimokon.core.Palette

val Context.isNight get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

/** The last tinted palette, with the color it was made for. */
private var tinted: Pair<Int, Palette>? = null

/** The colors for the current mode, light or dark. */
val Context.palette: Palette get() = palette(if (isNight) Settings.darkPalette else Settings.lightPalette)

private fun Context.palette(id: String): Palette {
    if (id != Palette.TINTED) return Palette.find(id, isNight)
    val accent = chosenAccent()
    tinted?.let { (color, palette) -> if (color == accent && palette.night == isNight) return palette }
    return Palette.tinted(isNight, accent).also { tinted = accent to it }
}

/** Before it is adapted to the palette. */
private fun Context.chosenAccent(): Int =
    Settings.customAccent?.takeIf { Settings.accent == Settings.Accent.CUSTOM } ?: getColor(Settings.accent.color.takeIf { it != 0 } ?: R.color.accent_red)

/** The accent color if it isn't one of the app's own, which come with the theme. */
fun Context.ownAccent(): Int? {
    val palette = palette
    val color = if (Settings.accent == Settings.Accent.CUSTOM) Settings.customAccent else Settings.accent.tone?.let(palette::accent)
    return color?.let { Colors.readable(it, palette.background) }
}

/** For places which don't have the theme of the activity. */
fun Context.plainAccent(): Int = ownAccent() ?: chosenAccent()

/** The color [accent] would have. */
fun Context.colorOf(accent: Settings.Accent): Int = accent.tone?.let(palette::accent) ?: getColor(accent.color)

/** Whether the palette has a color for [accent]. */
fun Context.offers(accent: Settings.Accent) = accent.tone == null || palette.accents.isEmpty() || accent.tone in palette.accents

/** Whether [accent] is chosen, or a similar one the palette doesn't have. */
fun Context.isChosen(accent: Settings.Accent): Boolean {
    val chosen = Settings.accent
    return accent == chosen || (!offers(chosen) && accent.tone != null && accent.tone == chosen.tone?.stand)
}

/** To be called before the activity creates any view. */
fun Activity.applyLook() {
    val similar = Settings.Accent.similar(this, ownAccent() ?: chosenAccent())
    val style = if (Settings.accent == Settings.Accent.WALLPAPER) Settings.accent.style else similar.style
    theme.applyStyle(style, true)
    val mode = if (isNight) "dark" else "light"
    val id = palette.id
    popups[if (id == Palette.TINTED) "${id}_${similar.name.lowercase()}_$mode" else "${id}_$mode"]?.let { theme.applyStyle(it, true) }
    window.setBackgroundDrawable(ColorDrawable(palette.background))
    @Suppress("DEPRECATION")
    window.statusBarColor = Color.TRANSPARENT
    // Lists go on behind the status bar. Newer versions do this anyway.
    if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
    else @Suppress("DEPRECATION") window.decorView.apply {
        systemUiVisibility = systemUiVisibility or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }
    // The buttons on it can't be dark before version 8.1
    @Suppress("DEPRECATION")
    if (isNight || Build.VERSION.SDK_INT >= 27) window.navigationBarColor = palette.background
}

/** Android's dialogs only know the colors of the theme. */
fun AlertDialog.applyLook() {
    val palette = context.palette
    if (palette.accents.isNotEmpty() || palette.id == Palette.TINTED) window?.decorView?.background?.mutate()?.setTint(palette.surface)
    val accent = context.ownAccent() ?: return
    for (which in listOf(AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL)) getButton(which)?.setTextColor(accent)
}

/** The palettes for dark or light mode, each shown in its own colors. */
fun Activity.choosePalette(title: Int, night: Boolean, chosen: (Palette) -> Unit) {
    if (isFinishing || isDestroyed) return
    val fixed = Palette.all.filter { it.night == night }
    // The accents of the other mode aren't known here, but they are nearly the same
    val choices = fixed.take(3) + Palette.tinted(night, chosenAccent()) + fixed.drop(3)
    val current = if (night) Settings.darkPalette else Settings.lightPalette
    val adapter = object : BaseAdapter() {
        override fun getCount() = choices.size
        override fun getItem(position: Int) = choices[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup) = sample(choices[position], choices[position].id == current)
    }
    val dialog = AlertDialog.Builder(this).setTitle(title)
        .setAdapter(adapter) { _, i -> chosen(choices[i]) }
        .setNegativeButton(R.string.cancel, null)
        .show()
    dialog.applyLook()
    dialog.listView?.setSelection(choices.indexOfFirst { it.id == current })
}

private fun Activity.sample(palette: Palette, isCurrent: Boolean) = row {
    val shape = GradientDrawable().apply {
        setColor(palette.background)
        setStroke(dp(1), palette.faint)
        cornerRadius = dp(8).toFloat()
    }
    background = InsetDrawable(shape, dp(16), dp(4), dp(16), dp(4))
    setPadding(dp(28), dp(4), dp(28), dp(4))
    minimumHeight = dp(56)
    isSelected = isCurrent
    put(label(15f, bold = isCurrent).apply { text = palette.name; setTextColor(palette.text) }, 0, WRAP, 1f)
    val dots = palette.accents.values.take(6).ifEmpty { listOf(palette.surface, Colors.readable(chosenAccent(), palette.background)) }
    for (color in dots) {
        put(View(context), 4, 1)
        put(View(context).apply { background = GradientDrawable().also { it.shape = GradientDrawable.OVAL; it.setColor(color) } }, 12, 12)
    }
    if (isCurrent) {
        put(View(context), 8, 1)
        put(icon(R.drawable.ic_check).apply { imageTintList = android.content.res.ColorStateList.valueOf(palette.text) }, 24, 24)
    }
    gravity = Gravity.CENTER_VERTICAL
}

/** Styles for the background of menus. */
private val popups = mapOf(
    "monokai_pro_dark" to R.style.Popup_MonokaiPro,
    "monokai_classic_dark" to R.style.Popup_MonokaiClassic,
    "monokai_machine_dark" to R.style.Popup_MonokaiMachine,
    "monokai_octagon_dark" to R.style.Popup_MonokaiOctagon,
    "monokai_ristretto_dark" to R.style.Popup_MonokaiRistretto,
    "monokai_spectrum_dark" to R.style.Popup_MonokaiSpectrum,
    "gruvbox_hard_dark" to R.style.Popup_GruvboxHardDark,
    "gruvbox_medium_dark" to R.style.Popup_GruvboxMediumDark,
    "gruvbox_soft_dark" to R.style.Popup_GruvboxSoftDark,
    "monokai_light_light" to R.style.Popup_MonokaiLight,
    "gruvbox_hard_light" to R.style.Popup_GruvboxHardLight,
    "gruvbox_medium_light" to R.style.Popup_GruvboxMediumLight,
    "gruvbox_soft_light" to R.style.Popup_GruvboxSoftLight,
    "tinted_red_dark" to R.style.Popup_TintedRedDark,
    "tinted_orange_dark" to R.style.Popup_TintedOrangeDark,
    "tinted_yellow_dark" to R.style.Popup_TintedYellowDark,
    "tinted_green_dark" to R.style.Popup_TintedGreenDark,
    "tinted_teal_dark" to R.style.Popup_TintedTealDark,
    "tinted_blue_dark" to R.style.Popup_TintedBlueDark,
    "tinted_purple_dark" to R.style.Popup_TintedPurpleDark,
    "tinted_pink_dark" to R.style.Popup_TintedPinkDark,
    "tinted_red_light" to R.style.Popup_TintedRedLight,
    "tinted_orange_light" to R.style.Popup_TintedOrangeLight,
    "tinted_yellow_light" to R.style.Popup_TintedYellowLight,
    "tinted_green_light" to R.style.Popup_TintedGreenLight,
    "tinted_teal_light" to R.style.Popup_TintedTealLight,
    "tinted_blue_light" to R.style.Popup_TintedBlueLight,
    "tinted_purple_light" to R.style.Popup_TintedPurpleLight,
    "tinted_pink_light" to R.style.Popup_TintedPinkLight
)
