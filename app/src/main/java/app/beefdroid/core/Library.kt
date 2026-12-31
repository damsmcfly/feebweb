package app.beefdroid.core

import org.json.JSONObject

/** The media library, which needs the extended version of beefweb. */
data class LibraryInfo(val isAvailable: Boolean, val isReady: Boolean, val revision: Long)

/** Identifies a track in the library, whether it is in a playlist or not. */
data class LibraryRef(val path: String, val subsong: Int)

enum class LibraryKind(val path: String) { ALBUMS("albums"), ARTISTS("artists"), GENRES("genres"), COMPOSERS("composers") }

/** null matches everything. */
data class LibraryFilter(
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val composer: String? = null,
    val query: String? = null,
    val ref: LibraryRef? = null
) {
    internal fun parameters(): List<Pair<String, String>> = listOf(
        "artist" to artist, "album" to album, "genre" to genre, "composer" to composer, "query" to query,
        "path" to ref?.path, "subsong" to ref?.subsong?.toString()
    ).mapNotNull { (name, value) -> value?.let { name to it } }
}

/** An album, artist, genre or composer. [artist] and [date] are only known for albums. */
data class LibraryGroup(
    val name: String,
    val artist: String,
    val date: String,
    val trackCount: Int,
    val albumCount: Int,
    val firstTrack: LibraryRef
) {
    val year get() = yearOf(date)
}

data class LibraryTrack(
    val ref: LibraryRef,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val discNumber: Int,
    val trackNumber: Int,
    val duration: Double
)

class LibraryPage<T>(val totalCount: Int, val items: List<T>)

internal object ParseLibrary {
    fun info(o: JSONObject) = o.getJSONObject("library").let {
        LibraryInfo(it.optBoolean("isAvailable"), it.optBoolean("isReady"), it.optLong("revision"))
    }

    private fun ref(o: JSONObject) = LibraryRef(o.optString("path"), o.optInt("subsong"))

    fun groups(o: JSONObject) = o.getJSONObject("groups").let { page ->
        LibraryPage(page.optInt("totalCount"), Parse.list(page.optJSONArray("items")) {
            LibraryGroup(
                it.optString("name"), it.optString("artist"), it.optString("date"), it.optInt("trackCount"),
                it.optInt("albumCount"), ref(it.getJSONObject("firstTrack"))
            )
        })
    }

    fun tracks(o: JSONObject) = o.getJSONObject("tracks").let { page ->
        LibraryPage(page.optInt("totalCount"), Parse.list(page.optJSONArray("items")) {
            LibraryTrack(
                ref(it), it.optString("title"), it.optString("artist"), it.optString("albumArtist"), it.optString("album"),
                it.optInt("discNumber"), it.optInt("trackNumber"), it.optDouble("duration", 0.0)
            )
        })
    }
}
