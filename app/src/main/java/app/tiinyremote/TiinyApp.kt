package app.tiinyremote

import android.app.Application

/** Starts before anything else, in every part of the app (screens and background work alike). */
class TiinyApp : Application(), androidx.lifecycle.ViewModelStoreOwner {
    /** The app's own view models (the connection's, 5.8.21): they live as long as the app, not one screen. */
    override val viewModelStore = androidx.lifecycle.ViewModelStore()

    /** The connection's view model: made here when no screen is open (Stay connected), the same one the screen uses. */
    fun main(): MainViewModel = androidx.lifecycle.ViewModelProvider(
        this, androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.getInstance(this),
    )[MainViewModel::class.java]

    override fun onCreate() {
        super.onCreate()
        CrashNote.install(this) // first: a crash anywhere after this is written down for the next start
        HomeGuard.app = this
        Direct.app = this
        // The NAS agent's pinned certificates and the app's name: also for work WorkManager starts with no screen open.
        NasAgent.init(this)
        // After a restore: its passwords and sealed files sealed again with this phone's key, before any work runs
        // (the weekly backup, say) that could otherwise send them on still unsealed.
        Backup.applySecrets(this)
        Sampling.init(this) // each model's own sampling values (5.8.27)
        Learnt.init(this) // what the Tiiny told the app about a model, kept across starts (5.8.57)
        FitsLearnt.init(this) // the free NPU memory at which a model's start failed (5.8.84)
        OsSeen.init(this) // the TiinyOS service version, for the statistics (5.8.103)
        ModelFresh.init(this) // a model's kept measurements start afresh when it was updated (5.8.96)
        CodeSeal.init(this) // Code and project files sealed while the app lock is on (5.8.21)
        Pace.init(this)
        // Stay connected (5.8.22): the checks start with the app, not with its screen, so they go on also when Android
        // started the app again by itself (it had ended it to save memory: 9 Dec, the Tiiny unlocked only once opened).
        if (Store(this).load().stayConnected && !StayConnected.quitted(this)) {
            android.os.Handler(mainLooper).post { runCatching { main() } }
        }
        // After start-up, and never fatal: WorkManager may not be ready this early (tests set it up later).
        android.os.Handler(mainLooper).post { runCatching { StayConnected.schedule(this) } }
        // Files shared last time (a chat as PDF or text, a project as .zip): the other app has them by now. An encrypted
        // chat's export doesn't stay on the phone in plain text.
        // Only those older than ten minutes (5.8.31; an hour before, so a plain copy of an encrypted chat could lie
        // there that long): a share the other app is still reading (Android restarted the app for it) stays.
        kotlin.concurrent.thread(name = "share-cleanup") {
            val old = System.currentTimeMillis() - 600_000
            java.io.File(cacheDir, "share").listFiles()?.filter { it.lastModified() < old }?.forEach { it.deleteRecursively() }
            // A camera photo left behind (5.8.26): Android ended the app while the camera was open, so it was never read and deleted.
            java.io.File(cacheDir, "camera").listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        }
        // The log from before this start (encrypted on the phone), unless turned off in Privacy and backup.
        LogKeep.start(this, runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?")
        // The quantum-safe TLS loads a native library. If the last start ended while loading it (a crash no note can
        // catch), this start goes without it (Android's own TLS), so the app opens and can say what happened.
        val p = getSharedPreferences("crash", MODE_PRIVATE)
        if (p.getBoolean("tls_loading", false)) {
            p.edit().putBoolean("tls_loading", false).putBoolean("tls_skipped", true).commit()
            // Not for the NAS agent's and the email's connections either (5.8.28: only the default was left out, so the
            // first contact with the NAS loaded the library after all).
            Tls.skip = true
        } else {
            p.edit().putBoolean("tls_loading", true).commit()
            Tls.install()
            p.edit().putBoolean("tls_loading", false).putBoolean("tls_skipped", false).commit()
        }
    }
}
