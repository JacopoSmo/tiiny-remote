package app.tiinyremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** A release of Tiiny Remote on GitHub: its version and the .apk to download. */
data class AppRelease(val version: String, val apkUrl: String)

/**
 * Updates of the app itself, from this repository's GitHub Releases: the normal app follows the release marked
 * Latest ("v…", a day after it's built), with Beta on also the newest "beta-…" (at once); "Tiiny Remote Exp" the newest
 * experimental pre-release. The browser downloads the update and Android
 * installs it only if it's signed with the same key as the installed app.
 */
object AppUpdate {
    private const val REPO = "JacopoSmo/tiiny-remote"
    private const val PREFS = "app_update"

    fun experimental(ctx: Context) = ctx.packageName.endsWith(".exp")
    fun appName(ctx: Context) = if (experimental(ctx)) "Tiiny Remote Exp" else "Tiiny Remote"

    /** Beta (Settings → App updates): new versions as soon as they're built, a day before everyone. Same app. */
    fun beta(ctx: Context) = !experimental(ctx) && ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("beta", false)
    fun setBeta(ctx: Context, on: Boolean) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("beta", on).putString("available", "").apply()

    /** Whether [tag] belongs to this app's channel: "exp-…" for Exp; "v…", and with Beta also "beta-…", otherwise. */
    private fun mine(ctx: Context, tag: String): Boolean = when {
        experimental(ctx) -> tag.startsWith("exp-")
        beta(ctx) -> tag.startsWith("v") || tag.startsWith("beta-")
        else -> tag.startsWith("v")
    }
    private fun versionOf(tag: String) = tag.removePrefix("exp-").removePrefix("beta-").removePrefix("v")

    fun installed(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    /** Whether version `a` is newer than `b`, number by number (3.2.10 > 3.2.9; 3.2.0-exp.13 > 3.2.0-exp.12). */
    fun newer(a: String, b: String): Boolean {
        val x = Regex("\\d+").findAll(a).map { it.value.toLong() }.toList()
        val y = Regex("\\d+").findAll(b).map { it.value.toLong() }.toList()
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }
            val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        if (url.startsWith("https://api.github.com/")) c.setRequestProperty("Accept", "application/vnd.github+json") // the feed is XML
        c.setRequestProperty("User-Agent", "TiinyRemote")
        try {
            if (c.responseCode !in 200..299) {
                // GitHub says why (e.g. "API rate limit exceeded"): keep its reason, not just the number.
                val why = try {
                    JSONObject(c.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "").optString("message")
                } catch (e: Exception) {
                    ""
                }
                throw IllegalStateException("GitHub answered HTTP ${c.responseCode}" + if (why.isNotBlank()) ": ${why.take(120)}" else "")
            }
            return c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    /**
     * The newest release for this app's channel, or null if there's none. Asks GitHub's API first; if that refuses
     * (it allows 60 requests an hour per internet address, often shared with others), reads the public releases feed.
     */
    fun latest(ctx: Context): AppRelease? = try {
        fromApi(ctx)
    } catch (e: Exception) {
        ApiLog.once("update-api", "Update check: GitHub's API refused (${e.message}); using the releases feed instead")
        fromFeed(ctx)
    }

    /** From github.com/…/releases.atom: the newest tag of this channel, and its .apk by the name the builds give it. */
    private fun fromFeed(ctx: Context): AppRelease? {
        val exp = experimental(ctx)
        val feed = get("https://github.com/$REPO/releases.atom")
        val tags = Regex("https://github\\.com/$REPO/releases/tag/([A-Za-z0-9._-]+)").findAll(feed).map { it.groupValues[1] }.distinct().toList()
        // The feed holds only the newest ten releases (seen 25 Dec 2026: ten betas, the newest release for everyone 31
        // places further back). With none of this channel among them the feed can't say whether there is an update:
        // said as "couldn't check" (5.8.112), where it said "is the newest".
        if (feedSilent(tags) { mine(ctx, it) }) throw IllegalStateException(FEED_SILENT)
        // The highest version of this channel (a beta and its later "v" twin have the same number).
        val tag = tags.filter { mine(ctx, it) }.maxWithOrNull { a, b -> if (newer(versionOf(a), versionOf(b))) 1 else if (newer(versionOf(b), versionOf(a))) -1 else 0 } ?: return null
        val version = versionOf(tag)
        val apk = (if (exp) "TiinyRemoteExp-" else "TiinyRemote-") + version + ".apk"
        return AppRelease(version, "https://github.com/$REPO/releases/download/$tag/$apk")
    }

    private fun fromApi(ctx: Context): AppRelease? {
        val exp = experimental(ctx)
        val list = if (exp || beta(ctx)) JSONArray(get("https://api.github.com/repos/$REPO/releases?per_page=30"))
        else JSONArray().put(JSONObject(get("https://api.github.com/repos/$REPO/releases/latest")))
        var best: AppRelease? = null
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val tag = o.optString("tag_name")
            if (o.optBoolean("draft") || !mine(ctx, tag)) continue
            if (exp && !o.optBoolean("prerelease")) continue
            val assets = o.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: continue
            val url = apk.optString("browser_download_url")
            // Only this repository's own release files.
            if (!url.startsWith("https://github.com/$REPO/releases/download/")) continue
            val r = AppRelease(versionOf(tag), url)
            if (best == null || newer(r.version, best.version)) best = r
        }
        return best
    }

    /** A newer release than the installed one, or null. Remembered for Settings. */
    fun check(ctx: Context): AppRelease? {
        val r = latest(ctx)?.takeIf { newer(it.version, installed(ctx)) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("checked", System.currentTimeMillis())
            .putString("available", r?.version ?: "")
            .apply()
        return r
    }

    /** The newer version found by the last check, if any (it may have been installed since). */
    fun known(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("available", "")
        ?.takeIf { it.isNotBlank() && newer(it, installed(ctx)) }

    /**
     * Opens the release's .apk in the browser, which downloads it; you install it by opening the download. The app
     * doesn't install apps itself: that permission makes Play Protect warn about the app.
     */
    fun openDownload(ctx: Context, r: AppRelease) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Settings → "Check for updates once a day": a daily check while there's internet, or none. */
    fun schedule(ctx: Context, on: Boolean) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (on) {
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("app-update-check", ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            wm.cancelUniqueWork("app-update-check")
        }
    }
}

/** GitHub's releases feed lists releases, but none of this app's channel: it can't say whether an update is out. */
internal fun feedSilent(tags: List<String>, mine: (String) -> Boolean): Boolean = tags.isNotEmpty() && tags.none(mine)

internal const val FEED_SILENT = "GitHub is limiting requests from this internet address, and its short list of the newest releases holds none for this app's channel. Try again later."

/** The daily check: a notification when a newer version is out (once per version). */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val r = try {
            AppUpdate.check(app)
        } catch (e: Exception) {
            return Result.retry()
        } ?: return Result.success()
        val prefs = app.getSharedPreferences("app_update", Context.MODE_PRIVATE)
        if (prefs.getString("notified", "") != r.version) {
            Notifier.update(app, r.version)
            prefs.edit().putString("notified", r.version).apply()
        }
        return Result.success()
    }
}
