package app.rimokon

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.rimokon.core.ActiveItem
import app.rimokon.core.ApiException
import app.rimokon.core.BeefwebClient
import app.rimokon.core.LibraryFilter
import app.rimokon.core.Playback
import app.rimokon.core.PlayerState
import app.rimokon.core.Playlist
import app.rimokon.core.QueueItem
import app.rimokon.core.Server
import app.rimokon.core.Volume
import app.rimokon.ui.Thumbnails
import org.json.JSONArray
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * The remote player as seen from this phone: holds the connection and the latest known state.
 * Everything here belongs to the main thread, except the bodies passed to [run] and [load].
 */
object Player {
    enum class Connection { OFF, CONNECTING, ON, FAILED }

    enum class Change { CONNECTION, PLAYER, ARTWORK, PLAYLISTS, TRACKS, QUEUE, SLEEP, WORK }

    interface Listener { fun onPlayerChanged(change: Change) }

    val main = Handler(Looper.getMainLooper())
    private val commands = Executors.newSingleThreadExecutor()
    private val loaders = Executors.newFixedThreadPool(3)
    /** Adding music can take minutes, and must not keep anything else waiting. */
    private val workers = Executors.newSingleThreadExecutor()
    private val listeners = LinkedHashSet<Listener>()
    private val users = HashSet<Any>()
    private lateinit var prefs: SharedPreferences
    private lateinit var strings: Context

    var servers: List<Server> = emptyList(); private set
    var server: Server? = null; private set
    var connection = Connection.OFF; private set
    var connectionError: String? = null; private set
    var state: PlayerState? = null; private set
    var playlists: List<Playlist> = emptyList(); private set
    var queue: List<QueueItem> = emptyList(); private set
    var artwork: Bitmap? = null; private set

    /** The same for notifications, the widget and other small places. */
    var smallArtwork: Bitmap? = null; private set

    /** The queue without the track we added to get back to the playlist, which is always the last one. */
    val visibleQueue: List<QueueItem>
        get() = if (Settings.returnPoint?.matches(queue.lastOrNull()) == true) queue.dropLast(1) else queue

    /** Shows errors of commands; set by the visible activity. */
    var onError: ((String) -> Unit)? = null

    @Volatile private var client: BeefwebClient? = null
    private var session: Session? = null
    private var stateTime = 0L
    private var artworkKey: String? = null

    fun init(context: Context) {
        strings = context
        prefs = context.getSharedPreferences("servers", Context.MODE_PRIVATE)
        servers = try {
            val a = JSONArray(prefs.getString("list", "[]"))
            List(a.length()) { Server.fromJson(a.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
        server = servers.firstOrNull()
        client = server?.let(::BeefwebClient)
    }

    // --- Servers (the most recently used one comes first) ---

    fun use(chosen: Server) {
        val newServer = if (chosen.name.isNotEmpty()) chosen
            else chosen.copy(name = servers.find { it.url == chosen.url }?.name.orEmpty())
        save(listOf(newServer) + servers.filter { it.url != newServer.url })
        disconnect()
        server = newServer
        client = BeefwebClient(newServer)
        reset()
        if (users.isNotEmpty()) connect()
    }

    fun rename(old: Server, name: String) {
        save(servers.map { if (it.url == old.url) it.copy(name = name) else it })
        server = servers.find { it.url == server?.url }
        notify(Change.CONNECTION)
    }

    fun forget(old: Server) {
        save(servers.filter { it.url != old.url })
        Thumbnails.forget(old.url)
        if (server?.url != old.url) return
        disconnect()
        server = null
        client = null
        reset()
    }

    private fun save(list: List<Server>) {
        servers = list
        prefs.edit().putString("list", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    private fun reset() {
        state = null
        playlists = emptyList()
        queue = emptyList()
        artwork = null
        smallArtwork = null
        artworkKey = null
        steppingTo = null
        Thumbnails.clear()
        Change.values().forEach(::notify)
    }

    // --- Observers ---

    fun addListener(l: Listener) { listeners += l }
    fun removeListener(l: Listener) { listeners -= l }
    fun sleepChanged() = notify(Change.SLEEP)
    private fun notify(change: Change) { for (l in listeners.toList()) l.onPlayerChanged(change) }

    // --- Connection. It stays open as long as someone (activity or service) needs it ---

    fun acquire(user: Any) {
        users += user
        val s = session
        if (s == null) connect() else s.retryNow()
    }

    fun release(user: Any) {
        users -= user
        if (users.isEmpty()) disconnect()
    }

    /** Try again right away, also after an error such as a wrong password. */
    fun reconnect() {
        disconnect()
        if (users.isNotEmpty()) connect()
    }

    private fun connect() {
        val c = client ?: return
        setConnection(Connection.CONNECTING, null)
        session = Session(c).also { it.start() }
    }

    private fun disconnect() {
        session?.close()
        session = null
        setConnection(Connection.OFF, null)
    }

    private fun setConnection(value: Connection, error: String?) {
        if (connection == value && connectionError == error) return
        connection = value
        connectionError = error
        notify(Change.CONNECTION)
    }

    /** Follows the event stream and fetches whatever changed, reconnecting until it is closed. */
    private class Session(private val client: BeefwebClient) {
        private val lock = Object()
        @Volatile private var closed = false
        private var stream: AutoCloseable? = null

        fun start() { thread(name = "beefweb-events") { loop() } }

        private fun loop() {
            var delay = MIN_DELAY
            while (!closed) {
                var error: Exception? = null
                try {
                    client.listen({ s ->
                        synchronized(lock) { stream = s }
                        if (closed) s.close()
                    }) { names ->
                        val update = client.query(
                            "player" in names,
                            // Other tracks also mean another number of them, which the player doesn't announce
                            "playlists" in names || "playlistItems" in names, false
                        )
                        // Versions before 0.9 have no play queue: they neither announce nor accept it
                        val queue = if ("playQueue" in names) client.query(false, false, true).queue else null
                        delay = MIN_DELAY
                        post { apply(update.player, update.playlists, queue, "playlistItems" in names) }
                    }
                } catch (e: Exception) {
                    error = e
                }
                if (closed) return
                val wrongPassword = (error as? ApiException)?.status == 401
                val message = describe(error)
                post { setConnection(Connection.FAILED, message) }
                if (wrongPassword) return
                synchronized(lock) {
                    stream = null
                    if (!closed) lock.wait(delay)
                }
                delay = (delay * 2).coerceAtMost(MAX_DELAY)
            }
        }

        private fun post(action: () -> Unit) { main.post { if (session === this) action() } }

        fun retryNow() = synchronized(lock) { lock.notifyAll() }

        fun close() {
            closed = true
            val s = synchronized(lock) { lock.notifyAll(); stream }
            // Closing a socket counts as network access
            if (s != null) loaders.execute { try { s.close() } catch (e: Exception) { } }
        }
    }

    private fun apply(newState: PlayerState?, newPlaylists: List<Playlist>?, newQueue: List<QueueItem>?, tracks: Boolean) {
        setConnection(Connection.ON, null)
        if (newPlaylists != null) { playlists = newPlaylists; notify(Change.PLAYLISTS) }
        if (tracks) {
            Thumbnails.tracksChanged()
            notify(Change.TRACKS)
        }
        if (tracks || newPlaylists != null) Thumbnails.playlistsChanged()
        if (newQueue != null) { queue = newQueue; notify(Change.QUEUE) }
        if (newState != null) {
            setState(newState)
            loadArtwork(newState.item)
        }
    }

    private fun setState(newState: PlayerState) {
        state = newState
        stateTime = SystemClock.elapsedRealtime()
        notify(Change.PLAYER)
    }

    private fun loadArtwork(item: ActiveItem?) {
        val key = item?.key
        if (key == artworkKey) return
        artworkKey = key
        if (key == null) {
            artwork = null
            smallArtwork = null
            notify(Change.ARTWORK)
            return
        }
        // As wide as the screen of an upright phone, so that it is sharp
        val screen = strings.resources.displayMetrics.run { minOf(widthPixels, heightPixels) }.coerceIn(SMALL_ARTWORK, LARGEST_ARTWORK)
        load({ c ->
            val bytes = c.currentArtwork()
            bytes?.let { decode(it, screen) } to bytes?.let { decode(it, SMALL_ARTWORK) }
        }, { (large, small) ->
            if (artworkKey == key) { artwork = large; smallArtwork = small; notify(Change.ARTWORK) }
        }) {
            // Forgetting the key means trying again at the next event
            if (artworkKey == key) { artwork = null; smallArtwork = null; artworkKey = null; notify(Change.ARTWORK) }
        }
    }

    /** Decodes an image, scaled down so that its longer side is at most [maxSize]. */
    fun decode(bytes: ByteArray, maxSize: Int): Bitmap? {
        val options = BitmapFactory.Options()
        options.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val size = maxOf(options.outWidth, options.outHeight)
        if (size <= 0) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (size / (options.inSampleSize * 2) >= maxSize) options.inSampleSize *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        val largest = maxOf(decoded.width, decoded.height)
        if (largest <= maxSize) return decoded
        val scale = maxSize.toFloat() / largest
        return Bitmap.createScaledBitmap(
            decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true
        )
    }

    // --- Actions ---

    /** The server only reports the position when something changes, so count along. */
    val position: Double
        get() {
            val s = state ?: return 0.0
            val item = s.item ?: return 0.0
            val elapsed = if (s.playback == Playback.PLAYING) (SystemClock.elapsedRealtime() - stateTime) / 1000.0 else 0.0
            val p = item.position + elapsed
            return if (item.duration > 0) p.coerceAtMost(item.duration) else p
        }

    /** Sends a command. The resulting change arrives through the event stream. */
    fun run(done: () -> Unit = {}, command: (BeefwebClient) -> Unit) {
        val c = client ?: return
        commands.execute {
            try {
                command(c)
                main.post { if (client === c) done() }
            } catch (e: Exception) {
                fail(c, e)
            }
        }
    }

    /** Fetches something off the main thread. Results for a server we have left are dropped. */
    fun <T> load(
        source: (BeefwebClient) -> T,
        done: (T) -> Unit,
        executor: Executor = loaders,
        failed: ((String) -> Unit)? = null
    ) {
        val c = client ?: return
        executor.execute {
            try {
                val result = source(c)
                main.post { if (client === c) done(result) }
            } catch (e: Exception) {
                if (failed == null) fail(c, e)
                else { val message = describe(e); main.post { if (client === c) failed(message) } }
            }
        }
    }

    /** What the player is busy with, in the order in which it was asked to. */
    val work: String? get() = jobs.firstOrNull()?.text
    private class Job(val text: String)
    private val jobs = ArrayList<Job>()

    /** The same as [load] for something which may take long. Until it is over, [work] is [text]. */
    fun <T> work(text: String, source: (BeefwebClient) -> T, done: (T) -> Unit) {
        if (client == null) return
        val job = Job(text)
        jobs += job
        notify(Change.WORK)
        load({
            try { source(it) } finally { main.post { jobs -= job; notify(Change.WORK) } }
        }, done, workers)
    }

    private fun fail(c: BeefwebClient, e: Exception) {
        val message = describe(e)
        main.post { if (client === c) onError?.invoke(message) }
    }

    /** At the end of the queue, or with [next] in front of the others. */
    fun enqueue(playlist: String, index: Int, next: Boolean = false, done: () -> Unit) {
        val back = Settings.returnAfterQueue
        run(done) {
            when {
                back -> it.enqueueAndReturn(playlist, index, Settings.returnPoint, next) { point -> Settings.returnPoint = point }
                next -> it.enqueueNext(playlist, index)
                else -> it.enqueue(playlist, index)
            }
        }
    }

    /** The playlist which is playing, or goes on after the queue, or else is open in the player. */
    val currentPlaylist: Playlist?
        get() {
            fun own(id: String?) = playlists.find { it.id == id && it.title != strings.getString(R.string.queued_playlist) }
            return own(state?.item?.playlistId) ?: own(Settings.returnPoint?.playlistId) ?: own(playlists.find { it.isCurrent }?.id)
        }

    /** See [BeefwebClient.insertNext]. [done] gets null if it has to be the queue. */
    fun insertNext(add: (BeefwebClient, String) -> Unit, done: (BeefwebClient.Inserted?) -> Unit) =
        work(strings.getString(R.string.adding), { it.insertNext(strings.getString(R.string.queued_playlist), add) }, done)

    /** The same for a folder or file which doesn't have to be in a playlist. [done] gets the number of tracks. */
    fun enqueueFolder(path: String, next: Boolean, done: (Int) -> Unit) = work(strings.getString(R.string.adding_to_queue), {
        it.enqueueFolder(path, strings.getString(R.string.queued_playlist), next, Settings.returnAfterQueue, Settings.returnPoint) { p -> Settings.returnPoint = p }
    }, done)

    fun enqueueFromLibrary(filter: LibraryFilter, next: Boolean, done: (Int) -> Unit) = work(strings.getString(R.string.adding_to_queue), {
        it.enqueueFromLibrary(filter, strings.getString(R.string.queued_playlist), next, Settings.returnAfterQueue, Settings.returnPoint) { p -> Settings.returnPoint = p }
    }, done)

    fun clearQueue() = run { it.clearQueueAndReturn(Settings.returnPoint) }

    fun seek(seconds: Double) {
        val s = state ?: return
        val item = s.item ?: return
        setState(s.copy(item = item.copy(position = seconds)))
        run { it.seek(seconds) }
    }

    fun toggleMute() {
        val v = state?.volume ?: return
        setVolume(v.copy(isMuted = !v.isMuted))
        run { it.setMuted(!v.isMuted) }
    }

    private var volumeToSend: Double? = null

    /** Where a stepped volume is heading. Also read by the thread that does the stepping. */
    @Volatile private var steppingTo: Double? = null

    /** The level to show: for a stepped volume the chosen one, even if it isn't reached yet. */
    val volumePercent: Int
        get() {
            val v = state?.volume ?: return 0
            return steppingTo?.takeIf { v.isStepped }?.let { v.copy(value = it).percent } ?: v.percent
        }

    private fun stepVolumeTo(value: Double) {
        val idle = steppingTo == null
        steppingTo = value
        notify(Change.PLAYER)
        if (!idle) return
        fun finish(aimed: Double?, failed: String?) {
            // Moved again just as the last step was done
            if (failed == null && aimed != null && steppingTo != aimed) {
                val next = steppingTo ?: return
                steppingTo = null
                return stepVolumeTo(next)
            }
            steppingTo = null
            notify(Change.PLAYER)
            if (failed != null) onError?.invoke(failed)
        }
        load({ c ->
            var aimed: Double? = null
            // Never carry on with a player we have left
            c.stepVolume { if (client === c) steppingTo.also { aimed = it } else null }
            aimed
        }, { finish(it, null) }) { finish(null, it) }
    }

    /** Safe to call for every movement of a slider: only the latest value is sent. */
    fun setVolumePercent(percent: Int) {
        val v = state?.volume ?: return
        val value = v.valueForPercent(percent)
        if (v.isStepped) {
            if (v.isMuted) toggleMute()
            return stepVolumeTo(value)
        }
        setVolume(v.copy(value = value, isMuted = false))
        val idle = synchronized(this) { (volumeToSend == null).also { volumeToSend = value } }
        val unmute = v.isMuted
        if (idle || unmute) run {
            if (unmute) it.setMuted(false)
            val latest = synchronized(this) { volumeToSend.also { volumeToSend = null } }
            if (latest != null) it.setVolume(latest)
        }
    }

    fun changeVolume(direction: Int) {
        val v = state?.volume ?: return
        when {
            direction == 0 -> {}
            steppingTo != null -> stepVolumeTo((steppingTo!! + direction).coerceIn(v.min, v.max))
            v.isStepped -> run { if (direction > 0) it.volumeUp() else it.volumeDown() }
            else -> setVolumePercent((v.percent + direction * VOLUME_STEP).coerceIn(0, 100))
        }
    }

    private fun setVolume(v: Volume) {
        val s = state ?: return
        // Keep the playback position consistent with the new timestamp
        setState(s.copy(volume = v, item = s.item?.copy(position = position)))
    }

    fun describe(e: Exception?): String = when {
        e is ApiException && e.status == 401 -> strings.getString(R.string.error_password)
        e is UnknownHostException -> strings.getString(R.string.error_host)
        e is ConnectException || e is SocketTimeoutException || e is NoRouteToHostException ->
            strings.getString(R.string.error_unreachable)
        else -> e?.message ?: strings.getString(R.string.error_unknown)
    }

    const val VOLUME_STEP = 4
    private const val SMALL_ARTWORK = 400
    private const val LARGEST_ARTWORK = 1600
    private const val MIN_DELAY = 1_000L
    private const val MAX_DELAY = 15_000L
}
