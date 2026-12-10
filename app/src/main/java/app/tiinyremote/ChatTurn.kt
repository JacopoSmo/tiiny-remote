package app.tiinyremote

import android.content.Context

/**
 * What Chat and Code do alike around one answer (5.8.26: each had its own copy, word for word): the one-image retry,
 * the "no room" check and the line about how long a model thought.
 */
object ChatTurn {
    /**
     * [e] is the model refusing several images: it's remembered to take one, [convo] keeps its first, and the caller
     * sends again. Returns what to tell the user, or null when [e] is something else.
     */
    fun oneImage(ctx: Context, model: String, convo: org.json.JSONArray, e: Exception, where: String): String? {
        if (!MultiImage.refused(e) || MultiImage.count(convo) <= 1) return null
        MultiImage.learnOne(ctx, model)
        MultiImage.keepOne(convo)
        val name = model.substringAfterLast('/')
        ApiLog.add("$name takes one image per message (${e.message?.take(120)}): sent again with the first, and one from now on", where, isProblem = true)
        return "$name takes one image per message: sent again with the first image only."
    }

    /** The Tiiny refused because the room asked for doesn't fit the model's context. */
    fun noRoom(e: Exception) = Regex("(?i)context|max_tokens|maximum|too long|too large").containsMatchIn(e.message ?: "")

    /** How long a model really thought, logged every time: the room is set from these measurements. */
    fun logThought(where: String, model: String, d: DeviceClient.Completion, t0: Long, level: String, looped: Boolean, room: Int, learntBy: Int) {
        if (d.reasoning.isEmpty()) return
        ApiLog.add("$where: ${model.substringAfterLast('/')} thought ${d.reasoning.length} characters" +
            (if (d.tokens > 0) " (${d.tokens} tokens with the answer)" else "") + " in ${(System.currentTimeMillis() - t0) / 1000} s at ${DEPTH_LABELS[level]}" +
            (if (looped) ", going round in circles: stopped" else if (d.finish == "length") ", until its limit" else "") +
            "; room ${room / 1024}k" + (if (learntBy > 0) " (learnt from $learntBy answers)" else ""), where, isProblem = looped)
    }
}
