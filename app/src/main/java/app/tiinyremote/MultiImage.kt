package app.tiinyremote

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Up to 3 images per message (Chat and Code) for models that see images. The Tiiny doesn't say how many a model
 * takes, so the app learns it: a message refused for its number of images goes again with one image, and that
 * model takes one from then on (its picker stops at 1). Kept on the phone.
 */
object MultiImage {
    const val MAX = 3
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("multi_image", Context.MODE_PRIVATE)

    /** How many images [model] takes per message: 3, or 1 once it refused more. */
    fun max(ctx: Context, model: String?): Int =
        if (model != null && prefs(ctx).getStringSet("one", emptySet())!!.contains(model)) 1 else MAX

    fun learnOne(ctx: Context, model: String) {
        val p = prefs(ctx)
        p.edit().putStringSet("one", p.getStringSet("one", emptySet())!! + model).apply()
    }

    /**
     * The Tiiny refused the request for its number of images. Only wording about a count matches (vLLM: "At most 1
     * image(s) may be provided in one request", limit_mm_per_prompt), never one about an image's size.
     */
    fun refused(e: Exception): Boolean {
        val m = e.message ?: return false
        return Regex(
            "(?i)limit[-_]mm[-_]per[-_]prompt|at most \\d+ image|more than \\d+ image|too many images|(number|count) of images|" +
                "only (one|1|a single) image|maximum (number of )?images|\\d+ images? (are|is) (allowed|supported)",
        ).containsMatchIn(m)
    }

    /** The data: images only (a stored value could hold any address, which the Tiiny would then fetch). */
    fun safe(uri: String?): String? = uri?.takeIf { it.startsWith("data:image/") }

    /** The images in a request's messages. */
    fun count(convo: JSONArray): Int = (0 until convo.length()).sumOf { i ->
        convo.optJSONObject(i)?.optJSONArray("content")?.let { a -> (0 until a.length()).count { a.optJSONObject(it)?.optString("type") == "image_url" } } ?: 0
    }

    /**
     * Keeps only one image in the whole request: the first of the newest message that has any (a one-image model
     * counts the whole conversation). The others are left out, said in their place.
     */
    fun keepOne(convo: JSONArray) {
        var kept = false
        for (i in convo.length() - 1 downTo 0) {
            val parts = convo.optJSONObject(i)?.optJSONArray("content") ?: continue
            val out = JSONArray()
            var dropped = 0
            for (j in 0 until parts.length()) {
                val p = parts.optJSONObject(j) ?: continue
                if (p.optString("type") == "image_url") {
                    if (!kept) { kept = true; out.put(p) } else dropped++
                } else out.put(p)
            }
            if (dropped > 0) out.put(JSONObject().put("type", "text").put("text", "($dropped more image${if (dropped != 1) "s" else ""} not sent: this model takes one)"))
            convo.getJSONObject(i).put("content", out)
        }
    }

    /** The image parts for [images] (data: addresses), in order. */
    fun parts(images: List<String>): List<JSONObject> =
        images.map { JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", it)) }
}
