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

    /**
     * The Tiiny refused because the room asked for doesn't fit the model's context. Not a lost connection, a time-out,
     * a "busy" or an unloaded model whose text happens to hold one of the words (5.8.83): those are passed on as they
     * are. The Tiiny's own wording isn't known for certain, so what it said is logged with each halving.
     */
    fun noRoom(e: Exception): Boolean {
        val t = e.message ?: return false
        if (Regex("(?i)lost the connection|timed? ?out|150004|is not loaded|not found|stopped").containsMatchIn(t)) return false
        return Regex("(?i)context|max_tokens|maximum|too long|too large").containsMatchIn(t)
    }

    /** How long a model really thought, logged every time: the room is set from these measurements. */
    fun logThought(where: String, model: String, d: DeviceClient.Completion, t0: Long, level: String, looped: Boolean, room: Int, learntBy: Int) {
        if (d.reasoning.isEmpty()) return
        ApiLog.add("$where: ${model.substringAfterLast('/')} thought ${d.reasoning.length} characters" +
            (if (d.tokens > 0) " (${d.tokens} tokens with the answer)" else "") + " in ${(System.currentTimeMillis() - t0) / 1000} s at ${DEPTH_LABELS[level]}" +
            (if (looped) ", going round in circles: stopped" else if (d.finish == "length") ", until its limit" else "") +
            "; room ${room / 1024}k" + (if (learntBy > 0) " (learnt from $learntBy answers)" else ""), where, isProblem = looped)
    }
}
