package app.rimokon.ui

import android.text.InputType
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import app.rimokon.MainActivity
import app.rimokon.Player
import app.rimokon.R
import app.rimokon.core.ApiException
import app.rimokon.core.BeefwebClient
import app.rimokon.core.Discovery
import app.rimokon.core.Server
import kotlin.concurrent.thread

/** Chooses the computer to control. */
class ServerScreen(activity: MainActivity) : Screen(activity) {
    private val address = activity.input(R.string.address_hint, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
    private val user = activity.input(R.string.user)
    private val password = activity.input(R.string.password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    private val message = activity.label(14f, R.color.text_dim, lines = 8)
    private val find = activity.button(R.string.find) { find() }
    private val add = activity.button(R.string.add_manually, primary = false) {
        if (card.visibility == View.VISIBLE) closeCard() else openCard(null)
    }
    private val connect = activity.button(R.string.connect) { connectToAddress() }
    private val found = activity.column()
    private val card: LinearLayout = activity.column()
    private val saved = activity.column()
    private var busy = false

    override val view: View = ScrollView(activity).apply {
        val c = activity
        isFillViewport = true
        for (field in listOf(address, user, password)) field.background = c.rounded(R.color.background, 12)
        card.apply {
            background = c.rounded(R.color.surface, 20)
            elevation = c.dp(3).toFloat()
            setPadding(c.dp(16), c.dp(16), c.dp(16), c.dp(16))
            visibility = View.GONE
            put(c.label(17f, bold = true).apply { setText(R.string.add_manually) }, FILL)
            space()
            put(address, FILL)
            space()
            put(user, FILL)
            space()
            put(password, FILL)
            space()
            put(connect, FILL)
        }
        addView(c.column {
            clipToPadding = false
            setPadding(c.dp(MARGIN), c.dp(16), c.dp(MARGIN), c.dp(24))
            put(c.label(26f, bold = true).apply { setText(R.string.connect_title) }, FILL)
            put(c.label(15f, R.color.text_dim, lines = 8).apply { setText(R.string.connect_help) }, FILL).setPadding(0, c.dp(8), 0, c.dp(16))
            put(find, FILL)
            put(found, FILL)
            space()
            put(add, FILL)
            space()
            put(card, FILL)
            put(message, FILL).setPadding(0, c.dp(12), 0, 0)
            put(saved, FILL)
        })
    }

    private fun LinearLayout.space() { put(View(context), FILL, 12) }

    override fun update(change: Player.Change) {}

    override fun show() {
        message.text = if (Player.connection == Player.Connection.FAILED) Player.connectionError else ""
        showSaved()
    }

    // --- The card for an address ---

    private fun openCard(server: Server?) {
        address.setText(if (server == null) "" else if (server.url.startsWith("http://")) server.label else server.url)
        user.setText(server?.user)
        password.setText(server?.password)
        card.visibility = View.VISIBLE
        val field = if (server == null) address else user
        field.requestFocus()
        keyboard().showSoftInput(field, 0)
    }

    private fun closeCard() {
        card.visibility = View.GONE
        keyboard().hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun keyboard() = activity.getSystemService(InputMethodManager::class.java)

    private fun connectToAddress() {
        // The same if the address has a port
        val urls = listOf(Server.DEFAULT_PORT, Server.BEEFWEB_PORT).mapNotNull { Server.normalize(address.text.toString(), it) }.distinct()
        if (urls.isEmpty()) message.setText(R.string.bad_address)
        else connect(urls.map { Server(it, user.text.toString(), password.text.toString()) })
    }

    // --- Saved players ---

    private fun showSaved() {
        saved.removeAllViews()
        if (Player.servers.isEmpty()) return
        saved.put(activity.label(13f, R.color.text_dim, bold = true).apply { setText(R.string.saved) }, FILL)
            .setPadding(0, activity.dp(24), 0, activity.dp(4))
        for (s in Player.servers) {
            val details = listOf(if (s.name.isEmpty()) "" else s.label, s.user).filter { it.isNotEmpty() }.joinToString(" · ")
            val row = serverRow(s.displayName, details, R.drawable.ic_close, R.drawable.ic_edit) { connect(s) }
            row.button?.contentDescription = activity.getString(R.string.forget)
            row.button?.setOnClickListener {
                activity.confirm(activity.getString(R.string.forget_question, s.displayName), R.string.forget) {
                    Player.forget(s)
                    showSaved()
                }
            }
            row.extraButton?.contentDescription = activity.getString(R.string.rename)
            row.extraButton?.setOnClickListener {
                // Without a name, the address is shown again
                activity.ask(R.string.rename, s.name, R.string.player_name, allowEmpty = true) { name ->
                    Player.rename(s, name)
                    showSaved()
                }
            }
            saved.put(row, FILL)
        }
    }

    private fun serverRow(title: String, details: String, trailing: Int, extra: Int, action: () -> Unit) =
        RowView(activity, trailing, extra).apply {
            setPadding(activity.dp(4), activity.dp(8), 0, activity.dp(8))
            bind(title, details, "", R.drawable.ic_computer)
            background = activity.rowBackground()
            setOnClickListener { action() }
        }

    // --- Actions ---

    private fun find() {
        if (busy) return
        closeCard()
        setBusy(true)
        found.removeAllViews()
        message.setText(R.string.searching)
        thread {
            Discovery.scan { result ->
                Player.main.post {
                    val s = result.server
                    val plugin = activity.getString(if (s.url.endsWith(":${Server.BEEFWEB_PORT}/")) R.string.beefweb else R.string.rimokon_server)
                    val details = (if (result.needsPassword) activity.getString(R.string.needs_password) else result.title) + " · " + plugin
                    found.put(serverRow(s.label, details, 0, 0) {
                        // Keep a password we already know for this address
                        val known = Player.servers.find { it.url == s.url } ?: s
                        if (result.needsPassword && known.password.isEmpty()) openCard(known) else connect(known)
                    }, FILL)
                }
            }
            Player.main.post {
                setBusy(false)
                message.setText(if (found.childCount == 0) R.string.none_found else R.string.tap_to_connect)
            }
        }
    }

    private fun connect(server: Server) = connect(listOf(server))

    /** Uses the first one which answers. */
    private fun connect(candidates: List<Server>) {
        if (busy) return
        keyboard().hideSoftInputFromWindow(view.windowToken, 0)
        setBusy(true)
        message.setText(R.string.connecting)
        thread {
            var server = candidates[0]
            var error: Exception? = null
            for (candidate in candidates) {
                val problem = try {
                    BeefwebClient(candidate).playerState()
                    null
                } catch (e: Exception) {
                    e
                }
                // The first problem is the one to tell, unless another one got an answer
                if (problem == null || problem is ApiException || error == null) {
                    server = candidate
                    error = problem
                }
                if (problem == null || problem is ApiException) break
            }
            val (used, failure) = server to error
            Player.main.post {
                setBusy(false)
                message.text = if (failure == null) "" else Player.describe(failure)
                if (activity.isDestroyed) return@post
                if (failure == null) {
                    closeCard()
                    Player.use(used)
                    activity.closeServers()
                } else if ((failure as? ApiException)?.status == 401 && card.visibility != View.VISIBLE) {
                    openCard(used)
                }
            }
        }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        for (v in listOf(connect, find, add)) {
            v.isEnabled = !value
            v.alpha = if (value) 0.5f else 1f
        }
    }
}
