package app.beefdroid.ui

import app.beefdroid.R

/** Everything that can be in the bottom bar. The names are saved in the settings. */
enum class BarItem(val icon: Int, val title: Int) {
    PLAYING(R.drawable.ic_note, R.string.playing),
    PLAYLISTS(R.drawable.ic_list, R.string.playlists),
    QUEUE(R.drawable.ic_queue, R.string.queue),
    /** A menu with all of [media]. */
    MEDIA(R.drawable.ic_library, R.string.media),
    ALBUMS(R.drawable.ic_album, R.string.albums),
    ARTISTS(R.drawable.ic_person, R.string.artists),
    GENRES(R.drawable.ic_genres, R.string.genres),
    COMPOSERS(R.drawable.ic_composer, R.string.composers),
    FOLDERS(R.drawable.ic_folder, R.string.folders),
    SEARCH(R.drawable.ic_search, R.string.search);

    companion object {
        val default = listOf(PLAYING, PLAYLISTS, QUEUE, MEDIA)
        val media = listOf(ALBUMS, ARTISTS, GENRES, COMPOSERS, FOLDERS, SEARCH)
    }
}
