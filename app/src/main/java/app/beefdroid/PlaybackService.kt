package app.beefdroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.text.format.DateFormat
import app.beefdroid.core.Playback
import app.beefdroid.core.Volume
import java.util.Date

/**
 * Shows the remote player as a system media session: lock screen, notification shade, headset buttons
 * and volume keys all control the computer. Runs while something is playing or was until recently.
 */
class PlaybackService : Service(), Player.Listener {
    private lateinit var session: MediaSession
    private var volume: RemoteVolume? = null
    private var quitDelay = 0L
    private val quit = Runnable { stopSelf() }
    private val refresh = Runnable {
        update()
        getSystemService(NotificationManager::class.java).notify(ID, notification())
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        val channel = NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        session = MediaSession(this, "Beefdroid")
        session.setCallback(Callback(), Player.main)
        session.setSessionActivity(openApp())
        session.isActive = true
        Player.addListener(this)
        Player.acquire(this)
        update()
        goForeground()
    }

    private fun goForeground() {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(ID, notification())
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android expects this each time the widget starts the service, even if it is running already
        goForeground()
        when (intent?.action) {
            PREVIOUS -> Player.run { it.previous() }
            TOGGLE -> Player.run { it.playPause() }
            NEXT -> Player.run { it.next() }
            CLOSE -> close()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        Player.main.removeCallbacks(quit)
        Player.main.removeCallbacks(refresh)
        Player.removeListener(this)
        Player.release(this)
        session.release()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Player.state?.playback != Playback.PLAYING) stopSelf()
    }

    private fun close() {
        dismissed = true
        // Nothing would keep the app running for it
        SleepTimer.cancel()
        stopSelf()
    }

    override fun onPlayerChanged(change: Player.Change) {
        if (change != Player.Change.PLAYER && change != Player.Change.ARTWORK && change != Player.Change.CONNECTION && change != Player.Change.SLEEP) return
        // Dragging a slider causes many changes in a row, and notifications are rate limited
        Player.main.removeCallbacks(refresh)
        Player.main.postDelayed(refresh, 100)
    }

    private fun update() {
        val state = Player.state
        val item = state?.item
        val online = Player.connection == Player.Connection.ON

        val playing = state?.playback == Playback.PLAYING
        scheduleQuit(if (online && playing) 0 else if (online && state?.playback == Playback.PAUSED) PAUSED_TIMEOUT else IDLE_TIMEOUT)

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, item?.title ?: getString(R.string.nothing_playing))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, item?.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, item?.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, ((item?.duration ?: 0.0) * 1000).toLong().let { if (it > 0) it else -1 })
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, Player.smallArtwork)
                .build()
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_STOP or
                        (if ((item?.duration ?: 0.0) > 0) PlaybackState.ACTION_SEEK_TO else 0L)
                )
                .addCustomAction(PlaybackState.CustomAction.Builder(CLOSE, getString(R.string.close), R.drawable.ic_close).build())
                .setState(
                    when {
                        !online && state != null -> PlaybackState.STATE_BUFFERING
                        state?.playback == Playback.PLAYING -> PlaybackState.STATE_PLAYING
                        state?.playback == Playback.PAUSED -> PlaybackState.STATE_PAUSED
                        else -> PlaybackState.STATE_STOPPED
                    },
                    (Player.position * 1000).toLong(),
                    if (playing && online) 1f else 0f
                )
                .build()
        )
        state?.volume?.let(::updateVolume)
        if (online) PlayerWidget.show(this)
    }

    private fun scheduleQuit(delay: Long) {
        if (delay == quitDelay) return
        quitDelay = delay
        Player.main.removeCallbacks(quit)
        if (delay > 0) Player.main.postDelayed(quit, delay)
    }

    private fun updateVolume(v: Volume) {
        val current = volume
        if (current == null || current.stepOnly != v.isStepOnly) {
            volume = RemoteVolume(v).also { session.setPlaybackToRemote(it) }
        } else if (!v.isStepOnly) {
            val steps = steps(v)
            if (current.currentVolume != steps) current.currentVolume = steps
        }
    }

    /** Makes the phone's volume keys act on the computer. */
    private class RemoteVolume(v: Volume) : VolumeProvider(
        if (v.isStepOnly) VOLUME_CONTROL_RELATIVE else VOLUME_CONTROL_ABSOLUTE,
        100 / Player.VOLUME_STEP,
        steps(v)
    ) {
        val stepOnly = v.isStepOnly

        // Called on a system thread
        override fun onAdjustVolume(direction: Int) { Player.main.post { Player.changeVolume(direction) } }
        override fun onSetVolumeTo(volume: Int) { Player.main.post { Player.setVolumePercent(volume * Player.VOLUME_STEP) } }
    }

    private inner class Callback : MediaSession.Callback() {
        override fun onPlay() = Player.run { it.play() }
        override fun onPause() = Player.run { it.pause() }
        override fun onStop() = Player.run { it.stop() }
        override fun onSkipToNext() = Player.run { it.next() }
        override fun onSkipToPrevious() = Player.run { it.previous() }
        override fun onSeekTo(pos: Long) = Player.seek(pos / 1000.0)
        override fun onCustomAction(action: String, extras: Bundle?) { if (action == CLOSE) close() }
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE
    )

    private fun action(icon: Int, title: Int, action: String): Notification.Action {
        val intent = PendingIntent.getService(
            this, 0, Intent(this, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(title), intent).build()
    }

    private fun notification(): Notification {
        val item = Player.state?.item
        val playing = Player.state?.playback == Playback.PLAYING
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(item?.title ?: getString(R.string.nothing_playing))
            .setContentText(item?.artist)
            .setSubText(listOfNotNull(Player.server?.displayName, SleepTimer.endsAt?.let { getString(R.string.pauses_at, clock(this, it)) }).joinToString(" · "))
            .setLargeIcon(Player.smallArtwork)
            .setContentIntent(openApp())
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(action(R.drawable.ic_previous, R.string.previous, PREVIOUS))
            .addAction(if (playing) action(R.drawable.ic_pause, R.string.pause, TOGGLE) else action(R.drawable.ic_play, R.string.play, TOGGLE))
            .addAction(action(R.drawable.ic_next, R.string.next, NEXT))
            .addAction(action(R.drawable.ic_close, R.string.close, CLOSE))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    companion object {
        private const val CHANNEL = "player"
        private const val ID = 1
        const val PREVIOUS = "app.beefdroid.PREVIOUS"
        const val TOGGLE = "app.beefdroid.TOGGLE"
        const val NEXT = "app.beefdroid.NEXT"
        private const val CLOSE = "app.beefdroid.CLOSE"
        private const val PAUSED_TIMEOUT = 30 * 60_000L
        private const val IDLE_TIMEOUT = 5 * 60_000L

        private var running = false

        /** Set when the user closes the notification, until the app is opened again. */
        var dismissed = false

        fun clock(context: Context, time: Long): String = DateFormat.getTimeFormat(context).format(Date(time))

        private fun steps(v: Volume) = (v.percent + Player.VOLUME_STEP / 2) / Player.VOLUME_STEP

        /** Only call this while the app is visible: Android forbids starting it from the background. */
        fun startIfUseful(context: Context) {
            val playback = Player.state?.playback ?: return
            if (running || dismissed || playback == Playback.STOPPED) return
            context.startForegroundService(Intent(context, PlaybackService::class.java))
        }
    }
}
