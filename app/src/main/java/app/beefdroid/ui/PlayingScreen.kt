package app.beefdroid.ui

import android.content.res.Configuration
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.SeekBar
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.core.Playback
import app.beefdroid.core.PlayerOption
import app.beefdroid.core.formatTime
import kotlin.math.min

class PlayingScreen(activity: MainActivity) : Screen(activity) {
    private val cover = Cover()
    private val title = activity.label(22f, bold = true, lines = 2)
    private val artist = activity.label(16f, R.color.accent)
    private val album = activity.label(14f, R.color.text_dim)
    private val elapsed = activity.label(12f, R.color.text_dim)
    private val duration = activity.label(12f, R.color.text_dim)
    private val seek = SeekBar(activity)
    private val playPause = activity.iconButton(R.drawable.ic_play, R.string.play, R.color.on_accent) { Player.run { it.playPause() } }
    private val mute = activity.iconButton(R.drawable.ic_volume, R.string.mute) { Player.toggleMute() }
    private val volume = SeekBar(activity)
    private val steps = activity.row()
    private var seeking = false
    private var changingVolume = false
    private val tick = object : Runnable {
        override fun run() {
            showPosition()
            Player.main.removeCallbacks(this)
            if (activity.isShowing(this@PlayingScreen) && Player.state?.playback == Playback.PLAYING) Player.main.postDelayed(this, 500)
        }
    }

    override val view: View = build()

    private fun build(): View {
        val c = activity
        seek.max = SEEK_STEPS
        seek.contentDescription = c.getString(R.string.position)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                elapsed.text = formatTime(target(progress))
                // Accessibility services and keyboards change the value without touching the bar
                if (!seeking) Player.seek(target(progress))
            }
            override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
            override fun onStopTrackingTouch(bar: SeekBar) { seeking = false; Player.seek(target(bar.progress)) }
            private fun target(progress: Int) = (Player.state?.item?.duration ?: 0.0) * progress / SEEK_STEPS
        })
        volume.max = 100
        volume.contentDescription = c.getString(R.string.volume)
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) Player.setVolumePercent(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) { changingVolume = true }
            override fun onStopTrackingTouch(bar: SeekBar) { changingVolume = false }
        })
        steps.put(c.iconButton(R.drawable.ic_minus, R.string.volume_down) { Player.changeVolume(-1) }, 56, 48)
        steps.put(c.iconButton(R.drawable.ic_add, R.string.volume_up) { Player.changeVolume(1) }, 56, 48)
        playPause.background = c.rounded(R.color.accent, 36)

        val controls = c.column {
            setPadding(c.dp(24), 0, c.dp(24), c.dp(8))
            put(title, FILL)
            put(artist, FILL).setPadding(0, c.dp(4), 0, 0)
            put(album, FILL)
            put(View(c), FILL, 12)
            put(seek, FILL)
            put(c.row {
                setPadding(c.dp(16), 0, c.dp(16), 0)
                put(elapsed, 0, WRAP, 1f)
                put(duration)
            }, FILL)
            put(View(c), FILL, 8)
            put(c.row {
                gravity = Gravity.CENTER
                put(c.iconButton(R.drawable.ic_repeat, R.string.playback_order) { showOptions() }, 48, 48)
                put(View(c), 0, 1, 1f)
                put(c.iconButton(R.drawable.ic_previous, R.string.previous) { Player.run { it.previous() } }, 56, 56)
                put(View(c), 12, 1)
                put(playPause, 72, 72)
                put(View(c), 12, 1)
                put(c.iconButton(R.drawable.ic_next, R.string.next) { Player.run { it.next() } }, 56, 56)
                put(View(c), 0, 1, 1f)
                put(c.iconButton(R.drawable.ic_stop, R.string.stop) { Player.run { it.stop() } }, 48, 48)
            }, FILL)
            put(View(c), FILL, 12)
            put(c.row {
                put(mute, 48, 48)
                put(volume, 0, WRAP, 1f)
                put(steps, 0, WRAP, 1f)
                put(c.iconButton(R.drawable.ic_speaker, R.string.output) { showOutputs() }, 48, 48)
            }, FILL)
        }
        val coverFrame = FrameLayout(c)
        coverFrame.setPadding(c.dp(24), c.dp(8), c.dp(24), c.dp(16))
        coverFrame.addView(cover, FrameLayout.LayoutParams(FILL, FILL, Gravity.CENTER))

        return if (c.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) c.row {
            put(coverFrame, 0, FILL, 2f)
            put(ScrollView(c).apply { isFillViewport = true; controls.gravity = Gravity.CENTER_VERTICAL; addView(controls) }, 0, FILL, 3f)
        } else c.column {
            put(coverFrame, FILL, 0, 1f)
            put(controls, FILL)
        }
    }

    override fun show() {
        update(Player.Change.PLAYER)
        update(Player.Change.ARTWORK)
    }

    override fun update(change: Player.Change) {
        when (change) {
            Player.Change.ARTWORK -> cover.show()
            Player.Change.PLAYER -> showState()
            else -> {}
        }
    }

    private fun showState() {
        val state = Player.state
        val item = state?.item
        title.text = item?.title ?: activity.getString(R.string.nothing_playing)
        artist.text = item?.artist
        album.text = item?.album
        val playing = state?.playback == Playback.PLAYING
        playPause.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        playPause.contentDescription = activity.getString(if (playing) R.string.pause else R.string.play)
        val v = state?.volume
        val muted = v?.isMuted == true
        mute.setImageResource(if (muted) R.drawable.ic_mute else R.drawable.ic_volume)
        mute.contentDescription = activity.getString(if (muted) R.string.unmute else R.string.mute)
        volume.visibility = if (v?.isStepOnly == true) View.GONE else View.VISIBLE
        steps.visibility = if (v?.isStepOnly == true) View.VISIBLE else View.GONE
        if (!changingVolume) volume.progress = v?.percent ?: 0
        tick.run()
    }

    private fun showPosition() {
        val item = Player.state?.item
        val length = item?.duration ?: 0.0
        seek.isEnabled = length > 0
        duration.text = if (length > 0) formatTime(length) else ""
        if (seeking) return
        elapsed.text = if (item == null) "" else formatTime(Player.position)
        seek.progress = if (length > 0) (Player.position / length * SEEK_STEPS).toInt() else 0
    }

    private fun showOptions() {
        val options = Player.state?.options.orEmpty()
        if (options.isEmpty()) return
        activity.choose(activity.getString(R.string.playback), options.map { "${it.name}: ${it.valueName}" }, -1) { i ->
            val option = options[i]
            val names = option.enumNames
            if (names == null) set(option, 1 - option.value)
            else activity.choose(option.name, names, option.value) { set(option, it) }
        }
    }

    private fun set(option: PlayerOption, value: Int) = Player.run { it.setOption(option, value) }

    private fun showOutputs() = Player.load({ it.outputs() }, { outputs ->
        val severalTypes = outputs.devices.distinctBy { it.typeId }.size > 1
        activity.choose(
            activity.getString(R.string.output),
            outputs.devices.map { if (severalTypes) "${it.typeName}: ${it.name}" else it.name },
            outputs.activeIndex
        ) { i -> Player.run { it.setOutput(outputs.devices[i]) } }
    })

    /** Square, as big as fits, with rounded corners. */
    private inner class Cover : ImageView(activity) {
        init {
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, activity.dp(16).toFloat())
            }
            setBackgroundColor(activity.getColor(R.color.surface))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val size = min(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
            setMeasuredDimension(size, size)
        }

        fun show() {
            val art = Player.artwork
            if (art != null) {
                imageTintList = null
                scaleType = ScaleType.FIT_CENTER
                setPadding(0, 0, 0, 0)
                setImageBitmap(art)
            } else {
                scaleType = ScaleType.FIT_CENTER
                val p = activity.dp(72)
                setPadding(p, p, p, p)
                setImageResource(R.drawable.ic_note)
                tint(R.color.text_faint)
            }
        }
    }

    private companion object {
        const val SEEK_STEPS = 1000
    }
}
