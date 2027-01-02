package app.tiinyremote

import android.content.Context
import android.content.Intent

/**
 * A text to another app through Android's share sheet (5.9.7: one way for the nine places that had their own). [title]
 * stands over the sheet; [subject] becomes an email's. A text Android can't hand over (too long for it, or no app takes
 * one) is said instead of stopping the app.
 */
internal fun shareText(ctx: Context, title: String, text: String, subject: String? = null) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
    val sheet = Intent.createChooser(send, title)
    if (ctx.activity() == null) sheet.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(sheet) }.onFailure {
        ApiLog.add("Share: Android didn't take the text (${text.length} characters): ${it.javaClass.simpleName}", "Device", isProblem = true)
        WhyOff.say(ctx, "Android couldn't hand this text on. Copy it instead.")
    }
}
