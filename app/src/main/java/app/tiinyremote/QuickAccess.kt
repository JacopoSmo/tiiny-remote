package app.tiinyremote

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import android.widget.RemoteViews

/**
 * Quick ways in from outside the app: Quick Settings tiles, the home-screen widget and the icon's long-press menu
 * (made in [QuickAccess.shortcuts]). Each opens the app at the right place via MainActivity.OPEN:
 * "dictate" (Chat, recording at once), "chat", "translate_clip" (Translate with what's copied), "gallery".
 */
object QuickAccess {
    private const val TOKEN = "quick_token"

    /**
     * A secret of this install, in every intent the app makes itself. Another app can open MainActivity too (it must
     * be exported for the launcher), but without it, "dictate" and "translate_clip" only open the page: they don't
     * start the microphone or read the clipboard.
     */
    private fun token(ctx: Context): String {
        val p = ctx.getSharedPreferences("quick", Context.MODE_PRIVATE)
        return p.getString(TOKEN, null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString(TOKEN, it).apply() }
    }

    fun intent(ctx: Context, open: String): Intent = Intent(ctx, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .putExtra(MainActivity.OPEN, open)
        .putExtra(TOKEN, token(ctx))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    /** Where [i] asks to go; "dictate" and "translate_clip" only with this install's secret (else "chat", "translate"). */
    fun open(ctx: Context, i: Intent?): String? {
        val open = i?.getStringExtra(MainActivity.OPEN) ?: return null
        // Ones that act (dictate, paste, a new chat with the log) only from the app's own tiles and notices.
        val analyse = open == "analyse" || open.startsWith("analyse@")
        if (open != "dictate" && open != "translate_clip" && !analyse) return open
        return if (i.getStringExtra(TOKEN) == token(ctx)) open else if (analyse) "activity" else if (open == "dictate") "chat" else "translate"
    }

    /** The icon's long-press menu, made here (not in a fixed file) so its intents carry the secret. */
    fun shortcuts(ctx: Context) {
        fun sc(id: String, short: Int, long: Int, icon: Int, open: String) =
            androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, id)
                .setShortLabel(ctx.getString(short)).setLongLabel(ctx.getString(long))
                .setIcon(androidx.core.graphics.drawable.IconCompat.createWithResource(ctx, icon))
                .setIntent(intent(ctx, open)).build()
        runCatching {
            androidx.core.content.pm.ShortcutManagerCompat.setDynamicShortcuts(ctx, listOf(
                sc("dictate", R.string.sc_dictate_short, R.string.sc_dictate, R.drawable.ic_q_mic, "dictate"),
                sc("chat", R.string.sc_chat, R.string.sc_chat, R.drawable.ic_q_chat, "chat"),
                sc("translate", R.string.sc_translate_short, R.string.sc_translate, R.drawable.ic_q_tr, "translate_clip"),
                sc("gallery", R.string.sc_gallery, R.string.sc_gallery, R.drawable.ic_q_gal, "gallery"),
            ))
        }
    }

    fun pending(ctx: Context, open: String, code: Int): PendingIntent =
        PendingIntent.getActivity(ctx, 100 + code, intent(ctx, open), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

/** Opens the app from a tile and closes the Quick Settings panel (Android 14 wants a PendingIntent for that). */
private fun TileService.openApp(open: String, code: Int) {
    if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(QuickAccess.pending(this, open, code))
    else @Suppress("DEPRECATION") startActivityAndCollapse(QuickAccess.intent(this, open))
}

/** Quick Settings tile "Ask Tiiny": Chat, recording a question at once. */
class AskTile : TileService() {
    override fun onClick() = openApp("dictate", 1)
}

/** Quick Settings tile "Translate copied": Translate, with the copied text already in. */
class TranslateTile : TileService() {
    override fun onClick() = openApp("translate_clip", 2)
}

/** The home-screen widget: Chat, Dictate and Translate. */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        val v = RemoteViews(ctx.packageName, R.layout.widget_quick).apply {
            setOnClickPendingIntent(R.id.w_chat, QuickAccess.pending(ctx, "chat", 3))
            setOnClickPendingIntent(R.id.w_dictate, QuickAccess.pending(ctx, "dictate", 4))
            setOnClickPendingIntent(R.id.w_translate, QuickAccess.pending(ctx, "translate_clip", 5))
            setTextViewText(R.id.w_status, StatusWidget.quickLine(ctx))
            setOnClickPendingIntent(R.id.w_status, QuickAccess.pending(ctx, "models", 8))
        }
        ids.forEach { mgr.updateAppWidget(it, v) }
    }
}
