package app.rimokon

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import app.rimokon.core.Release
import app.rimokon.ui.applyLook
import app.rimokon.ui.openLink
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The app isn't in a store, so it looks for new versions on GitHub itself. */
object Updates {
    private val INTERVAL = TimeUnit.DAYS.toMillis(1)
    private val main = Handler(Looper.getMainLooper())
    private var isBusy = false

    fun installed(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    /** At most once a day, and only speaks up if there is something new. */
    fun checkIfDue(activity: Activity) {
        // The absolute difference, in case the clock was wrong
        val isDue = Math.abs(System.currentTimeMillis() - Settings.lastUpdateCheck) > INTERVAL
        if (!Settings.checkUpdates || !isDue || isBusy) return
        check(activity) { release, _ ->
            if (release != null && release.version != Settings.skippedUpdate) offer(activity, release)
        }
    }

    /** Answers with the newer version, or null and what to tell the user. */
    fun check(activity: Activity, done: (Release?, Int) -> Unit) {
        isBusy = true
        thread {
            val result = runCatching { Release.latest() }
            main.post {
                isBusy = false
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (result.isFailure) return@post done(null, R.string.update_failed)
                Settings.lastUpdateCheck = System.currentTimeMillis()
                val latest = result.getOrNull()
                when {
                    latest == null -> done(null, R.string.update_none)
                    Release.isNewer(latest.version, installed(activity)) -> done(latest, R.string.update_available)
                    else -> done(null, R.string.up_to_date)
                }
            }
        }
    }

    fun offer(activity: Activity, release: Release) {
        AlertDialog.Builder(activity).setTitle(R.string.update_available)
            .setMessage(activity.getString(R.string.update_message, release.version, installed(activity)))
            .setPositiveButton(R.string.download) { _, _ -> activity.openLink(release.url) }
            .setNegativeButton(R.string.later, null)
            .setNeutralButton(R.string.skip_version) { _, _ -> Settings.skippedUpdate = release.version }
            .show().applyLook()
    }
}
