package app.tiinyremote

import android.app.Application

/** Starts before anything else, in every part of the app (screens and background work alike). */
class TiinyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashNote.install(this) // first: a crash anywhere after this is written down for the next start
        Tls.install()
    }
}
