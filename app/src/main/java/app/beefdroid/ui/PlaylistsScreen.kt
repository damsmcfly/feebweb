package app.beefdroid.ui

import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.core.Playlist
import app.beefdroid.core.Track

class PlaylistsScreen(activity: MainActivity) : Screen(activity) {
    private val name = activity.label(20f, bold = true)
    private val count = activity.label(13f, R.color.text_dim)
    private val search = activity.input(R.string.search_hint)
    private val searchBar = activity.row()
    private val list = activity.list()
    private val empty = EmptyView(activity)
    private val adapter = TrackAdapter()

    /** null follows the playlist which is selected in the player */
    private var chosenId: String? = null
    private var shownId: String? = null

    // Tracks load in pages while scrolling. Pages of a changed playlist stay visible until replaced.
    private var total = 0
    private val pages = HashMap<Int, List<Track>>()
    private val stale = HashSet<Int>()
    private val loading = HashSet<Int>()
    private var generation = 0
    private var error: String? = null

    /** Tracks may have changed while this screen was hidden. */
    var outdated = false

    // Searching needs the whole playlist
    private var all: List<Track>? = null
    private var loadingAll = false
    private var results: List<Track>? = null

    override val view: View = build()

    /** The playlist this screen shows; the files screen adds to it. */
    val playlist: Playlist?
        get() = Player.playlists.let { all -> all.find { it.id == chosenId } ?: all.find { it.isCurrent } ?: all.firstOrNull() }

    private fun build(): View {
        val c = activity
        list.adapter = adapter
        list.isFastScrollEnabled = true
        list.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, state: Int) {
                if (state == AbsListView.OnScrollListener.SCROLL_STATE_IDLE) loadArtworkAhead()
            }
            override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {}
        })
        list.setOnItemClickListener { _, _, i, _ -> adapter.getItem(i)?.let(::play) }
        list.setOnItemLongClickListener { _, _, i, _ -> adapter.getItem(i)?.let(::showTrackMenu); true }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = filter()
        })
        searchBar.visibility = View.GONE
        searchBar.setPadding(c.dp(16), c.dp(4), c.dp(4), c.dp(8))
        searchBar.put(search, 0, 52, 1f)
        searchBar.put(c.iconButton(R.drawable.ic_close, R.string.close) { closeSearch() }, 48, 48)
        return c.column {
            put(c.row {
                setPadding(c.dp(20), c.dp(8), c.dp(4), c.dp(8))
                put(c.column {
                    put(c.row {
                        put(name)
                        put(c.icon(R.drawable.ic_expand, R.color.text_dim), 24, 24)
                    })
                    put(count)
                    setOnClickListener { choosePlaylist() }
                }, 0, WRAP, 1f)
                put(c.iconButton(R.drawable.ic_target, R.string.show_playing) { showPlaying() }, 48, 48)
                put(c.iconButton(R.drawable.ic_search, R.string.search) { openSearch() }, 48, 48)
                put(c.iconButton(R.drawable.ic_more, R.string.more) { showPlaylistMenu() }, 48, 48)
            }, FILL)
            put(searchBar, FILL)
            val frame = FrameLayout(c)
            frame.addView(list)
            frame.addView(empty)
            list.emptyView = empty
            put(frame, FILL, 0, 1f)
        }
    }

    override fun show() {
        Thumbnails.onProgress = ::showCount
        Thumbnails.onSavedAll = { activity.toast(if (it) R.string.covers_saved else R.string.covers_failed) }
        showPlaylist()
        if (outdated) refresh()
        adapter.notifyDataSetChanged()
    }

    override fun update(change: Player.Change) {
        when (change) {
            Player.Change.PLAYLISTS -> showPlaylist()
            Player.Change.TRACKS -> refresh()
            Player.Change.PLAYER -> adapter.notifyDataSetChanged()
            else -> {}
        }
    }

    override fun reset() {
        chosenId = null
        shownId = null
        pages.clear()
        total = 0
        generation++
        closeSearch()
        adapter.notifyDataSetChanged()
    }

    override fun back(): Boolean {
        if (searchBar.visibility != View.VISIBLE) return false
        closeSearch()
        return true
    }

    private fun showPlaylist() {
        val p = playlist
        // On a narrow screen the arrow has to stay visible next to a long name
        name.maxWidth = activity.resources.displayMetrics.widthPixels - activity.dp(200)
        name.text = p?.title ?: activity.getString(R.string.playlists)
        showCount()
        if (p?.id != shownId) {
            shownId = p?.id
            pages.clear()
            total = p?.itemCount ?: 0
            refresh()
            list.setSelection(0)
        } else if (p != null && p.itemCount != total) {
            refresh()
        }
        showEmptyText()
    }

    private fun showCount() {
        val p = playlist
        val saving = Thumbnails.progress(p?.id)
        count.text = when {
            p == null -> ""
            saving == null -> activity.resources.getQuantityString(R.plurals.tracks, p.itemCount, p.itemCount)
            saving.second == 0 -> activity.getString(R.string.loading)
            else -> activity.getString(R.string.saving_covers, saving.first, saving.second)
        }
    }

    private fun refresh() {
        generation++
        outdated = false
        stale.clear()
        stale += pages.keys
        loading.clear()
        loadingAll = false
        all = null
        error = null
        if (shownId != null) loadPage(list.firstVisiblePosition.takeIf { results == null }?.div(PAGE) ?: 0)
        if (searchBar.visibility == View.VISIBLE) loadAll()
        adapter.notifyDataSetChanged()
    }

    private fun loadArtworkAhead() {
        val id = shownId ?: return
        val next = list.lastVisiblePosition + 1
        if (next > 0) Thumbnails.loadAhead(id, (next until next + AHEAD).filter { results != null || it / PAGE !in stale }.mapNotNull(adapter::getItem))
    }

    private fun showEmptyText() {
        val message = when {
            error != null -> error!!
            results != null -> activity.getString(if (all == null) R.string.loading else R.string.no_results)
            shownId == null -> ""
            else -> activity.getString(R.string.empty_playlist)
        }
        empty.show(message)
    }

    private fun loadPage(page: Int) {
        val id = shownId ?: return
        if (!loading.add(page)) return
        val g = generation
        Player.load({ it.tracks(id, page * PAGE, PAGE) }, { result ->
            if (g == generation) {
                loading -= page
                stale -= page
                pages[page] = result.tracks
                if (total != result.totalCount) {
                    total = result.totalCount
                    pages.keys.removeAll { it * PAGE >= total }
                }
                error = null
                showEmptyText()
                adapter.notifyDataSetChanged()
                list.post { loadArtworkAhead() }
            }
        }) { message ->
            // Stays in "loading", so that scrolling doesn't repeat the failure; the next refresh retries
            if (g == generation) { error = message; showEmptyText() }
        }
    }

    // --- Search ---

    private fun openSearch() {
        searchBar.visibility = View.VISIBLE
        search.requestFocus()
        keyboard().showSoftInput(search, 0)
        loadAll()
    }

    private fun closeSearch() {
        search.setText("")
        searchBar.visibility = View.GONE
        keyboard().hideSoftInputFromWindow(search.windowToken, 0)
    }

    private fun keyboard() = activity.getSystemService(InputMethodManager::class.java)

    private fun loadAll() {
        val id = shownId ?: return
        if (all != null || loadingAll) return
        loadingAll = true
        val g = generation
        Player.load({ it.allTracks(id) }, { if (g == generation) { all = it; filter() } }) {
            if (g == generation) { loadingAll = false; error = it; showEmptyText() }
        }
    }

    private fun filter() {
        val words = search.text.toString().split(' ').filter { it.isNotEmpty() }
        results = if (words.isEmpty()) null else all?.filter { it.matches(words) }.orEmpty()
        showEmptyText()
        adapter.notifyDataSetChanged()
    }

    // --- Actions ---

    private fun play(track: Track) {
        val id = shownId ?: return
        Player.run { it.playItem(id, track.index) }
    }

    private fun showTrackMenu(track: Track) {
        val id = shownId ?: return
        activity.menu(
            track.title,
            R.string.play to { play(track) },
            R.string.add_to_queue to {
                Player.run({ activity.toast(R.string.added_to_queue) }) { it.enqueue(id, track.index) }
            },
            R.string.remove_from_playlist to { Player.run { it.removeTrack(id, track.index) } }
        )
    }

    private fun choosePlaylist() {
        val playlists = Player.playlists
        if (playlists.isEmpty()) return
        activity.choose(activity.getString(R.string.playlists), playlists.map { it.title }, playlists.indexOf(playlist)) {
            closeSearch()
            chosenId = playlists[it].id
            showPlaylist()
        }
    }

    private fun showPlaying() {
        val item = Player.state?.item ?: return
        if (item.index < 0 || Player.playlists.none { it.id == item.playlistId }) return
        closeSearch()
        chosenId = item.playlistId
        showPlaylist()
        list.post { list.setSelectionFromTop(item.index, list.height / 3) }
    }

    private fun showPlaylistMenu() {
        val p = playlist
        val create = R.string.new_playlist to {
            activity.ask(R.string.new_playlist, "", R.string.playlist_name) { title ->
                Player.load({ it.addPlaylist(title) }, { chosenId = it.id; showPlaylist() })
            }
        }
        if (p == null) return activity.menu(activity.getString(R.string.playlists), create)
        activity.menu(
            p.title,
            create,
            R.string.rename to { activity.ask(R.string.rename, p.title, R.string.playlist_name) { title -> Player.run { it.renamePlaylist(p.id, title) } } },
            R.string.sort to {
                activity.menu(
                    activity.getString(R.string.sort),
                    R.string.sort_title to { Player.run { it.sortPlaylist(p.id, "%title%") } },
                    R.string.sort_artist to { Player.run { it.sortPlaylist(p.id, "%artist%|%album%|%discnumber%|%tracknumber%") } },
                    R.string.sort_album to { Player.run { it.sortPlaylist(p.id, "%album%|%discnumber%|%tracknumber%") } },
                    R.string.sort_random to { Player.run { it.shufflePlaylist(p.id) } }
                )
            },
            if (Thumbnails.progress(p.id) != null) R.string.stop_saving_covers to { Thumbnails.stopSaving() }
            else R.string.save_covers to { Thumbnails.saveAll(p.id) },
            R.string.clear to {
                activity.confirm(activity.getString(R.string.clear_question, p.title), R.string.clear) { Player.run { it.clearPlaylist(p.id) } }
            },
            R.string.delete to {
                activity.confirm(activity.getString(R.string.delete_question, p.title), R.string.delete) { Player.run { it.removePlaylist(p.id) } }
            }
        )
    }

    private inner class TrackAdapter : BaseAdapter() {
        override fun getCount() = results?.size ?: total
        override fun getItemId(position: Int) = position.toLong()

        override fun getItem(position: Int): Track? {
            val found = results
            if (found != null) return found.getOrNull(position)
            return pages[position / PAGE]?.getOrNull(position % PAGE)
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? RowView ?: RowView(activity, artwork = true)
            if (results == null) {
                val page = position / PAGE
                if (page !in pages || page in stale) loadPage(page)
            }
            val track = getItem(position)
            if (track == null) {
                row.bind("…", " ", "", R.drawable.ic_note)
                Thumbnails.cancel(row.icon)
            } else {
                val item = Player.state?.item
                val active = item != null && item.index == track.index && item.playlistId == shownId
                val details = listOf(track.artist, track.album).filter { it.isNotEmpty() }.joinToString(" · ")
                row.bind(track.title, details, track.length, R.drawable.ic_note, active)
                shownId?.let { Thumbnails.show(row.icon, it, track, load = results != null || position / PAGE !in stale) }
                row.icon.invalidateOutline()
            }
            return row
        }
    }

    private companion object {
        const val PAGE = 100
        const val AHEAD = 40
    }
}
