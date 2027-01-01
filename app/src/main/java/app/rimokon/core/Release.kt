package app.rimokon.core

import org.json.JSONObject
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

/** A version of the app which was published on GitHub. */
class Release(val version: String, val url: String) {
    companion object {
        const val PROJECT = "https://github.com/damsmcfly/rimokon-for-foobar2000"
        /** The plugin for foobar2000. */
        const val SERVER = "https://github.com/damsmcfly/rimokon-server/tree/library"
        private const val LATEST = "https://api.github.com/repos/damsmcfly/rimokon-for-foobar2000/releases/latest"
        private const val TIMEOUT = 10_000

        /** Blocking. Null if nothing was published yet. */
        fun latest(address: String = LATEST): Release? {
            val connection = URL(address).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT
                connection.readTimeout = TIMEOUT
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Rimokon")
                return parse(connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) })
            } catch (e: FileNotFoundException) {
                return null
            } finally {
                connection.disconnect()
            }
        }

        /** The APK itself if there is one, otherwise the page of the release. */
        fun parse(json: String): Release? {
            val release = JSONObject(json)
            val version = release.optString("tag_name").trimStart('v', 'V')
            if (version.isEmpty()) return null
            val assets = release.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }.find { it.optString("name").endsWith(".apk") }
            val url = listOf(apk?.optString("browser_download_url"), release.optString("html_url")).find { it != null && it.startsWith("$PROJECT/") }
            return Release(version, url ?: "$PROJECT/releases")
        }

        /** Number by number, as 2.10 is newer than 2.9. */
        fun isNewer(version: String, than: String): Boolean {
            val a = numbers(version)
            val b = numbers(than)
            for (i in 0 until maxOf(a.size, b.size)) {
                val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
                if (difference != 0) return difference > 0
            }
            return false
        }

        private fun numbers(version: String) = version.split(Regex("\\D+")).mapNotNull { it.toIntOrNull() }
    }
}
