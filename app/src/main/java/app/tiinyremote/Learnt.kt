package app.tiinyremote

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/**
 * What the Tiiny told the app about a model, kept across starts (5.8.57). Until now both were learnt anew after
 * every start, each time by a refused request:
 * - an image model's step count, which the live preview needs: the first image after a start was asked with a guess,
 *   refused ("stream_return_steps must be between 1 and steps (16)") and asked again;
 * - that a Read text model answers through the chat route: every photo was first sent to /v1/ocr, which GLM-OCR
 *   refuses ("does not support /v1/ocr. Use /v1/chat/completions with an image"), four times on 17 Dec.
 * - that a voice model refuses a cloned voice although it says it clones (5.8.62: MOSS-TTS-Nano answers "voice_clone
 *   requires only reference audio…"): it then speaks in its own voice, without being asked for the clone first.
 * A fact that no longer holds (a model updated) is corrected the same way it was learnt.
 */
object Learnt {
    private var prefs: android.content.SharedPreferences? = null
    private val steps = ConcurrentHashMap<String, Int>()
    private val chatOcr = ConcurrentHashMap<String, Boolean>()
    private val cloneRefused = ConcurrentHashMap<String, Boolean>()

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("learnt", Context.MODE_PRIVATE)
    }

    /** The image model's own step count, or null: not learnt yet. */
    fun steps(model: String): Int? = steps[model] ?: prefs?.getInt("steps|$model", 0)?.takeIf { it > 0 }?.also { steps[model] = it }

    fun setSteps(model: String, n: Int) {
        if (model.isBlank() || n <= 0 || steps(model) == n) return
        steps[model] = n
        prefs?.edit()?.putInt("steps|$model", n)?.apply()
    }

    /** True once this Read text model sent the app to the chat route. */
    fun ocrByChat(model: String): Boolean = chatOcr[model] ?: (prefs?.getBoolean("ocrchat|$model", false) ?: false).also { chatOcr[model] = it }

    /** True once this voice model refused the saved (cloned) voice. */
    fun noClone(model: String): Boolean = cloneRefused[model] ?: (prefs?.getBoolean("noclone|$model", false) ?: false).also { cloneRefused[model] = it }

    fun setNoClone(model: String, yes: Boolean) {
        if (model.isBlank() || noClone(model) == yes) return
        cloneRefused[model] = yes
        prefs?.edit()?.putBoolean("noclone|$model", yes)?.apply()
    }

    fun setOcrByChat(model: String, yes: Boolean) {
        if (model.isBlank() || ocrByChat(model) == yes) return
        chatOcr[model] = yes
        prefs?.edit()?.putBoolean("ocrchat|$model", yes)?.apply()
    }
}
