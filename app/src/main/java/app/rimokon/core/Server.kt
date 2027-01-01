package app.rimokon.core

import org.json.JSONObject
import java.net.URI

data class Server(val url: String, val user: String = "", val password: String = "", val name: String = "") {
    /** Address without the scheme, for display. */
    val label get() = url.substringAfter("://").trimEnd('/')

    /** The name given by the user, or else the address. */
    val displayName get() = name.ifEmpty { label }

    fun toJson(): JSONObject = JSONObject().put("url", url).put("user", user).put("password", password).put("name", name)

    companion object {
        /** The port of Rimokon Server. */
        const val DEFAULT_PORT = 8890
        const val BEEFWEB_PORT = 8880

        fun fromJson(o: JSONObject) = Server(o.getString("url"), o.optString("user"), o.optString("password"), o.optString("name"))

        /**
         * Accepts what people actually type ("192.168.1.5", "mypc:8880", a URL pasted from the browser)
         * and returns a base URL ending in "/", or null if it can't be an address.
         * [defaultPort] is only assumed when no scheme is given.
         */
        fun normalize(input: String, defaultPort: Int = DEFAULT_PORT): String? {
            var text = input.trim().substringBefore('#').substringBefore('?')
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val hasScheme = "://" in text
            if (!hasScheme) text = "http://$text"
            val uri = try { URI(text) } catch (e: Exception) { return null }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            // Credentials have their own fields, and names with "_" have no host in java.net.URI
            if (uri.rawUserInfo != null) return null
            val host = uri.host ?: return null
            val port = when {
                uri.port in 1..65535 -> ":${uri.port}"
                uri.port != -1 -> return null
                hasScheme -> ""
                else -> ":$defaultPort"
            }
            return "$scheme://$host$port" + uri.rawPath.orEmpty().trimEnd('/') + "/"
        }
    }
}
