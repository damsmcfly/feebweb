package app.beefdroid.ui

import android.graphics.Bitmap
import android.util.LruCache
import android.widget.ImageView
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.core.Track
import java.util.concurrent.Executors

/**
 * Small covers for track lists. Beefweb only serves full-size images, one per track, so tracks of the
 * same album share one, few load at a time, and rows which scrolled away are skipped. Main thread only.
 */
object Thumbnails {
    private class Request(val key: String, val playlist: String, val index: Int) {
        val views = HashSet<ImageView>()
    }

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val missing = HashSet<String>()
    private val waiting = ArrayList<Request>()
    private val running = HashMap<String, Request>()
    private val executor = Executors.newFixedThreadPool(PARALLEL)

    /** Forgets everything, for another player. */
    fun clear() {
        cache.evictAll()
        missing.clear()
        waiting.clear()
        running.clear()
    }

    /** Fills [view], which must be showing its placeholder. */
    fun show(view: ImageView, playlist: String, track: Track) {
        val key = if (track.album.isEmpty()) "$playlist/${track.index}/${track.title}" else "${track.artist}\u0000${track.album}"
        cancel(view)
        view.tag = key
        val cached = cache.get(key)
        if (cached != null) return display(view, cached)
        if (key in missing) return
        val request = running[key] ?: waiting.find { it.key == key } ?: Request(key, playlist, track.index).also { waiting += it }
        request.views += view
        next()
    }

    /** Call this when [view] gets used for something else. */
    fun cancel(view: ImageView) {
        view.tag = null
        view.scaleType = ImageView.ScaleType.CENTER
        waiting.forEach { it.views -= view }
        waiting.removeAll { it.views.isEmpty() }
    }

    private fun display(view: ImageView, bitmap: Bitmap) {
        view.imageTintList = null
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        view.setImageBitmap(bitmap)
    }

    private fun next() {
        if (running.size >= PARALLEL) return
        // The newest request is most likely still on screen
        val request = waiting.removeLastOrNull() ?: return
        running[request.key] = request
        val size = request.views.first().context.dp(64)
        Player.load({ c -> c.artwork(request.playlist, request.index)?.let { Player.decode(it, size) } }, { bitmap ->
            running -= request.key
            if (bitmap == null) missing += request.key
            else {
                cache.put(request.key, bitmap)
                for (view in request.views) if (view.tag == request.key) display(view, bitmap)
            }
            next()
        }, executor) {
            running -= request.key
            next()
        }
        next()
    }

    private const val PARALLEL = 3
}
