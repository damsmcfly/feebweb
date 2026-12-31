package app.beefdroid.ui

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.SectionIndexer
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.Settings
import app.beefdroid.core.ApiException
import app.beefdroid.core.BeefwebClient
import app.beefdroid.core.LibraryFilter
import app.beefdroid.core.LibraryGroup
import app.beefdroid.core.LibraryInfo
import app.beefdroid.core.LibraryKind
import app.beefdroid.core.LibraryTrack
import app.beefdroid.core.formatTime
import java.text.Normalizer

/** Browses and searches the media library of the player, for all views of the media tab except folders. */
class LibraryScreen(activity: MainActivity) : Screen(activity) {
    private sealed class Row {
        class Header(val title: Int) : Row()
        class Group(val kind: LibraryKind, val group: LibraryGroup) : Row()
        class Song(val track: LibraryTrack, val showAlbum: Boolean) : Row()
    }

    /** A list on the way to the current one. [kind] is null for a list of tracks, and [search] for the results of a search. */
    private class Level(val title: String, val kind: LibraryKind?, val filter: LibraryFilter, val search: Boolean = false) {
        val rows = ArrayList<Row>()
        var isLoaded = false
        var isLoading = false
        var position = 0
        var offset = 0
        /** Letters for the fast scroller, and the first row of each. */
        var letters = emptyList<Pair<String, Int>>()
    }

    private val title = activity.label(20f, bold = true)
    private val count = activity.label(13f, R.color.text_dim)
    private val up = activity.iconButton(R.drawable.ic_back, R.string.back) { back() }
    private val add = activity.iconButton(R.drawable.ic_add, R.string.add_to_playlist) { showMenu(level.title, level.filter) }
    private val search = activity.input(R.string.search_hint)
    private val list = activity.list()
    private val empty = EmptyView(activity)
    private val adapter = RowAdapter()
    private val levels = ArrayList<Level>()
    private val level get() = levels.last()
    private var info: LibraryInfo? = null

    /** Changes whenever running requests are of no use anymore. */
    private var generation = 0
    private val searching = Runnable { search() }

    override val view: View = activity.column {
        val c = activity
        put(c.row {
            setPadding(c.dp(4), c.dp(8), c.dp(4), c.dp(8))
            minimumHeight = c.dp(64)
            put(up, 48, 48)
            put(c.column {
                setPadding(c.dp(16), 0, c.dp(8), 0)
                put(title, FILL)
                put(count, FILL)
                put(search, FILL, 52)
            }, 0, WRAP, 1f)
            put(add, 48, 48)
        }, FILL)
        val frame = FrameLayout(c)
        frame.addView(list)
        frame.addView(empty)
        list.emptyView = empty
        list.adapter = adapter
        list.isFastScrollEnabled = true
        list.setOnItemClickListener { _, _, i, _ -> adapter.getItem(i)?.let(::open) }
        list.setOnItemLongClickListener { _, _, i, _ -> adapter.getItem(i)?.let(::showMenu); true }
        put(frame, FILL, 0, 1f)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                Player.main.removeCallbacks(searching)
                Player.main.postDelayed(searching, 350)
            }
        })
    }

    // --- Screen ---

    fun open(view: MediaScreen.View) {
        generation++
        levels.clear()
        levels += topLevel(view)
        adapter.notifyDataSetChanged()
    }

    private fun topLevel(view: MediaScreen.View): Level {
        val name = activity.getString(view.title)
        return when (view) {
            MediaScreen.View.ARTISTS -> Level(name, LibraryKind.ARTISTS, LibraryFilter())
            MediaScreen.View.GENRES -> Level(name, LibraryKind.GENRES, LibraryFilter())
            MediaScreen.View.COMPOSERS -> Level(name, LibraryKind.COMPOSERS, LibraryFilter())
            MediaScreen.View.SEARCH -> Level(name, null, LibraryFilter(), search = true)
            else -> Level(name, LibraryKind.ALBUMS, LibraryFilter())
        }
    }

    override fun show() {
        if (levels.isEmpty()) open(Settings.mediaView)
        display()
        check()
    }

    override fun update(change: Player.Change) {
        if (change == Player.Change.CONNECTION && Player.connection == Player.Connection.ON) check()
    }

    override fun reset() {
        generation++
        info = null
        levels.clear()
        adapter.notifyDataSetChanged()
    }

    override fun back(): Boolean {
        if (levels.size <= 1) return false
        generation++
        levels.removeAt(levels.lastIndex)
        display()
        load()
        return true
    }

    private fun display() {
        val l = level
        up.visibility = if (levels.size > 1) View.VISIBLE else View.GONE
        title.visibility = if (l.search) View.GONE else View.VISIBLE
        search.visibility = if (l.search) View.VISIBLE else View.GONE
        // Adding the whole library by accident would be no fun
        add.visibility = if (levels.size > 1) View.VISIBLE else View.GONE
        title.text = l.title.ifEmpty { activity.getString(R.string.unknown) }
        adapter.notifyDataSetChanged()
        list.setSelectionFromTop(l.position, l.offset)
        showCount()
        val keyboard = activity.getSystemService(InputMethodManager::class.java)
        if (l.search && l.rows.isEmpty()) {
            search.requestFocus()
            keyboard.showSoftInput(search, 0)
        } else {
            keyboard.hideSoftInputFromWindow(list.windowToken, 0)
        }
    }

    private fun showCount() {
        val l = level
        count.visibility = if (l.search || l.rows.isEmpty()) View.GONE else View.VISIBLE
        count.text = if (l.isLoaded) l.rows.size.toString() else activity.getString(R.string.loading)
    }

    // --- Loading ---

    /** Finds out whether there is a library, and whether it has changed since we last looked. */
    private fun check() {
        if (info == null) empty.show(activity.getString(R.string.loading))
        Player.load({ c ->
            try {
                c.libraryInfo()
            } catch (e: ApiException) {
                if (e.status == 404) null else throw e
            }
        }, { found ->
            val old = info
            info = found
            when {
                found == null -> empty.show(activity.getString(R.string.library_missing))
                !found.isAvailable -> empty.show(activity.getString(R.string.library_disabled))
                !found.isReady -> {
                    empty.show(activity.getString(R.string.library_starting))
                    Player.main.postDelayed({ if (list.isShown && info?.isReady == false) check() }, 2000)
                }
                else -> {
                    if (old != null && old.revision != found.revision) {
                        generation++
                        for (l in levels) { l.isLoaded = false; l.isLoading = false }
                    }
                    load()
                }
            }
        }) { empty.show(it) }
    }

    private fun load() {
        val l = levels.lastOrNull() ?: return
        if (l.isLoaded || info?.isReady != true) return
        if (l.search) return search()
        generation++
        l.isLoading = true
        empty.show(activity.getString(R.string.loading))
        loadPart(l, 0, ArrayList())
    }

    /** Loads the list in parts, and shows the first one while the others are on their way. */
    private fun loadPart(l: Level, offset: Int, rows: ArrayList<Row>) {
        val g = generation
        Player.load({ c -> fetch(c, l, offset) }, { (total, part) ->
            if (g == generation) {
                rows += part
                val done = part.isEmpty() || rows.size >= total
                // A reload replaces the old list at the end only
                if (done || l.rows.size < rows.size) {
                    l.rows.clear()
                    l.rows += rows
                }
                if (done) {
                    l.isLoaded = true
                    l.isLoading = false
                    l.letters = letters(l)
                    empty.show(activity.getString(R.string.nothing_here))
                } else {
                    loadPart(l, rows.size, rows)
                }
                adapter.notifyDataSetChanged()
                showCount()
            }
        }) { message -> if (g == generation) { l.isLoading = false; empty.show(message) } }
    }

    private fun fetch(c: BeefwebClient, l: Level, offset: Int): Pair<Int, List<Row>> {
        val kind = l.kind
        if (kind != null) {
            val page = c.libraryGroups(kind, l.filter, offset, PART)
            return page.totalCount to page.items.map { Row.Group(kind, it) }
        }
        val page = c.libraryTracks(l.filter, offset, PART)
        return page.totalCount to page.items.map { Row.Song(it, showAlbum = l.filter.album == null) }
    }

    private fun search() {
        val l = levels.lastOrNull()?.takeIf { it.search } ?: return
        if (info?.isReady != true) return
        val g = ++generation
        val query = search.text.toString().trim()
        if (query.isEmpty()) {
            l.rows.clear()
            adapter.notifyDataSetChanged()
            empty.show(activity.getString(R.string.search_library))
            return
        }
        val filter = LibraryFilter(query = query)
        if (l.rows.isEmpty()) empty.show(activity.getString(R.string.loading))
        Player.load({ c ->
            val rows = ArrayList<Row>()
            fun put(header: Int, found: List<Row>) { if (found.isNotEmpty()) { rows += Row.Header(header); rows += found } }
            put(R.string.artists, c.libraryGroups(LibraryKind.ARTISTS, filter, 0, 10).items.map { Row.Group(LibraryKind.ARTISTS, it) })
            put(R.string.albums, c.libraryGroups(LibraryKind.ALBUMS, filter, 0, 30).items.map { Row.Group(LibraryKind.ALBUMS, it) })
            put(R.string.tracks, c.libraryTracks(filter, 0, 200).items.map { Row.Song(it, showAlbum = true) })
            rows
        }, {
            if (g == generation) {
                l.rows.clear()
                l.rows += it
                l.isLoaded = true
                empty.show(activity.getString(R.string.no_results))
                adapter.notifyDataSetChanged()
                list.setSelection(0)
            }
        }) { if (g == generation) empty.show(it) }
    }

    private fun letters(l: Level): List<Pair<String, Int>> {
        if (l.kind == null || l.rows.size < 50) return emptyList()
        val result = ArrayList<Pair<String, Int>>()
        l.rows.forEachIndexed { i, row ->
            val name = Normalizer.normalize((row as? Row.Group)?.group?.name.orEmpty().take(1), Normalizer.Form.NFD).take(1).uppercase()
            val letter = if (name.isEmpty() || !name[0].isLetter()) "#" else name
            if (result.lastOrNull()?.first != letter) result += letter to i
        }
        return result
    }

    // --- Actions ---

    private fun filterOf(row: Row.Group): LibraryFilter {
        val g = row.group
        return when (row.kind) {
            LibraryKind.ALBUMS -> LibraryFilter(artist = g.artist, album = g.name)
            LibraryKind.ARTISTS -> LibraryFilter(artist = g.name)
            LibraryKind.GENRES -> LibraryFilter(genre = g.name)
            LibraryKind.COMPOSERS -> LibraryFilter(composer = g.name)
        }
    }

    private fun open(row: Row) {
        when (row) {
            is Row.Header -> {}
            is Row.Song -> showMenu(row)
            is Row.Group -> {
                level.position = list.firstVisiblePosition
                level.offset = list.getChildAt(0)?.top ?: 0
                generation++
                // Straight to the tracks if there are no albums to choose from
                val kind = if (row.kind == LibraryKind.ALBUMS || row.group.albumCount == 0) null else LibraryKind.ALBUMS
                levels += Level(row.group.name, kind, filterOf(row))
                display()
                load()
            }
        }
    }

    private fun showMenu(row: Row) {
        when (row) {
            is Row.Header -> {}
            is Row.Song -> showMenu(row.track.title, LibraryFilter(ref = row.track.ref))
            is Row.Group -> showMenu(row.group.name, filterOf(row))
        }
    }

    private fun showMenu(name: String, filter: LibraryFilter) {
        val playlist = activity.selectedPlaylist ?: return activity.toast(R.string.no_playlist)
        fun add(replace: Boolean, play: Boolean) =
            Player.run({ activity.toast(R.string.added) }) { it.addFromLibrary(playlist.id, filter, replace, play) }
        // The tracks of an artist can be reached this way too, without going through the albums
        val all = if (filter.album == null && filter.ref == null && level.kind != null)
            arrayOf(R.string.show_tracks to { showTracks(name, filter) }) else emptyArray()
        activity.menu(
            name.ifEmpty { activity.getString(R.string.unknown) } + " → " + playlist.title,
            R.string.add_and_play to { add(replace = false, play = true) },
            R.string.add_to_playlist to { add(replace = false, play = false) },
            R.string.replace_and_play to {
                activity.confirm(activity.getString(R.string.replace_question, playlist.title), R.string.replace) { add(replace = true, play = true) }
            },
            *all
        )
    }

    private fun showTracks(name: String, filter: LibraryFilter) {
        level.position = list.firstVisiblePosition
        level.offset = list.getChildAt(0)?.top ?: 0
        generation++
        levels += Level(name, null, filter)
        display()
        load()
    }

    private inner class RowAdapter : BaseAdapter(), SectionIndexer {
        private val rows get() = levels.lastOrNull()?.rows.orEmpty()
        private val letters get() = levels.lastOrNull()?.letters.orEmpty()

        override fun getCount() = rows.size
        override fun getItem(position: Int): Row? = rows.getOrNull(position)
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 1 else 0
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = rows.getOrNull(position) !is Row.Header

        override fun getSections(): Array<Any> = letters.map { it.first }.toTypedArray()
        override fun getPositionForSection(section: Int) = letters.getOrNull(section)?.second ?: 0
        override fun getSectionForPosition(position: Int) = letters.indexOfLast { it.second <= position }.coerceAtLeast(0)

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            if (row is Row.Header) {
                val header = convertView as? android.widget.TextView ?: activity.label(14f, R.color.accent, bold = true).apply {
                    setPadding(activity.dp(20), activity.dp(16), activity.dp(20), activity.dp(8))
                }
                header.setText(row.title)
                return header
            }
            val view = convertView as? RowView ?: RowView(activity, R.drawable.ic_add, artwork = true)
            when (row) {
                is Row.Group -> bind(view, row)
                is Row.Song -> bind(view, row)
                is Row.Header -> {}
            }
            view.icon.invalidateOutline()
            view.button?.contentDescription = activity.getString(R.string.add_to_playlist)
            view.button?.setOnClickListener { showMenu(row) }
            return view
        }

        private fun bind(view: RowView, row: Row.Group) {
            val g = row.group
            val r = activity.resources
            val tracks = r.getQuantityString(R.plurals.tracks, g.trackCount, g.trackCount)
            val details = if (row.kind == LibraryKind.ALBUMS) listOf(g.artist, g.year)
                else listOf(if (g.albumCount > 0) r.getQuantityString(R.plurals.albums, g.albumCount, g.albumCount) else "", tracks)
            val icon = when (row.kind) {
                LibraryKind.ALBUMS -> R.drawable.ic_album
                LibraryKind.ARTISTS -> R.drawable.ic_person
                LibraryKind.GENRES -> R.drawable.ic_genres
                LibraryKind.COMPOSERS -> R.drawable.ic_composer
            }
            view.bind(g.name.ifEmpty { activity.getString(R.string.unknown) }, details.filter { it.isNotEmpty() }.joinToString(" · "), "", icon)
            if (Settings.showArtwork && (row.kind == LibraryKind.ALBUMS || row.kind == LibraryKind.ARTISTS))
                Thumbnails.showLibrary(view.icon, g.artist.ifEmpty { g.name }, if (row.kind == LibraryKind.ALBUMS) g.name else "", g.firstTrack)
            else Thumbnails.cancel(view.icon)
        }

        private fun bind(view: RowView, row: Row.Song) {
            val t = row.track
            val number = if (!row.showAlbum && t.trackNumber > 0) (if (t.discNumber > 1) "${t.discNumber}." else "") + "${t.trackNumber}. " else ""
            val details = if (row.showAlbum) listOf(t.artist, t.album) else listOf(if (t.artist == t.albumArtist) "" else t.artist)
            view.bind(number + t.title, details.filter { it.isNotEmpty() }.joinToString(" · "), if (t.duration > 0) formatTime(t.duration) else "", R.drawable.ic_note)
            if (Settings.showArtwork) Thumbnails.showLibrary(view.icon, t.albumArtist, t.album.ifEmpty { t.title }, t.ref)
            else Thumbnails.cancel(view.icon)
        }
    }

    private companion object {
        const val PART = 1000
    }
}
