package app.beefdroid.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.os.SystemClock
import android.util.LruCache
import android.widget.ImageView
import app.beefdroid.Player
import app.beefdroid.Settings
import app.beefdroid.core.Track
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Small covers for track lists. Main thread only.
 *
 * They are slow to get: Beefweb only serves full-size images, and foobar2000 looks them up one by one on its
 * main thread. So tracks of the same album share one, and small copies are kept on the phone. What is on
 * screen goes first, then the next rows. When there is nothing else to do, the covers of all playlists are
 * saved in advance, and those which aren't in any playlist anymore are deleted.
 */
object Thumbnails {
    private class Request(val key: String, val file: File, val playlist: String, val index: Int) {
        val views = HashSet<ImageView>()
        var ahead = false
    }

    private class Wanted(val playlist: String, val track: Track)

    /** Brings the saved covers in line with the playlists. */
    private class Sync(val signature: Any) {
        val queue = ArrayDeque<Wanted>()
        var total = 0
        var current: Request? = null
        var failures = 0
    }

    private class Saved(val bitmap: Bitmap?)
    private class Timing(val wait: Long, val download: Long, val bytes: Int)

    /** Averages of the latest downloads, to tell a slow player from a slow network. */
    class Stats(val saved: Int, val waitSeconds: Double, val downloadSeconds: Double, val megabytes: Double)

    private lateinit var root: File
    private lateinit var connectivity: ConnectivityManager
    private var size = 0
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val missing = HashSet<String>()

    /** Everything unfinished. A request that isn't in here anymore was given up. */
    private val requests = HashMap<String, Request>()
    private val waiting = ArrayList<Request>()
    private val running = HashSet<Request>()
    private val timings = ArrayDeque<Timing>()

    /** Changes with the playlists, whose tracks may then have other numbers. */
    @Volatile private var epoch = 0

    private var heldUntil = 0L
    private val resuming = Runnable { resume() }

    private var sync: Sync? = null
    private var syncedSignature: Any? = null
    private val startSync = Runnable { startSync() }
    private val continueSync = Runnable { continueSync() }

    /** Tells the visible screen about [progress]. */
    var onProgress: () -> Unit = {}

    // Separate, so that saved covers never wait for downloads
    private val disk = Executors.newSingleThreadExecutor()
    private val network = Executors.newFixedThreadPool(PARALLEL)

    fun init(context: Context) {
        root = File(context.cacheDir, "thumbnails")
        connectivity = context.getSystemService(ConnectivityManager::class.java)
        size = (64 * context.resources.displayMetrics.density).toInt()
    }

    /** Forgets what is in memory, for another player. */
    fun clear() {
        epoch++
        syncedSignature = null
        cancelSync()
        cache.evictAll()
        missing.clear()
        requests.clear()
        waiting.clear()
        running.clear()
        timings.clear()
    }

    /** Deletes the saved copies too, and loads them again, for covers that changed on the computer. */
    fun deleteAll(done: () -> Unit) {
        clear()
        disk.execute {
            root.deleteRecursively()
            Player.main.post { done(); playlistsChanged() }
        }
    }

    /** Deletes what was saved for a player that was removed from the list. */
    fun forget(url: String) {
        val folder = folderOf(url)
        disk.execute { folder.deleteRecursively() }
    }

    fun stats(done: (Stats) -> Unit) {
        fun average(value: (Timing) -> Number) = if (timings.isEmpty()) 0.0 else timings.sumOf { value(it).toDouble() } / timings.size
        val wait = average { it.wait } / 1000
        val download = average { it.download } / 1000
        val megabytes = average { it.bytes } / 1e6
        val folder = folderOf(Player.server?.url)
        disk.execute {
            val saved = folder.listFiles().orEmpty().count { it.length() > 0 && !it.name.endsWith(PART) }
            Player.main.post { done(Stats(saved, wait, download, megabytes)) }
        }
    }

    // --- Following the playlists ---

    /** Unfinished requests may be for the wrong tracks now. The screen asks again once it knows the new ones. */
    fun tracksChanged() {
        epoch++
        requests.clear()
        waiting.clear()
        if (sync != null) cancelSync()
    }

    /** Saves and deletes covers as needed. Cheap to call if nothing was added or removed. */
    fun playlistsChanged() {
        if (!Settings.showArtwork) return cancelSync()
        if (sync == null && signature() == syncedSignature) return
        cancelSync()
        // Changes tend to come in groups
        Player.main.postDelayed(startSync, SYNC_DELAY)
    }

    /** How many covers are done, and how many there are; null when they aren't being saved. */
    val progress: Pair<Int, Int>?
        get() = sync?.takeIf { it.total > 0 }?.let { it.total - it.queue.size - (if (it.current == null) 0 else 1) to it.total }

    private fun signature(): Any = Player.playlists.map { Triple(it.id, it.itemCount, it.totalTime) }

    private fun cancelSync() {
        Player.main.removeCallbacks(startSync)
        Player.main.removeCallbacks(continueSync)
        if (sync == null) return
        sync = null
        dropUnwanted()
        onProgress()
    }

    private fun startSync() {
        val playlists = Player.playlists.map { it.id }
        val folder = folderOf(Player.server?.url)
        val started = epoch
        val job = Sync(signature())
        sync = job
        Player.load({ c ->
            val wanted = LinkedHashMap<String, Wanted>()
            for (id in playlists) for (track in c.allTracks(id, SYNC_CHUNK, SYNC_PAUSE)) {
                if (epoch != started) throw IOException("The playlists changed")
                wanted.getOrPut(keyOf(track)) { Wanted(id, track) }
            }
            val files = wanted.keys.associateWith { File(folder, nameOf(it)) }
            // Only reached if every playlist could be read, so nothing gets deleted by accident
            if (wanted.isNotEmpty()) clean(folder, files.values.mapTo(HashSet()) { it.name })
            wanted.size to wanted.filterKeys { val f = files.getValue(it); !f.exists() || (f.length() == 0L && isOld(f)) }.values
        }, { (total, left) ->
            if (sync === job) {
                job.total = total
                job.queue += left
                next()
                continueSync()
            }
        }, network) { if (sync === job) cancelSync() }
    }

    private fun clean(folder: File, names: Set<String>) {
        folder.mkdirs()
        for (file in root.listFiles().orEmpty()) {
            // Earlier versions didn't use a folder for each player
            if (file.isFile && (file.name !in names || !file.renameTo(File(folder, file.name)))) file.delete()
        }
        for (file in folder.listFiles().orEmpty()) if (file.name.removeSuffix(PART) !in names) file.delete()
    }

    private fun continueSync() {
        val job = sync ?: return
        if (job.current != null) return
        val wanted = job.queue.firstOrNull()
        if (wanted == null) {
            syncedSignature = job.signature
            return cancelSync()
        }
        // Full-size covers are too much for a mobile data plan. Changing networks reconnects, which starts over.
        if (connectivity.isActiveNetworkMetered) return cancelSync()
        job.queue.removeFirst()
        job.current = request(keyOf(wanted.track), wanted.playlist, wanted.track)
        onProgress()
    }

    /** [request] is over, one way or the other. */
    private fun settled(request: Request, success: Boolean) {
        val job = sync?.takeIf { it.current === request } ?: return
        job.current = null
        job.failures = if (success) 0 else job.failures + 1
        if (job.failures >= MAX_FAILURES) return cancelSync()
        // Leaves the player some time for other things
        Player.main.postDelayed(continueSync, SYNC_PAUSE)
    }

    // --- Lists ---

    /** Fills [view], which must be showing its placeholder. Without [load], only with a cover that is at hand. */
    fun show(view: ImageView, playlist: String, track: Track, load: Boolean = true) {
        val key = keyOf(track)
        cancel(view)
        view.tag = key
        val cached = cache.get(key)
        if (cached != null) return display(view, cached)
        if (key in missing || !load) return
        request(key, playlist, track).views += view
        next()
    }

    /** Call this when [view] gets used for something else. */
    fun cancel(view: ImageView) {
        view.tag = null
        view.scaleType = ImageView.ScaleType.CENTER
        requests.values.forEach { it.views -= view }
        dropUnwanted()
    }

    /** Loads the covers of [tracks], which will probably be shown next. Replaces the previous list. */
    fun loadAhead(playlist: String, tracks: List<Track>) {
        waiting.forEach { it.ahead = false }
        for (track in tracks) {
            val key = keyOf(track)
            if (cache.get(key) == null && key !in missing) request(key, playlist, track).ahead = true
        }
        dropUnwanted()
        next()
    }

    private fun keyOf(track: Track) =
        if (track.album.isEmpty()) "${track.artist}\u0000\u0000${track.title}" else "${track.artist}\u0000${track.album}"

    private fun hash(text: String) =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun folderOf(url: String?) = File(root, "player-" + hash(url.orEmpty()))
    private fun nameOf(key: String) = hash("${Player.server?.url}\u0000$key")

    private fun dropUnwanted() {
        waiting.removeAll { r -> (r.views.isEmpty() && !r.ahead && r !== sync?.current).also { if (it) requests -= r.key } }
    }

    private fun display(view: ImageView, bitmap: Bitmap) {
        view.imageTintList = null
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(bitmap)
    }

    /** Joins an unfinished request, or starts one by looking for a saved copy. */
    private fun request(key: String, playlist: String, track: Track): Request {
        requests[key]?.let { return it }
        val request = Request(key, File(folderOf(Player.server?.url), nameOf(key)), playlist, track.index)
        requests[key] = request
        disk.execute {
            val saved = try { read(request.file) } catch (e: Exception) { null }
            Player.main.post {
                if (requests[key] === request) {
                    if (saved != null) finish(request, saved.bitmap)
                    else {
                        waiting += request
                        dropUnwanted()
                        next()
                    }
                }
            }
        }
        return request
    }

    private fun finish(request: Request, bitmap: Bitmap?) {
        requests -= request.key
        if (bitmap == null) missing += request.key
        else {
            cache.put(request.key, bitmap)
            for (view in request.views) if (view.tag == request.key) display(view, bitmap)
        }
        settled(request, true)
    }

    /** Lets the player answer something more important first, until [resume] or for some seconds at most. */
    fun holdOff() {
        heldUntil = SystemClock.elapsedRealtime() + MAX_HOLD
        Player.main.removeCallbacks(resuming)
        Player.main.postDelayed(resuming, MAX_HOLD)
    }

    fun resume() {
        heldUntil = 0
        Player.main.removeCallbacks(resuming)
        next()
    }

    private fun next() {
        if (SystemClock.elapsedRealtime() < heldUntil) return
        while (running.size < PARALLEL) {
            // The newest one is most likely still on screen. The others must not get in its way.
            val request = waiting.lastOrNull { it.views.isNotEmpty() }
                ?: waiting.firstOrNull()?.takeIf { running.isEmpty() }
                ?: return
            waiting -= request
            running += request
            download(request)
        }
    }

    private fun download(request: Request) {
        var timing: Timing? = null
        val target = size
        val started = epoch
        Player.load({ c ->
            val bytes = c.artwork(request.playlist, request.index) { wait, download, bytes -> timing = Timing(wait, download, bytes) }
            if (epoch != started) throw IOException("The playlist changed")
            val bitmap = bytes?.let { Player.decode(it, target) }
            // Saving is a bonus: a full disk shouldn't keep the cover from being shown
            try { write(request.file, bitmap) } catch (e: Exception) { request.file.delete() }
            bitmap
        }, { bitmap ->
            running -= request
            timing?.let { timings += it; if (timings.size > 20) timings.removeFirst() }
            if (requests[request.key] === request) finish(request, bitmap)
            next()
        }, network) {
            running -= request
            if (requests[request.key] === request) {
                requests -= request.key
                settled(request, false)
            }
            next()
        }
    }

    // --- Files ---

    private fun isOld(file: File) = System.currentTimeMillis() - file.lastModified() >= MISSING_TIME

    /** Tracks without a cover are remembered as an empty file for some days, as looking for nothing is slow too. */
    private fun read(file: File): Saved? {
        if (!file.exists()) return null
        if (file.length() == 0L) return if (isOld(file)) null else Saved(null)
        return BitmapFactory.decodeFile(file.path)?.let(::Saved)
    }

    private fun write(file: File, bitmap: Bitmap?) {
        file.parentFile?.mkdirs()
        val part = File(file.path + PART)
        part.outputStream().use { bitmap?.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        part.renameTo(file)
    }

    private const val PART = ".part"
    private const val PARALLEL = 2
    private const val MAX_FAILURES = 3
    private const val SYNC_DELAY = 3_000L
    private const val SYNC_PAUSE = 300L
    private const val SYNC_CHUNK = 500
    private const val MAX_HOLD = 6_000L
    private const val MISSING_TIME = 3 * 24 * 3600 * 1000L
}
