package app.tiinyremote

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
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

        /**
         * The app saw the Tiiny: [online], the chat models loaded, how many models are on the NPU ([loaded]) and the
         * share of the NPU's memory they take (%, as the Tiiny counts it; the same as "together …% of the NPU" in the
         * log). Only a change redraws. Both widgets show it.
         */
        fun push(ctx: Context, online: Boolean, models: String, npu: Int, why: String = "not reached", loaded: Int = 0) {
            // The dot before each line is green or red (drawn in [dotted]), so the words don't say "Tiiny".
            val down = why.replaceFirstChar { it.uppercase() }
            val line = if (online) "NPU $npu% · ${models.ifBlank { "no chat model" }}" else down
            val quick = if (online) "$loaded loaded · NPU $npu%" else down
            val p = prefs(ctx)
            // The same as before (NPU within 2 points): redrawn at most every 15 minutes, for its time.
            val before = p.getString("line", null)
            val near = p.getString("quick", null) == quick && (before == line || (before != null && online && before.substringAfter("% · ") == line.substringAfter("% · ") &&
                kotlin.math.abs((before.substringAfter("NPU ").substringBefore("%").toIntOrNull() ?: -99) - npu) <= 2))
            if (near && System.currentTimeMillis() - p.getLong("at", 0) < 15 * 60_000) return
            // On battery saver a change waits too, up to 5 minutes, unless the Tiiny went on- or offline (5.8.21).
            if (Pace.saver(ctx) && p.getBoolean("online", online) == online && System.currentTimeMillis() - p.getLong("at", 0) < 5 * 60_000) return
            p.edit().putString("line", line).putString("quick", quick).putBoolean("online", online).putLong("at", System.currentTimeMillis()).apply()
            runCatching {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, StatusWidget::class.java))
                if (ids.isNotEmpty()) draw(ctx, mgr, ids)
                val quickIds = mgr.getAppWidgetIds(ComponentName(ctx, QuickWidget::class.java))
                if (quickIds.isNotEmpty()) QuickWidget().onUpdate(ctx, mgr, quickIds)
            }
        }

        /**
         * The quick widget's line: a green dot (the Tiiny answered) or a red one (it didn't), what's loaded and the
         * NPU, with the time the app last saw it (a widget doesn't ask the Tiiny itself).
         */
        fun quickLine(ctx: Context): CharSequence {
            val p = prefs(ctx)
            val at = p.getLong("at", 0)
            val text = p.getString("quick", null) ?: return "Open the app once to see the Tiiny here."
            val time = SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(at))
            return dotted(p, "$text · $time")
        }

        /** [text] after a dot: green when the Tiiny answered the app's last check, red when it didn't. */
        private fun dotted(p: android.content.SharedPreferences, text: String): CharSequence {
            val colour = if (p.getBoolean("online", false)) StatusColours.DARK.good.toArgb() else StatusColours.DARK.worst.toArgb() // its ground is always dark
            return android.text.SpannableString("●  $text").apply {
                setSpan(android.text.style.ForegroundColorSpan(colour), 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun draw(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
            val p = prefs(ctx)
            val at = p.getLong("at", 0)
            // Lines from before 5.8.19 ("● Tiiny · …") until the app's next check: shown as they are.
            val line = p.getString("line", null)
            val v = RemoteViews(ctx.packageName, R.layout.widget_status).apply {
                setTextViewText(R.id.ws_line, when {
                    line == null -> "Open the app once to see the Tiiny here."
                    line.startsWith("● Tiiny") || line.startsWith("○ Tiiny") -> line
                    else -> dotted(p, line)
                })
                setTextViewText(R.id.ws_time, if (at > 0) "as of " + SimpleDateFormat("HH:mm", Locale.ENGLISH).format(Date(at)) else "")
                setOnClickPendingIntent(R.id.ws_status, QuickAccess.pending(ctx, "models", 6))
                setOnClickPendingIntent(R.id.ws_chat, QuickAccess.pending(ctx, "chat", 7))
            }
            ids.forEach { mgr.updateAppWidget(it, v) }
        }
    }
}
