package app.tiinyremote

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ■ Stop closes the app's connection, but the Tiiny may write the stopped answer to its end anyway (9 Dec: the NPU at
 * 100% for minutes after a stop). After a stop this watches the model: still working after a few seconds, it's said
 * (and logged); after a minute, ■ Interrupt on the Tiiny ends it there (5.8.22).
 */
object StopCheck {
    /** The model still finishing a stopped answer, and since when (null: nothing to say). */
    data class Still(val model: String, val name: String, val since: Long, val chat: String)

    private val _still = MutableStateFlow<Still?>(null)
    val still: StateFlow<Still?> = _still.asStateFlow()

    /** When the app last sent a request to a chat model (set by the chat): a stop's watch ends with it. */
    @Volatile var lastAsked = 0L
    private fun newerSince(t: Long) = lastAsked > t

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: Job? = null

    fun after(ctx: Context, model: String, chat: String) {
        val app = ctx.applicationContext
        job?.cancel()
        _still.value = null // an earlier stop's card goes with its watch
        job = scope.launch {
            val cfg = Store(app).load()
            val api = TiinyApi(cfg.tiinyUrl, cfg.apiKey)
            val stoppedAt = System.currentTimeMillis()
            delay(6_000) // the Tiiny's own bookkeeping after a closed connection
            fun busy(): Boolean? = runCatching {
                TiinyApi.invalidate()
                api.catalog().models.firstOrNull { it.id == model }?.busy
            }.getOrNull()
            if (busy() != true) return@launch
            val name = model.substringAfterLast('/')
            // With a NAS job running the model may be busy with that, as the card on screen says (5.8.83: the log stated
            // the stopped answer as fact).
            ApiLog.add("Chat: ⏳ $name is still busy after ■ Stop: " + (NasNow.running?.let { "the stopped answer, or the NAS's job ($it)" } ?: "the Tiiny is still finishing the stopped answer"), "Chat")
            // A new question went meanwhile: its answer makes the model busy, not the stopped one.
            if (newerSince(stoppedAt)) return@launch
            _still.value = Still(model, name, stoppedAt, chat)
            // Up to 30 minutes, every 10 s: when it's done, said and the note goes.
            while (System.currentTimeMillis() - stoppedAt < 30 * 60_000L) {
                delay(10_000)
                if (newerSince(stoppedAt)) break
                val b = busy() ?: continue
                if (!b) {
                    ApiLog.add("Chat: the Tiiny finished the stopped answer ${(System.currentTimeMillis() - stoppedAt) / 1000} s after ■ Stop ($name)", "Chat")
                    break
                }
            }
            _still.value = null
        }
    }

    /** ■ Interrupt on the Tiiny: every chat answer there ends (its "interrupt all"); the models stay loaded. */
    fun interrupt(ctx: Context) {
        val app = ctx.applicationContext
        val s = _still.value ?: return
        scope.launch {
            val cfg = Store(app).load()
            runCatching { TiinyApi(cfg.tiinyUrl, cfg.apiKey).interruptAll() }
                .onSuccess {
                    ApiLog.add("Chat: ■ interrupted on the Tiiny ${(System.currentTimeMillis() - s.since) / 1000} s after ■ Stop (${s.name}); the models stay loaded", "Chat")
                    job?.cancel()
                    _still.value = null
                }
                .onFailure { ApiLog.add("Chat: interrupting on the Tiiny failed: ${it.message}", "Chat", isProblem = true) }
        }
    }


    fun dismiss() {
        job?.cancel()
        _still.value = null
    }
}
