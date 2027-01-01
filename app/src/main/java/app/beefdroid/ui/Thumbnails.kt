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
import app.beefdroid.core.BeefwebClient
import app.beefdroid.core.FsEntry
import app.beefdroid.core.LibraryInfo
import app.beefdroid.core.LibraryRef
import app.beefdroid.core.NotServedException
import app.beefdroid.core.Track
import app.beefdroid.core.UnreadableException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Small covers for track lists and folders. Main thread only.
 *
 * They are slow to get: the official Beefweb only serves full-size images, and foobar2000 looks them up one by one on its
 * main thread. So tracks of the same album share one, and small copies are kept on the phone. What is on
 * screen goes first, then the next rows. When there is nothing else to do, the covers of all playlists are
 * saved in advance, and those which aren't in any playlist anymore are deleted.
 *
 * Pictures in folders are plain files, which beefweb reads on other threads. So they have a lane of their own.
 */
object Thumbnails {
    /** Where a request gets its cover from. All but TRACK are read by beefweb on its own threads. */
    private enum class Source { TRACK, FOLDER, LIBRARY }

    private class Request(val key: String, val file: File, val source: Source, val fetch: (BeefwebClient) -> Bitmap?) {
        val isFolder get() = source == Source.FOLDER
        val isTrack get() = source == Source.TRACK
        val views = HashSet<ImageView>()
        var ahead = false
        var attempts = 0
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
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val missing = HashSet<String>()

    /** Covers known to be saved, so there is no need to load them ahead. */
    private val onDisk = HashSet<String>()

    /** Everything unfinished. A request that isn't in here anymore was given up. */
    private val requests = HashMap<String, Request>()
    /** First we look for a saved copy, */
    private val toRead = ArrayList<Request>()
    private var isReading = false

    /** Shows which covers are still on their way. Without a request there won't be one. */
    private val pulse = Pulse<ImageView> { view -> requests[view.tag]?.let { view in it.views } == true }

    /** and then wait for a download. */
    private val waiting = ArrayList<Request>()
    private val running = HashSet<Request>()
    private val timings = ArrayDeque<Timing>()

    /** Changes with the playlists, whose tracks may then have other numbers. */
    @Volatile private var epoch = 0

    /** Set after some failures in a row, as asking for every folder would be pointless then. */
    private var foldersOff = false
    private var folderFailures = 0
    private val unserved = HashSet<String>()
    private var foldersWork = false

    /** Why the last picture of a folder couldn't be shown, for the settings. */
    var folderProblem: String? = null; private set

    /** Whether the player gets covers in the background. Most of the time it waits for the drive, so more at once are faster. */
    private var isFast = false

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
    private val network = Executors.newFixedThreadPool(PARALLEL_FAST)
    private val folderNetwork = Executors.newFixedThreadPool(PARALLEL_FAST)

    fun init(context: Context) {
        root = File(context.cacheDir, "thumbnails")
        connectivity = context.getSystemService(ConnectivityManager::class.java)
        size = (64 * context.resources.displayMetrics.density).toInt()
        disk.execute {
            for (folder in root.listFiles().orEmpty()) if (folder.name.startsWith(FOLDERS) || folder.name.startsWith(LIBRARY)) {
                val files = folder.listFiles().orEmpty()
                // Earlier versions kept black pictures. As files they are very small.
                for (file in files) if (folder.name.startsWith(FOLDERS) && file.length() < 2_500 && BitmapFactory.decodeFile(file.path)?.let(::isBlank) != false) file.delete()
                if (files.size > MAX_FOLDERS) files.sortedBy { it.lastModified() }.take(files.size / 2).forEach { it.delete() }
            }
        }
    }

    /** Forgets what is in memory, for another player. */
    fun clear() {
        epoch++
        syncedSignature = null
        cancelSync()
        cache.evictAll()
        missing.clear()
        onDisk.clear()
        requests.clear()
        toRead.clear()
        waiting.clear()
        running.clear()
        timings.clear()
        foldersWork = false
        isFast = false
        retryFolders()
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
        val folders = listOf(folderOf(url), pictureFolderOf(url), libraryFolderOf(url))
        disk.execute { folders.forEach { it.deleteRecursively() } }
    }

    fun stats(done: (Stats) -> Unit) {
        fun average(value: (Timing) -> Number) = if (timings.isEmpty()) 0.0 else timings.sumOf { value(it).toDouble() } / timings.size
        val wait = average { it.wait } / 1000
        val download = average { it.download } / 1000
        val megabytes = average { it.bytes } / 1e6
        val folders = listOf(folderOf(Player.server?.url), pictureFolderOf(Player.server?.url), libraryFolderOf(Player.server?.url))
        disk.execute {
            val saved = folders.flatMap { it.listFiles().orEmpty().asList() }.count { it.length() > 0 && !it.name.endsWith(PART) }
            Player.main.post { done(Stats(saved, wait, download, megabytes)) }
        }
    }

    // --- Following the playlists ---

    /** Unfinished requests may be for the wrong tracks now. The screen asks again once it knows the new ones. */
    fun tracksChanged() {
        epoch++
        requests.values.removeAll { it.isTrack }
        toRead.removeAll { it.isTrack }
        waiting.removeAll { it.isTrack }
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
        job.current = trackRequest(keyOf(wanted.track), wanted.playlist, wanted.track)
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
        trackRequest(key, playlist, track).views += view
        pulse.start(view)
        next()
    }

    /** Same for the picture inside a folder. [root] is the music folder which contains it. */
    fun showFolder(view: ImageView, root: FsEntry, folder: FsEntry) {
        val key = folderKey(folder)
        cancel(view)
        view.tag = key
        val cached = cache.get(key)
        if (cached != null) return display(view, cached)
        if (key in missing || key in unserved) return
        folderRequest(key, root, folder).views += view
        pulse.start(view)
        next()
    }

    /** Loads the pictures of all [folders] in the list, not only of those on screen. Replaces the previous list. */
    fun loadFolders(root: FsEntry, folders: List<FsEntry>) {
        requests.values.forEach { if (it.isFolder) it.ahead = false }
        if (!connectivity.isActiveNetworkMetered) for (folder in folders.take(MAX_AHEAD_FOLDERS)) {
            val key = folderKey(folder)
            if (cache.get(key) == null && key !in onDisk && key !in missing && key !in unserved) folderRequest(key, root, folder).ahead = true
        }
        dropUnwanted()
        next()
    }

    /** How many folders are still to be loaded. */
    val foldersLeft get() = requests.values.count { it.isFolder }

    /** Paths of the folders which stay without a picture, whatever the reason. */
    val foldersWithout get() = (missing + unserved).filter { it.startsWith("folder\u0000") }.map { it.substringAfter('\u0000') }

    /** Forgets that the picture of [folder] couldn't be loaded. */
    fun retryFolder(folder: FsEntry) {
        unserved -= folderKey(folder)
        missing -= folderKey(folder)
    }

    private fun folderKey(folder: FsEntry) = "folder\u0000${folder.path}"

    private fun folderRequest(key: String, root: FsEntry, folder: FsEntry) =
        request(key, File(pictureFolderOf(Player.server?.url), nameOf(key)), Source.FOLDER) { c ->
            c.folderArtwork(root.path, folder.path, size) { bytes -> Player.decode(bytes, size)?.takeUnless(::isBlank) }
        }

    /** Only one color all over: a leftover file rather than a cover. */
    private fun isBlank(bitmap: Bitmap): Boolean {
        val first = bitmap.getPixel(0, 0)
        for (x in 0 until bitmap.width step 3) for (y in 0 until bitmap.height step 3) {
            val pixel = bitmap.getPixel(x, y)
            for (shift in intArrayOf(0, 8, 16)) if (abs((pixel shr shift and 0xFF) - (first shr shift and 0xFF)) > 6) return false
        }
        return true
    }

    /** Cover of an album or artist in the media library, found through one of its tracks. */
    fun showLibrary(view: ImageView, artist: String, album: String, ref: LibraryRef) {
        val key = "library\u0000$artist\u0000$album"
        cancel(view)
        view.tag = key
        val cached = cache.get(key)
        if (cached != null) return display(view, cached)
        if (key in missing) return
        val file = File(libraryFolderOf(Player.server?.url), nameOf(key))
        request(key, file, Source.LIBRARY) { c -> c.libraryArtwork(ref, size)?.let { Player.decode(it, size) } }.views += view
        pulse.start(view)
        next()
    }

    /** Tries again, in case the computer has been set up for folders now. */
    fun retryFolders() {
        foldersOff = false
        folderFailures = 0
        unserved.clear()
        missing.removeAll { it.startsWith("folder\u0000") }
    }

    /** Call this when [view] gets used for something else. */
    fun cancel(view: ImageView) {
        pulse.stop(view)
        view.tag = null
        view.scaleType = ImageView.ScaleType.CENTER
        requests.values.forEach { it.views -= view }
        dropUnwanted()
    }

    /** Loads the covers of [tracks], which will probably be shown next. Replaces the previous list. */
    fun loadAhead(playlist: String, tracks: List<Track>) {
        requests.values.forEach { if (it.isTrack) it.ahead = false }
        for (track in tracks) {
            val key = keyOf(track)
            if (cache.get(key) == null && key !in onDisk && key !in missing) trackRequest(key, playlist, track).ahead = true
        }
        dropUnwanted()
        next()
    }

    private fun keyOf(track: Track) =
        if (track.album.isEmpty()) "${track.artist}\u0000\u0000${track.title}" else "${track.artist}\u0000${track.album}"

    private fun hash(text: String) =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun folderOf(url: String?) = File(root, "player-" + hash(url.orEmpty()))
    private fun pictureFolderOf(url: String?) = File(root, FOLDERS + hash(url.orEmpty()))
    private fun libraryFolderOf(url: String?) = File(root, LIBRARY + hash(url.orEmpty()))
    private fun nameOf(key: String) = hash("${Player.server?.url}\u0000$key")

    private fun dropUnwanted() {
        for (list in listOf(toRead, waiting))
            list.removeAll { r -> (r.views.isEmpty() && !r.ahead && r !== sync?.current).also { if (it) requests -= r.key } }
    }

    private fun display(view: ImageView, bitmap: Bitmap) {
        pulse.stop(view)
        view.imageTintList = null
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(bitmap)
    }

    private fun trackRequest(key: String, playlist: String, track: Track) =
        request(key, File(folderOf(Player.server?.url), nameOf(key)), Source.TRACK) { c ->
            c.artwork(playlist, track.index, size) { wait, download, bytes ->
                Player.main.post {
                    timings += Timing(wait, download, bytes)
                    if (timings.size > 20) timings.removeFirst()
                }
            }?.let { Player.decode(it, size) }
        }

    /** Joins an unfinished request, or starts one by looking for a saved copy. */
    private fun request(key: String, file: File, source: Source, fetch: (BeefwebClient) -> Bitmap?): Request {
        requests[key]?.let { return it }
        val request = Request(key, file, source, fetch)
        requests[key] = request
        toRead += request
        // The caller still has to say what the request is for
        Player.main.post(::readNext)
        return request
    }

    /** Reads saved covers one by one. What is on screen comes first, and of the others it only checks that they exist. */
    private fun readNext() {
        if (isReading) return
        dropUnwanted()
        val request = toRead.lastOrNull { it.views.isNotEmpty() } ?: toRead.firstOrNull() ?: return
        toRead -= request
        isReading = true
        val isVisible = request.views.isNotEmpty()
        disk.execute {
            var exists = false
            val saved = try {
                exists = isSaved(request.file)
                if (exists && isVisible) read(request.file) else null
            } catch (e: Exception) {
                null
            }
            Player.main.post {
                isReading = false
                if (requests[request.key] === request) when {
                    saved != null -> finish(request, saved.bitmap)
                    exists && !isVisible -> {
                        onDisk += request.key
                        // It may have come into view meanwhile
                        if (request.views.isNotEmpty()) toRead += request
                        else {
                            requests -= request.key
                            settled(request, true)
                        }
                    }
                    request.isFolder && foldersOff -> requests -= request.key
                    else -> {
                        waiting += request
                        next()
                    }
                }
                readNext()
            }
        }
    }

    private fun finish(request: Request, bitmap: Bitmap?) {
        requests -= request.key
        if (bitmap == null) missing += request.key
        else {
            onDisk += request.key
            // What isn't needed right now must not push out what is
            if (request.views.isNotEmpty() || cache.size() < cache.maxSize() / 2) cache.put(request.key, bitmap)
            for (view in request.views) if (view.tag == request.key) display(view, bitmap)
        }
        settled(request, true)
        if (request.isFolder) onProgress()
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
        while (running.count { !it.isTrack } < if (isFast) PARALLEL_FAST else PARALLEL_FOLDERS) start(
            waiting.firstOrNull { !it.isTrack && it.views.isNotEmpty() } ?: waiting.firstOrNull { !it.isTrack } ?: break
        )
        if (SystemClock.elapsedRealtime() < heldUntil) return
        while (true) {
            val busy = running.count { it.isTrack }
            if (busy >= if (isFast) PARALLEL_FAST else PARALLEL) return
            // The newest one is most likely still on screen. The others must not get in its way.
            start(waiting.lastOrNull { it.isTrack && it.views.isNotEmpty() }
                ?: waiting.firstOrNull { it.isTrack }?.takeIf { running.size < if (isFast) PARALLEL_FAST / 2 else 1 }
                ?: return)
        }
    }

    private fun start(request: Request) {
        waiting -= request
        running += request
        download(request)
    }

    /** For a hiccup of the network, or a drive which has to wake up. */
    private fun retryLater(request: Request) {
        Player.main.postDelayed({
            if (requests[request.key] === request) {
                waiting += request
                dropUnwanted()
                next()
            }
        }, RETRY_DELAY * request.attempts)
    }

    /** Works out whether the computer is set up for this at all. */
    private fun folderResult(request: Request, served: Boolean) {
        if (served) {
            foldersWork = true
            folderFailures = 0
            if (!Settings.foldersServed) Settings.foldersServed = true
            return
        }
        unserved += request.key
        // Once it has worked, a missing picture is just that
        if (foldersWork || foldersOff || ++folderFailures < (if (Settings.foldersServed) 10 else MAX_FAILURES)) return
        foldersOff = true
        Settings.foldersServed = false
        for (r in waiting.filter { it.isFolder }) { waiting -= r; requests -= r.key }
    }

    private fun download(request: Request) {
        var notServed = false
        var unreadable = false
        val started = epoch
        Player.load({ c ->
            if (!isFast && LibraryInfo.ARTWORK_SIZE in c.features()) Player.main.post { isFast = true; next() }
            val bitmap = try { request.fetch(c) } catch (e: NotServedException) { notServed = true; throw e } catch (e: UnreadableException) { unreadable = true; throw e }
            if (request.isTrack && epoch != started) throw IOException("The playlist changed")
            // Saving is a bonus: a full disk shouldn't keep the cover from being shown
            // Looking into a folder is quick, so there is no need to remember that it has no picture
            if (bitmap != null || !request.isFolder) try { write(request.file, bitmap) } catch (e: Exception) { request.file.delete() }
            bitmap
        }, { bitmap ->
            running -= request
            if (request.isFolder && bitmap != null) folderResult(request, true)
            if (requests[request.key] === request) finish(request, bitmap)
            next()
        }, if (request.isTrack) network else folderNetwork) { message ->
            running -= request
            if (request.isFolder) folderProblem = message
            if (notServed) folderResult(request, false)
            if (unreadable) unserved += request.key
            if (requests[request.key] === request) {
                if (request.isFolder && !notServed && !unreadable && ++request.attempts < MAX_ATTEMPTS) retryLater(request)
                else {
                    requests -= request.key
                    settled(request, false)
                    if (request.isFolder) {
                        // Until the list is refreshed
                        unserved += request.key
                        onProgress()
                    }
                }
            }
            next()
        }
    }

    // --- Files ---

    private fun isOld(file: File) = System.currentTimeMillis() - file.lastModified() >= MISSING_TIME

    private fun isSaved(file: File) = file.exists() && (file.length() > 0 || !isOld(file))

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
    private const val FOLDERS = "folders-"
    private const val LIBRARY = "library-"
    private const val MAX_FOLDERS = 10000
    private const val PARALLEL = 2
    private const val PARALLEL_FAST = 6
    private const val PARALLEL_FOLDERS = 4
    private const val MAX_AHEAD_FOLDERS = 300
    private const val MAX_ATTEMPTS = 4
    private const val RETRY_DELAY = 1_500L
    private const val MAX_FAILURES = 3
    private const val SYNC_DELAY = 3_000L
    private const val SYNC_PAUSE = 300L
    private const val SYNC_CHUNK = 500
    private const val MAX_HOLD = 6_000L
    private const val MISSING_TIME = 3 * 24 * 3600 * 1000L
}
