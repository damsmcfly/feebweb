package app.beefdroid

import android.app.Application
import app.beefdroid.ui.Thumbnails

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        Settings.applyBrightness(this)
        Thumbnails.init(this)
        Player.init(this)
    }
}
