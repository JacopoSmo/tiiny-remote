package app.tiinyremote

import android.app.Application

/** Starts before anything else, in every part of the app (screens and background work alike). */
class TiinyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Tls.install()
    }
}
