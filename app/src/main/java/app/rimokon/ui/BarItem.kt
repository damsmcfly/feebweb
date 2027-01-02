package app.rimokon.ui

import app.rimokon.R

/** Everything that can be in the bottom bar. The names are saved in the settings. */
enum class BarItem(val icon: Int, val title: Int, /** For the bar itself. */ val short: Int = title) {
    PLAYING(R.drawable.ic_note, R.string.playing),
    PLAYLISTS(R.drawable.ic_list, R.string.playlists),
    QUEUE(R.drawable.ic_queue, R.string.queue),
    /** A menu with all of [media]. */
    MEDIA(R.drawable.ic_library, R.string.media),
    ALBUMS(R.drawable.ic_album, R.string.albums),
    ARTISTS(R.drawable.ic_person, R.string.artists),
    GENRES(R.drawable.ic_genres, R.string.genres),
    COMPOSERS(R.drawable.ic_composer, R.string.composers),
    LABELS(R.drawable.ic_label, R.string.labels),
    FOLDERS(R.drawable.ic_folder, R.string.folders),
    RECENT(R.drawable.ic_recent, R.string.recently_added, R.string.recent),
    SEARCH(R.drawable.ic_search, R.string.search),
    /** Replaces the line at the top, which has the same button. */
    SETTINGS(R.drawable.ic_settings, R.string.settings);

    companion object {
        val default = listOf(PLAYING, PLAYLISTS, QUEUE, MEDIA)
        val media = listOf(ALBUMS, ARTISTS, GENRES, COMPOSERS, LABELS, FOLDERS, RECENT, SEARCH)
    }
}
