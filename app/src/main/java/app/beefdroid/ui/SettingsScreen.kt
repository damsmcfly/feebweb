package app.beefdroid.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.Settings
import app.beefdroid.core.Outputs

class SettingsScreen(activity: MainActivity) : Screen(activity) {
    private val server = RowView(activity)
    private val output = RowView(activity)
    private val preview = CoverView(activity)
    private val cornersText = activity.label(13f, R.color.text_dim)
    private val artwork = RowView(activity).apply { subtitle.maxLines = 3 }
    private val showArtwork = RowView(activity).apply { subtitle.maxLines = 5 }
    private val artworkSwitch = Switch(activity).apply {
        // The whole row can be tapped
        isClickable = false
        isFocusable = false
    }
    private var outputs: Outputs? = null

    override val view: View = activity.column {
        val c = activity
        put(c.row {
            setPadding(c.dp(4), c.dp(8), c.dp(20), c.dp(8))
            put(c.iconButton(R.drawable.ic_back, R.string.back) { c.closePage() }, 48, 48)
            put(c.label(20f, bold = true).apply { setText(R.string.settings) }, 0, WRAP, 1f).setPadding(c.dp(16), 0, 0, 0)
        }, FILL)
        put(ScrollView(c).apply {
            addView(c.column {
                heading(R.string.player)
                server.setOnClickListener { c.openServers() }
                server.background = c.rowBackground()
                put(server, FILL)
                output.setOnClickListener { chooseOutput() }
                output.background = c.rowBackground()
                put(output, FILL)
                heading(R.string.accent)
                accents(this)
                heading(R.string.corners)
                corners(this)
                heading(R.string.album_artwork)
                showArtwork.setOnClickListener {
                    Settings.showArtwork = !Settings.showArtwork
                    Thumbnails.playlistsChanged()
                    showArtwork()
                }
                showArtwork.background = c.rowBackground()
                showArtwork.put(artworkSwitch)
                put(showArtwork, FILL)
                artwork.setOnClickListener {
                    c.confirm(c.getString(R.string.delete_artwork_question), R.string.delete) { Thumbnails.deleteAll { showArtwork() } }
                }
                artwork.background = c.rowBackground()
                put(artwork, FILL)
                put(View(c), FILL, 24)
            })
        }, FILL, 0, 1f)
    }

    private fun LinearLayout.heading(text: Int) {
        put(context.label(14f, R.color.accent, bold = true).apply { setText(text) }, FILL)
            .setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(8))
    }

    private fun accents(parent: LinearLayout) {
        val c = activity
        // A grid of five columns lines up on narrow screens as well
        for (line in Settings.Accent.available.chunked(COLUMNS)) parent.put(c.row {
            setPadding(c.dp(12), 0, c.dp(12), 0)
            for (accent in line) put(c.column {
                gravity = Gravity.CENTER
                val selected = accent == Settings.accent
                val color = c.getColor(accent.color)
                val dot = c.icon(R.drawable.ic_check).apply {
                    imageTintList = ColorStateList.valueOf(if (selected) contrasting(color) else 0)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
                }
                put(dot, 40, 40)
                put(c.label(12f, if (selected) R.color.text else R.color.text_dim).apply { setText(accent.title); gravity = Gravity.CENTER }, FILL)
                    .setPadding(0, c.dp(4), 0, 0)
                setPadding(0, c.dp(8), 0, c.dp(8))
                isSelected = selected
                background = c.rowBackground()
                setOnClickListener {
                    if (accent != Settings.accent) {
                        Settings.accent = accent
                        c.recreate()
                    }
                }
            }, 0, WRAP, 1f)
            repeat(COLUMNS - line.size) { put(View(c), 0, 1, 1f) }
        }, FILL)
    }

    private fun corners(parent: LinearLayout) {
        val c = activity
        parent.put(c.row {
            setPadding(c.dp(20), 0, c.dp(4), 0)
            put(preview, 96, 96)
            put(c.column {
                put(c.slider(R.string.corners, Settings.MAX_CORNERS).apply {
                    progress = Settings.corners
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            Settings.corners = progress
                            showCorners()
                        }
                        override fun onStartTrackingTouch(bar: SeekBar) {}
                        override fun onStopTrackingTouch(bar: SeekBar) {}
                    })
                }, FILL)
                put(cornersText).setPadding(c.dp(16), 0, 0, 0)
            }, 0, WRAP, 1f)
        }, FILL)
    }

    private fun showCorners() {
        preview.invalidateOutline()
        val corners = Settings.corners
        cornersText.text = when (corners) {
            0 -> activity.getString(R.string.square)
            Settings.MAX_CORNERS -> activity.getString(R.string.circle)
            else -> "$corners %"
        }
    }

    override fun show() {
        preview.show(Player.artwork, 24)
        showCorners()
        showServer()
        Thumbnails.onProgress = ::showArtwork
        showArtwork()
        loadOutputs()
    }

    override fun update(change: Player.Change) {
        when (change) {
            Player.Change.ARTWORK -> preview.show(Player.artwork, 24)
            Player.Change.CONNECTION -> {
                showServer()
                if (outputs == null && Player.connection == Player.Connection.ON) loadOutputs()
            }
            else -> {}
        }
    }

    override fun reset() { outputs = null }

    private fun showArtwork() {
        artworkSwitch.isChecked = Settings.showArtwork
        showArtwork.bind(activity.getString(R.string.show_artwork), activity.getString(R.string.show_artwork_help), "", R.drawable.ic_list)
        Thumbnails.stats {
            val saving = Thumbnails.progress
            val details = when {
                saving != null -> activity.getString(R.string.saving_covers, saving.first, saving.second)
                it.megabytes == 0.0 -> ""
                else -> activity.getString(R.string.artwork_speed, it.waitSeconds, it.downloadSeconds, it.megabytes)
            }
            artwork.bind(
                activity.resources.getQuantityString(R.plurals.covers, it.saved, it.saved),
                listOf(details, activity.getString(R.string.tap_to_delete)).filter { it.isNotEmpty() }.joinToString("\n"),
                "", R.drawable.ic_note
            )
        }
    }

    private fun showServer() = server.bind(
        activity.getString(R.string.connection), Player.server?.displayName ?: activity.getString(R.string.not_connected), "", R.drawable.ic_computer
    )

    private fun showOutput(text: String) = output.bind(activity.getString(R.string.output), text, "", R.drawable.ic_speaker)

    private fun loadOutputs() {
        if (outputs == null) showOutput(activity.getString(R.string.loading))
        Player.load({ it.outputs() }, {
            outputs = it
            showOutput(it.devices.getOrNull(it.activeIndex)?.name ?: activity.getString(R.string.unknown))
        }) { outputs = null; showOutput(it) }
    }

    private fun chooseOutput() {
        val current = outputs ?: return loadOutputs()
        val severalTypes = current.devices.distinctBy { it.typeId }.size > 1
        activity.choose(
            activity.getString(R.string.output),
            current.devices.map { if (severalTypes) "${it.typeName}: ${it.name}" else it.name },
            current.activeIndex
        ) { i -> Player.run({ loadOutputs() }) { it.setOutput(current.devices[i]) } }
    }

    private companion object {
        const val COLUMNS = 5
    }
}
