package app.tiinyremote

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The status widget: whether the Tiiny answers, the chat model(s) loaded and the NPU use, as the app last saw them
 * (with the time), and Chat. Updated when the app checks the Tiiny; a tap on the status opens the app (which checks
 * again). Different from the quick widget (Chat, Dictate, Translate).
 */
class StatusWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = draw(ctx, mgr, ids)

    companion object {
        private fun prefs(ctx: Context) = ctx.getSharedPreferences("status_widget", Context.MODE_PRIVATE)

        /** The app saw the Tiiny: [online], the chat models loaded and the NPU in use (%). Only a change redraws. */
        fun push(ctx: Context, online: Boolean, models: String, npu: Int) {
            val line = if (online) "● Tiiny · ${models.ifBlank { "no chat model" }} · NPU $npu%" else "○ Tiiny not reached"
            val p = prefs(ctx)
            if (p.getString("line", null) == line && System.currentTimeMillis() - p.getLong("at", 0) < 15 * 60_000) return
            p.edit().putString("line", line).putLong("at", System.currentTimeMillis()).apply()
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
                if (ids.isNotEmpty()) draw(ctx, mgr, ids)
            }
            VpnTile.refresh(ctx)
        }

        /** Whether the app last saw the Tiiny answer (for the VPN tile), or null if not known. */
        fun online(ctx: Context): Boolean? = prefs(ctx).getString("line", null)?.startsWith("●")

        private fun draw(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val p = prefs(ctx)
            val at = p.getLong("at", 0)
            val line = p.getString("line", null) ?: "Open the app once to see the Tiiny here."
            val v = RemoteViews(ctx.packageName, R.layout.widget_status).apply {
                setTextViewText(R.id.ws_line, line)
                setTextViewText(R.id.ws_time, if (at > 0) "as of " + SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(at)) else "")
                setOnClickPendingIntent(R.id.ws_status, QuickAccess.pending(ctx, "models", 6))
                setOnClickPendingIntent(R.id.ws_chat, QuickAccess.pending(ctx, "chat", 7))
            }
            ids.forEach { mgr.updateAppWidget(it, v) }
        }
    }
}

/**
 * Quick Settings tile "Tiiny VPN": switches the WireGuard tunnel on or off (as the app's VPN button does, pausing the
 * automatic switching for 10 minutes), and says whether the Tiiny answered when the app last checked.
 */
class VpnTile : TileService() {
    override fun onStartListening() = show()

    override fun onClick() {
        val s = Store(this).load()
        if (!s.vpnConfigured || !Vpn.permitted(this)) {
            // Not set up (or not allowed yet): the app's VPN settings.
            if (android.os.Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(QuickAccess.pending(this, "vpn", 8))
            else @Suppress("DEPRECATION") startActivityAndCollapse(QuickAccess.intent(this, "vpn"))
            return
        }
        val on = !Vpn.active(this)
        VpnPause.until = System.currentTimeMillis() + 10 * 60_000
        Vpn.setTunnel(this, s.wgTunnel, on)
        ApiLog.add("VPN tile: switching the VPN ${if (on) "on" else "off"} (automatic switching paused for 10 minutes)", "VPN")
        qsTile?.let { t ->
            t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) "Switching on…" else "Switching off…"
            t.updateTile()
        }
    }

    private fun show() {
        val t = qsTile ?: return
        val on = Vpn.active(this)
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (android.os.Build.VERSION.SDK_INT >= 29) t.subtitle = when (StatusWidget.online(this)) {
            true -> if (on) "On · Tiiny answers" else "Off · Tiiny answers"
            false -> if (on) "On · Tiiny not reached" else "Off · Tiiny not reached"
            null -> if (on) "On" else "Off"
        }
        t.updateTile()
    }

    companion object {
        /** Asks Android to redraw the tile (when the app saw the Tiiny or the VPN change). */
        fun refresh(ctx: Context) = runCatching { requestListeningState(ctx, ComponentName(ctx, VpnTile::class.java)) }
    }
}

/** A switch by hand (the VPN tile) pauses the app's automatic VPN switching, as the app's own VPN button does. */
object VpnPause {
    @Volatile var until = 0L
}
