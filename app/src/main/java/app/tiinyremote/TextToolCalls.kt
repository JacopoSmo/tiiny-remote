package app.tiinyremote

import org.json.JSONObject

/**
 * A tool call that came as text (5.8.43, GitHub issue 12). The Tiiny is meant to turn the model's request for a tool
 * into a structured call; now and then it passes the model's own notation through as part of the answer instead:
 *
 *     <tool_call>
 *     <function=edit_file>
 *     <parameter=path>
 *     index.html
 *     </parameter>
 *     …
 *     </function>
 *     </tool_call>
 *
 * (or `<tool_call>{"name": …, "arguments": {…}}</tool_call>`). The app acted on structured calls only, so the round
 * ended with the call on screen and the file unchanged. Here such text is read as the call it is, when it is complete
 * and names a tool that was offered; anything else is left exactly as it came.
 */
object TextToolCalls {
    const val MARK = "<tool_call>"

    class Call(val name: String, val args: String)

    /** [calls] read from the text, and what stood [after] the last of them (usually nothing). */
    class Found(val calls: List<Call>, val after: String)

    private val FUNCTION = Regex("(?s)^<function=([\\w.-]+)>(.*)</function>$")
    private val PARAMETER = Regex("(?s)<parameter=([\\w.-]+)>(.*?)</parameter>")

    /** [text] starts at the first [MARK]. Null when it isn't one or more complete calls of [offered] tools. */
    fun read(text: String, offered: Set<String>): Found? {
        val calls = ArrayList<Call>()
        var rest = text
        while (true) {
            val s = rest.trimStart()
            if (!s.startsWith(MARK)) break
            val close = s.indexOf("</tool_call>")
            // The closing mark may be missing at the very end (the model stopped right after </function>).
            val body = (if (close >= 0) s.substring(MARK.length, close) else s.substring(MARK.length)).trim()
            val call = one(body) ?: return null
            if (call.name !in offered) return null
            calls += call
            rest = if (close >= 0) s.substring(close + "</tool_call>".length) else ""
        }
        if (calls.isEmpty() || MARK in rest) return null
        return Found(calls, rest.trim())
    }

    private fun one(body: String): Call? {
        if (body.startsWith("{")) {
            val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
            val name = o.optString("name").ifBlank { return null }
            val a = o.opt("arguments") ?: o.opt("parameters")
            val args = when (a) {
                is JSONObject -> a.toString()
                is String -> a.ifBlank { "{}" }.also { runCatching { JSONObject(it) }.getOrNull() ?: return null }
                null -> "{}"
                else -> return null
            }
            return Call(name, args)
        }
        val f = FUNCTION.find(body) ?: return null
        val args = JSONObject()
        // A value stands on its own lines: the line break after the opening mark and the one before the closing mark
        // aren't part of it; every other space and line break is (an edit must match the file to the letter).
        for (p in PARAMETER.findAll(f.groupValues[2])) args.put(p.groupValues[1], p.groupValues[2].removePrefix("\n").removeSuffix("\n"))
        return Call(f.groupValues[1], args.toString())
    }

    /**
     * Keeps the text from the first [MARK] on off the screen while it streams, so a call that is read at the end never
     * shows; if it turns out not to be one, it is shown then. Off when no tools were offered.
     */
    class Gate(private val on: Boolean) {
        private val tail = StringBuilder() // not passed on yet: it could be the start of the mark
        private val held = StringBuilder()
        var found: Found? = null
            private set

        /** A call's text was held and could not be read as one (5.8.151): it is shown as it came, and that is said. */
        var unread = false
            private set

        /** What of this piece may be shown now. */
        fun pass(piece: String): String {
            if (!on || piece.isEmpty()) return piece
            if (held.isNotEmpty()) { held.append(piece); return "" }
            val text = tail.toString() + piece
            tail.setLength(0)
            val at = text.indexOf(MARK)
            if (at >= 0) { held.append(text, at, text.length); return text.substring(0, at) }
            var keep = minOf(MARK.length - 1, text.length)
            while (keep > 0 && !MARK.startsWith(text.substring(text.length - keep))) keep--
            tail.append(text, text.length - keep, text.length)
            return text.substring(0, text.length - keep)
        }

        /**
         * At the end of the answer. With no structured call ([structured] false), what was held is read as calls of
         * [offered] tools: then only what stood after them is returned to be shown. Otherwise everything held is.
         */
        fun settle(structured: Boolean, offered: Set<String>): String {
            val kept = tail.toString() + held.toString()
            tail.setLength(0)
            if (held.isEmpty() || structured) { held.setLength(0); return kept }
            found = read(held.toString(), offered)
            unread = found == null
            held.setLength(0)
            return found?.after?.let { if (it.isEmpty()) "" else "\n\n$it" } ?: kept
        }
    }

    /** The names of the tools a request offers. */
    fun offered(body: JSONObject): Set<String> {
        val tools = body.optJSONArray("tools") ?: return emptySet()
        return (0 until tools.length()).mapNotNull { tools.optJSONObject(it)?.optJSONObject("function")?.optString("name")?.takeIf { n -> n.isNotBlank() } }.toSet()
    }
}
