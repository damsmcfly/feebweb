package app.beefdroid.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import app.beefdroid.Player
import app.beefdroid.core.Track
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Small covers for track lists. Main thread only.
 *
 * They are slow to get: Beefweb only serves full-size images, and foobar2000 looks them up one by one on its
 * main thread. So tracks of the same album share one, small copies are kept on the phone, what is on screen
 * goes first, and the next rows are loaded ahead when there is nothing else to do.
 */
object Thumbnails {
    private class Request(val key: String, val file: File, val playlist: String, val index: Int) {
        val views = HashSet<ImageView>()
        var ahead = false
    }

    /** Saving every cover of a playlist, one at a time and only when nothing else is loading. */
    private class SaveAll(val playlist: String) {
        val queue = ArrayDeque<Track>()
        var total = 0
        var current: Request? = null
        var failures = 0
    }

    private class Saved(val bitmap: Bitmap?)
    private class Timing(val wait: Long, val download: Long, val bytes: Int)

    /** Averages of the latest downloads, to tell a slow player from a slow network. */
    class Stats(val saved: Int, val waitSeconds: Double, val downloadSeconds: Double, val megabytes: Double)

    private lateinit var folder: File
    private var size = 0
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val missing = HashSet<String>()

    /** Everything unfinished. A request that isn't in here anymore was given up. */
    private val requests = HashMap<String, Request>()
    private val waiting = ArrayList<Request>()
    private val running = HashSet<Request>()
    private var saveAll: SaveAll? = null

    /** Changes with the playlists, whose tracks may then have other numbers. */
    @Volatile private var epoch = 0

    /** Tells the visible screen about [progress]. */
    var onProgress: () -> Unit = {}

    /** Called at the end of [saveAll], with false if it had to give up. */
    var onSavedAll: (Boolean) -> Unit = {}

    private val timings = ArrayDeque<Timing>()

    // Separate, so that saved covers never wait for downloads
    private val disk = Executors.newSingleThreadExecutor()
    private val network = Executors.newFixedThreadPool(PARALLEL)

    fun init(context: Context) {
        folder = File(context.cacheDir, "thumbnails")
        size = (64 * context.resources.displayMetrics.density).toInt()
        disk.execute {
            folder.mkdirs()
            val files = folder.listFiles().orEmpty()
            if (files.size > MAX_FILES) files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES * 3 / 4).forEach { it.delete() }
        }
    }

    /** Forgets what is in memory, for another player. */
    fun clear() {
        epoch++
        saveAll = null
        cache.evictAll()
        missing.clear()
        requests.clear()
        waiting.clear()
        running.clear()
        timings.clear()
        onProgress()
    }

    /** Unfinished requests may be for the wrong tracks now. The screen asks again once it knows the new ones. */
    fun tracksChanged() {
        epoch++
        requests.clear()
        waiting.clear()
        saveAll?.let(::plan)
    }

    // --- Saving a whole playlist ---

    /** How many covers of [playlist] are done, and how many there are; null if they aren't being saved. */
    fun progress(playlist: String?): Pair<Int, Int>? =
        saveAll?.takeIf { it.playlist == playlist }?.let { it.total - it.queue.size - (if (it.current == null) 0 else 1) to it.total }

    fun saveAll(playlist: String) {
        val job = SaveAll(playlist)
        saveAll = job
        plan(job)
        onProgress()
    }

    fun stopSaving() {
        saveAll = null
        dropUnwanted()
        onProgress()
    }

    /** Finds out what is left to do. Also used to start over when the playlist changes on the way. */
    private fun plan(job: SaveAll) {
        job.queue.clear()
        job.current = null
        val started = epoch
        Player.load({ c ->
            val tracks = c.allTracks(job.playlist).distinctBy(::keyOf)
            tracks.size to tracks.filter { val f = fileOf(keyOf(it)); !f.exists() || (f.length() == 0L && isOld(f)) }
        }, { (total, left) ->
            if (saveAll === job && epoch == started) {
                job.total = total
                job.queue += left
                next()
                saveNext()
            }
        }, network) { if (saveAll === job && epoch == started) endSaving(false) }
    }

    private fun saveNext() {
        val job = saveAll ?: return
        if (job.current != null) return
        val track = job.queue.removeFirstOrNull() ?: return endSaving(true)
        job.current = request(keyOf(track), job.playlist, track)
        onProgress()
    }

    private fun endSaving(success: Boolean) {
        saveAll = null
        onProgress()
        onSavedAll(success)
    }

    /** [request] is over, one way or the other. */
    private fun settled(request: Request, success: Boolean) {
        val job = saveAll?.takeIf { it.current === request } ?: return
        job.current = null
        job.failures = if (success) 0 else job.failures + 1
        if (job.failures >= MAX_FAILURES) endSaving(false) else saveNext()
    }

    // --- Lists ---

    /** Also deletes the saved copies, for covers that changed on the computer. */
    fun deleteAll(done: () -> Unit) {
        clear()
        disk.execute {
            folder.listFiles().orEmpty().forEach { it.delete() }
            Player.main.post(done)
        }
    }

    fun stats(done: (Stats) -> Unit) {
        fun average(value: (Timing) -> Number) = if (timings.isEmpty()) 0.0 else timings.sumOf { value(it).toDouble() } / timings.size
        val wait = average { it.wait } / 1000
        val download = average { it.download } / 1000
        val megabytes = average { it.bytes } / 1e6
        disk.execute {
            val saved = folder.listFiles().orEmpty().count { it.length() > 0 }
            Player.main.post { done(Stats(saved, wait, download, megabytes)) }
        }
    }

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

    private fun dropUnwanted() {
        waiting.removeAll { r -> (r.views.isEmpty() && !r.ahead && r !== saveAll?.current).also { if (it) requests -= r.key } }
    }

    private fun display(view: ImageView, bitmap: Bitmap) {
        view.imageTintList = null
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(bitmap)
    }

    private fun fileOf(key: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest("${Player.server?.url}\u0000$key".toByteArray())
        return File(folder, hash.joinToString("") { "%02x".format(it) })
    }

    private fun isOld(file: File) = System.currentTimeMillis() - file.lastModified() >= MISSING_TIME

    /** Joins an unfinished request, or starts one by looking for a saved copy. */
    private fun request(key: String, playlist: String, track: Track): Request {
        requests[key]?.let { return it }
        val request = Request(key, fileOf(key), playlist, track.index)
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

    private fun next() {
        while (running.size < PARALLEL) {
            // The newest one is most likely still on screen. Loading ahead must not get in its way.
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

    /** Tracks without a cover are remembered as an empty file for some days, as looking for nothing is slow too. */
    private fun read(file: File): Saved? {
        if (!file.exists()) return null
        if (file.length() == 0L) return if (isOld(file)) null else Saved(null)
        return BitmapFactory.decodeFile(file.path)?.let(::Saved)
    }

    private fun write(file: File, bitmap: Bitmap?) {
        val part = File(file.path + ".part")
        part.outputStream().use { bitmap?.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        part.renameTo(file)
    }

    private const val PARALLEL = 2
    private const val MAX_FAILURES = 3
    private const val MAX_FILES = 8000
    private const val MISSING_TIME = 3 * 24 * 3600 * 1000L
}
