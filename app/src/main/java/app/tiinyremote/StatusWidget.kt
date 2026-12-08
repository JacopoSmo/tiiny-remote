package app.tiinyremote

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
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
        fun push(ctx: Context, online: Boolean, models: String, npu: Int, why: String = "not reached") {
            val line = if (online) "● Tiiny · ${models.ifBlank { "no chat model" }} · NPU $npu%" else "○ Tiiny $why"
            val p = prefs(ctx)
            // The same as before (NPU within 2 points): redrawn at most every 15 minutes, for its time.
            val before = p.getString("line", null)
            val near = before == line || (before != null && online && before.substringBeforeLast("NPU") == line.substringBeforeLast("NPU") &&
                kotlin.math.abs((before.substringAfterLast("NPU ").trimEnd('%').toIntOrNull() ?: -99) - npu) <= 2)
            if (near && System.currentTimeMillis() - p.getLong("at", 0) < 15 * 60_000) return
            p.edit().putString("line", line).putLong("at", System.currentTimeMillis()).apply()
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
                if (ids.isNotEmpty()) draw(ctx, mgr, ids)
            }
        }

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
