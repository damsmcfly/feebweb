package app.beefdroid.ui

import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import app.beefdroid.MainActivity
import app.beefdroid.Player
import app.beefdroid.R
import app.beefdroid.core.BeefwebClient
import app.beefdroid.core.Discovery
import app.beefdroid.core.Server
import kotlin.concurrent.thread

/** Chooses the computer to control. */
class ServerScreen(activity: MainActivity) : Screen(activity) {
    private val address = activity.input(R.string.address_hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    private val user = activity.input(R.string.user)
    private val password = activity.input(R.string.password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    private val message = activity.label(14f, R.color.text_dim, lines = 8)
    private val connect = activity.button(R.string.connect) { connect() }
    private val find = activity.button(R.string.find, primary = false) { find() }
    private val found = activity.column()
    private val saved = activity.column()
    private var busy = false

    override val view: View = ScrollView(activity).apply {
        val c = activity
        isFillViewport = true
        addView(c.column {
            setPadding(c.dp(24), c.dp(16), c.dp(24), c.dp(24))
            put(c.label(26f, bold = true).apply { setText(R.string.connect_title) }, FILL)
            put(c.label(15f, R.color.text_dim, lines = 8).apply { setText(R.string.connect_help) }, FILL).setPadding(0, c.dp(8), 0, c.dp(16))
            put(find, FILL)
            put(found, FILL)
            space()
            put(address, FILL)
            space()
            put(c.row {
                put(user, 0, 52, 1f)
                put(View(c), 12, 1)
                put(password, 0, 52, 1f)
            }, FILL)
            space()
            put(connect, FILL)
            put(message, FILL).setPadding(0, c.dp(12), 0, 0)
            put(saved, FILL)
        })
    }

    private fun LinearLayout.space() { put(View(context), FILL, 12) }

    override fun update(change: Player.Change) {}

    override fun show() {
        val current = Player.server
        if (current != null && address.text.isEmpty()) fill(current)
        message.text = if (Player.connection == Player.Connection.FAILED) Player.connectionError else ""
        showSaved()
    }

    private fun fill(s: Server) {
        address.setText(if (s.url.startsWith("http://")) s.label else s.url)
        user.setText(s.user)
        password.setText(s.password)
    }

    private fun showSaved() {
        saved.removeAllViews()
        if (Player.servers.isEmpty()) return
        saved.put(activity.label(13f, R.color.text_dim, bold = true).apply { setText(R.string.saved) }, FILL)
            .setPadding(0, activity.dp(24), 0, activity.dp(4))
        for (s in Player.servers) saved.put(serverRow(s.label, s.user, R.drawable.ic_close) { fill(s); connect() }.also { row ->
            row.button?.contentDescription = activity.getString(R.string.forget)
            row.button?.setOnClickListener {
                activity.confirm(activity.getString(R.string.forget_question, s.label), R.string.forget) {
                    Player.forget(s)
                    showSaved()
                }
            }
        }, FILL)
    }

    private fun serverRow(title: String, details: String, trailing: Int, action: () -> Unit) =
        RowView(activity, trailing).apply {
            setPadding(activity.dp(4), activity.dp(8), 0, activity.dp(8))
            bind(title, details, "", R.drawable.ic_speaker)
            setOnClickListener { action() }
        }

    private fun find() {
        if (busy) return
        setBusy(true)
        found.removeAllViews()
        message.setText(R.string.searching)
        thread {
            Discovery.scan { result ->
                Player.main.post {
                    val s = result.server
                    val details = if (result.needsPassword) activity.getString(R.string.needs_password) else result.title
                    found.put(serverRow(s.label, details, 0) {
                        // Keep a password we already know for this address
                        fill(Player.servers.find { it.url == s.url } ?: s)
                        if (result.needsPassword && password.text.isEmpty()) user.requestFocus() else connect()
                    }, FILL)
                }
            }
            Player.main.post {
                setBusy(false)
                message.setText(if (found.childCount == 0) R.string.none_found else R.string.tap_to_connect)
            }
        }
    }

    private fun connect() {
        if (busy) return
        val url = Server.normalize(address.text.toString())
        if (url == null) {
            message.setText(R.string.bad_address)
            return
        }
        val server = Server(url, user.text.toString(), password.text.toString())
        activity.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(address.windowToken, 0)
        setBusy(true)
        message.setText(R.string.connecting)
        thread {
            val error = try {
                BeefwebClient(server).playerState()
                null
            } catch (e: Exception) {
                Player.describe(e)
            }
            Player.main.post {
                setBusy(false)
                message.text = error
                if (error == null && !activity.isDestroyed) {
                    Player.use(server)
                    activity.closeServers()
                }
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        for (v in listOf(connect, find)) {
            v.isEnabled = !value
            v.alpha = if (value) 0.5f else 1f
        }
    }
}
