package app.beefdroid.ui

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.Settings

class QueueScreen(activity: MainActivity) : Screen(activity) {
    private val list = activity.list()
    private val empty = EmptyView(activity)
    private val adapter = QueueAdapter()
    private var items = Player.visibleQueue

    override val view: View = activity.column {
        val c = activity
        put(c.row {
            setPadding(c.dp(20), c.dp(8), c.dp(4), c.dp(8))
            put(c.label(20f, bold = true).apply { setText(R.string.queue) }, 0, WRAP, 1f)
            put(c.iconButton(R.drawable.ic_clear_all, R.string.clear) {
                if (items.isNotEmpty())
                    c.confirm(c.getString(R.string.clear_queue_question), R.string.clear) { Player.clearQueue() }
            }, 48, 48)
        }, FILL)
        val frame = FrameLayout(c)
        frame.addView(list)
        frame.addView(empty)
        empty.show(c.getString(R.string.empty_queue))
        list.emptyView = empty
        list.adapter = adapter
        list.setOnItemClickListener { _, _, i, _ ->
            val item = adapter.getItem(i)
            val keep = Settings.keepQueuedAhead
            Player.load({ it.playFromQueue(i, item, keep) }, {})
        }
        put(frame, FILL, 0, 1f)
    }

    override fun show() {
        items = Player.visibleQueue
        adapter.notifyDataSetChanged()
    }

    override fun update(change: Player.Change) {
        if (change == Player.Change.QUEUE) show()
    }

    private inner class QueueAdapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? RowView ?: RowView(activity, R.drawable.ic_close)
            val item = getItem(position)
            row.bind(item.title, item.artist, "", R.drawable.ic_note)
            row.button?.contentDescription = activity.getString(R.string.remove_from_queue)
            row.button?.setOnClickListener { Player.run { it.removeFromQueue(position) } }
            return row
        }
    }
}
