package app.beefdroid.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.LinearLayout
import android.widget.ScrollView
import app.beefdroid.R
import app.beefdroid.Settings
import app.beefdroid.core.TrackDetails
import kotlin.math.min

/** Facts about a track, on top of its darkened artwork. */
class DetailsView(context: Context) : ScrollView(context) {
    private val rows = context.column { gravity = Gravity.CENTER_VERTICAL }

    init {
        setBackgroundColor(0xC8000000.toInt())
        isFillViewport = true
        clipToOutline = true
        // Rounded like the artwork, but not so much that text gets cut off
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(
                0, 0, view.width, view.height, min(view.width, view.height) * min(Settings.corners, 8) / 100f
            )
        }
        rows.setPadding(context.dp(24), context.dp(16), context.dp(24), context.dp(16))
        addView(rows, LayoutParams(FILL, WRAP))
    }

    /** Taps anywhere, including on the text, which would otherwise be lost to scrolling. */
    fun onTap(action: () -> Unit) = rows.setOnClickListener { action() }

    fun message(text: String) {
        rows.removeAllViews()
        rows.put(text(text, false), FILL)
    }

    fun show(d: TrackDetails) {
        rows.removeAllViews()
        for ((name, value) in listOf(
            R.string.info_title to d.title,
            R.string.info_artist to d.artist,
            R.string.info_album_artist to d.albumArtist,
            R.string.info_album to d.album,
            R.string.info_track to d.track,
            R.string.info_disc to d.disc,
            R.string.info_year to d.year,
            R.string.info_genre to d.genre,
            R.string.info_publisher to d.publisher,
            R.string.info_specs to d.specs
        )) {
            if (value.isEmpty()) continue
            rows.put(LinearLayout(context).apply {
                setPadding(0, context.dp(5), 0, context.dp(5))
                put(text(context.getString(name), true), 108)
                put(text(value, false), 0, WRAP, 1f)
            }, FILL)
        }
    }

    private fun text(value: String, bold: Boolean) = context.label(16f, bold = bold, lines = 4).apply {
        text = value
        setTextColor(Color.WHITE)
    }
}
