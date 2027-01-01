package app.beefdroid

import android.content.Context
import android.os.PowerManager
import app.beefdroid.core.BeefwebClient
import app.beefdroid.core.Playback
import app.beefdroid.core.PlayerOption

/**
 * Pauses the player after some time, or at the end of a track or album. Main thread only.
 * The player itself can stop after the current track, so that is used whenever possible. For the rest the phone has to
 * stay awake, and [PlaybackService] keeps the app running.
 */
object SleepTimer : Player.Listener {
    private const val STOP_AFTER_TRACK = "stopAfterCurrentTrack"
    private const val MINUTE = 60_000L
    private const val MAX_ALBUM = 6 * 60 * MINUTE
    private const val ATTEMPTS = 8

    private var lock: PowerManager.WakeLock? = null

    /** When the player is going to be paused, as shown by a clock; null if it isn't known. */
    var endsAt: Long? = null; private set

    /** The album to be played to its end. */
    private var album: String? = null
    private var lastTrack: String? = null
    private val fire = Runnable { pause() }

    private val option: PlayerOption? get() = Player.state?.options?.find { it.id == STOP_AFTER_TRACK }

    /** Older versions of the player's plugin can't do that. */
    val canStopAfterTrack get() = option != null
    val isActive get() = endsAt != null || album != null || option?.let { it.value != 0 } == true

    fun start(context: Context, minutes: Int) {
        cancel()
        endsAt = System.currentTimeMillis() + minutes * MINUTE
        stayAwake(context, (minutes + 5) * MINUTE)
        Player.main.postDelayed(fire, minutes * MINUTE)
        Player.sleepChanged()
    }

    fun stopAfterTrack() {
        cancel()
        setOption(true)
    }

    fun stopAfterAlbum(context: Context) {
        val item = Player.state?.item ?: return
        if (item.album.isEmpty()) return stopAfterTrack()
        cancel()
        album = item.album
        stayAwake(context, MAX_ALBUM)
        Player.addListener(this)
        check()
        Player.sleepChanged()
    }

    fun cancel() {
        if (option?.let { it.value != 0 } == true) setOption(false)
        finish()
    }

    private fun finish() {
        Player.main.removeCallbacks(fire)
        Player.removeListener(this)
        endsAt = null
        album = null
        lastTrack = null
        lock?.takeIf { it.isHeld }?.release()
        lock = null
        Player.sleepChanged()
    }

    private fun stayAwake(context: Context, time: Long) {
        lock = context.applicationContext.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "beefdroid:sleep").apply { setReferenceCounted(false); acquire(time) }
    }

    private fun setOption(on: Boolean) {
        val o = option ?: return
        Player.run { it.setOption(o, if (on) 1 else 0) }
    }

    override fun onPlayerChanged(change: Player.Change) { if (change == Player.Change.PLAYER) check() }

    /** Looks at each new track, whether it is the last one of the album. */
    private fun check() {
        val wanted = album ?: return
        val item = Player.state?.item ?: return
        if (item.key == lastTrack) return
        lastTrack = item.key
        // Happens if the next track couldn't be known, such as with shuffle
        if (item.album != wanted) return pause()
        Player.load({ it.isEndOfAlbum() }, { isEnd ->
            if (isEnd && album == wanted && Player.state?.item?.key == item.key && option != null) {
                setOption(true)
                finish()
            }
        }) { lastTrack = null }
    }

    private fun pause() {
        // Keeps the phone awake until it is done
        Player.main.removeCallbacks(fire)
        album = null
        fun done() { if (album == null) finish() }
        Player.load(::pauseSurely, { done() }) { done() }
    }

    /** The network may need a moment to wake up. */
    private fun pauseSurely(client: BeefwebClient) {
        for (attempt in 1..ATTEMPTS) try {
            if (client.playerState().playback == Playback.PLAYING) client.pause()
            return
        } catch (e: Exception) {
            if (attempt == ATTEMPTS) throw e
            Thread.sleep(5_000)
        }
    }
}
