package app.rimokon

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import app.rimokon.core.Playback
import app.rimokon.core.PlayerState
import app.rimokon.ui.color
import app.rimokon.ui.plainAccent

/**
 * The home screen widget. [PlaybackService] keeps it up to date while it runs. Otherwise Android asks for an update
 * every half hour, and its buttons start the service.
 */
class PlayerWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        shown = null
        if (Player.connection == Player.Connection.ON) return show(context)
        if (Player.server == null) return show(context, null, null, context.getString(R.string.widget_connect))
        // Something to see and to tap until the player answers
        show(context)
        val pending = goAsync()
        Player.load({ c ->
            val state = c.query(player = true, playlists = false, queue = false).player
            state to (if (state?.item == null) null else c.currentArtwork()?.let { Player.decode(it, COVER) })
        }, { (state, cover) ->
            show(context, state, cover)
            pending.finish()
        }) {
            show(context, null, null, context.getString(R.string.widget_offline))
            pending.finish()
        }
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        shown = null
        show(context)
    }

    companion object {
        private const val COVER = 320
        private const val LARGE_HEIGHT = 130
        private const val NARROW = 240

        /** What the widgets show, to leave them alone if nothing changed. */
        private var shown: List<Any?>? = null

        // The last state is still good enough if the connection was closed
        private var lastState: PlayerState? = null
        private var lastCover: Bitmap? = null

        /** What the app knows right now, or what it knew last. */
        fun show(context: Context) {
            if (Player.connection == Player.Connection.ON && Player.state != null) show(context, Player.state, Player.smallArtwork)
            else show(context, lastState, lastCover)
        }

        private fun show(context: Context, state: PlayerState?, cover: Bitmap?, message: String? = null) {
            lastState = state
            lastCover = cover
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, PlayerWidget::class.java))
            if (ids.isEmpty()) return
            // The app's setting for light or dark may differ from that of Android
            val themed = Settings.override(context.resources.configuration, withText = false)?.let(context::createConfigurationContext) ?: context
            val item = state?.item
            val title = message ?: item?.title ?: context.getString(R.string.nothing_playing)
            val artist = if (message != null) Player.server?.displayName.orEmpty() else item?.artist.orEmpty()
            val isPlaying = state?.playback == Playback.PLAYING
            val colors = listOf(R.color.background, R.color.surface, R.color.text, R.color.text_dim).map(themed::color) + themed.plainAccent()
            val content = listOf(title, artist, isPlaying, cover, colors, Settings.corners)
            if (content == shown) return
            shown = content
            val picture = picture(themed, cover)
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                // These two are for the upright phone
                val isLarge = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) >= LARGE_HEIGHT
                val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                val views = RemoteViews(context.packageName, if (isLarge) R.layout.widget_large else R.layout.widget_small)
                views.setInt(R.id.widget_back, "setColorFilter", colors[0])
                views.setTextViewText(R.id.widget_title, title)
                views.setTextColor(R.id.widget_title, colors[2])
                views.setTextViewText(R.id.widget_artist, artist)
                views.setTextColor(R.id.widget_artist, colors[3])
                views.setViewVisibility(R.id.widget_artist, if (artist.isEmpty()) View.GONE else View.VISIBLE)
                views.setImageViewBitmap(R.id.widget_cover, picture)
                views.setImageViewResource(R.id.widget_toggle, if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
                views.setInt(R.id.widget_toggle, "setColorFilter", colors[4])
                views.setInt(R.id.widget_previous, "setColorFilter", colors[2])
                views.setInt(R.id.widget_next, "setColorFilter", colors[2])
                views.setViewVisibility(R.id.widget_previous, if (!isLarge && width in 1 until NARROW) View.GONE else View.VISIBLE)
                views.setOnClickPendingIntent(R.id.widget_content, PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
                ))
                views.setOnClickPendingIntent(R.id.widget_previous, command(context, PlaybackService.PREVIOUS))
                views.setOnClickPendingIntent(R.id.widget_toggle, command(context, PlaybackService.TOGGLE))
                views.setOnClickPendingIntent(R.id.widget_next, command(context, PlaybackService.NEXT))
                manager.updateAppWidget(id, views)
            }
        }

        private fun command(context: Context, action: String) = PendingIntent.getForegroundService(
            context, 0, Intent(context, PlaybackService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE
        )

        /** The middle of [cover] with the corners from the settings, or a note if there is none. */
        private fun picture(context: Context, cover: Bitmap?): Bitmap {
            val result = Bitmap.createBitmap(COVER, COVER, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (cover == null) paint.color = context.color(R.color.surface)
            else paint.shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                val scale = COVER / minOf(cover.width, cover.height).toFloat()
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((COVER - cover.width * scale) / 2, (COVER - cover.height * scale) / 2)
                })
            }
            val radius = COVER * Settings.corners / 100f
            canvas.drawRoundRect(0f, 0f, COVER.toFloat(), COVER.toFloat(), radius, radius, paint)
            if (cover == null) context.getDrawable(R.drawable.ic_note)?.mutate()?.run {
                setTint(context.color(R.color.text_dim))
                setBounds(COVER / 4, COVER / 4, COVER * 3 / 4, COVER * 3 / 4)
                draw(canvas)
            }
            return result
        }

        fun canBeAdded(context: Context) = AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        /** Android asks the user where it should go. */
        fun add(context: Context) {
            AppWidgetManager.getInstance(context)?.requestPinAppWidget(ComponentName(context, PlayerWidget::class.java), null, null)
        }
    }
}
