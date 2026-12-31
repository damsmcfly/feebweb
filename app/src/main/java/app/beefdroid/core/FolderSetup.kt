package app.beefdroid.core

import java.net.URLEncoder
import java.security.MessageDigest

/** The part of beefweb's config.json which makes it serve the pictures in the music folders. */
object FolderSetup {
    /** Depends on the folder only, so it stays valid if other folders are added or moved around. */
    internal fun prefix(root: String): String {
        val hash = MessageDigest.getInstance("SHA-1").digest(trim(root).toByteArray())
        return "music-" + hash.take(4).joinToString("") { "%02x".format(it) }
    }

    private fun trim(root: String) = root.trimEnd('/', '\\')

    /** Where [file] is served, relative to the server; null if it isn't inside [root]. */
    internal fun url(root: String, file: String, separator: String): String? {
        fun unify(path: String) = if (separator == "\\") path.replace('\\', '/') else path
        val base = unify(trim(root)) + "/"
        val path = unify(file)
        if (!path.startsWith(base)) return null
        return prefix(root) + "/" + path.removePrefix(base).split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    }

    fun config(roots: List<String>): String {
        fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        return roots.joinToString(",\n", "{\n    \"urlMappings\": {\n", "\n    }\n}\n") { "        ${quote("/" + prefix(it))}: ${quote(it)}" }
    }
}
