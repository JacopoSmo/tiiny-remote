package app.tiinyremote

// A model as the Tiiny and its Store describe it.

/** Qwen-Image's prompt enhancers ("…-PE-T2I", "…-PE-I2I"): chat models made to rewrite image prompts, never tested. */
internal fun isPromptEnhancerName(name: String) = name.contains("-PE-", ignoreCase = true)

internal val moeName = Regex("(?i)-A(\\d+(?:\\.\\d+)?)B(?![a-z])")

/** The embedding model TiinyOS's own search depends on (see ModelInfo.protected). */
const val PROTECTED_EMBEDDING = "Qwen/Qwen3-Embedding-0.6B"

data class ModelInfo(
    val id: String,
    val name: String,
    val type: String,
    val npuUsage: Double?,
    val loadTimeSec: Int?,
    /** "running", "loading" or "stopped", worked out the same way Tiiny Studio does. */
    val status: String,
    val busy: Boolean,
    /** e.g. "Text,Image" */
    val input: String = "",
    /** e.g. ["Image Editing", "Tool Use", "Voice Clone"] */
    val supported: List<String> = emptyList(),
    val desc: String = "",
    /** From the model's "thinking" object: does it reason at all, and can that be switched off? */
    val thinkingSupported: Boolean = false,
    val thinkingToggleable: Boolean = false,
    /** The name the Tiiny gives it; `name` may be your shorter one for this app. */
    val fullName: String = "",
    /** The store has a newer version of this model. */
    val needUpdate: Boolean = false,
    val versionLabel: String = "",
    val sizeBytes: Long = 0,
    /** While loading: how far (%), when the Tiiny says (5.8.21); null otherwise. */
    val loadProgress: Int? = null,
    /**
     * The model's context window in tokens, where the Tiiny's list of installed models gives one (5.8.31; the Store's
     * list does, as "context_window"). null: not said, and nothing is cut to it.
     */
    val contextWindow: Int? = null,
) {
    /** Can reason before answering ("Thinking"). */
    val thinks get() = isChat && (thinkingSupported || "Reasoning" in supported)
    /** Always reasons; only the effort changes (like gpt-oss). */
    val alwaysThinks get() = thinks && !thinkingToggleable
    /** Marked for tool use: can call the chat's tools ("Can make things"). */
    val makesThings get() = isChat && "Tool Use" in supported

    /** Short labels for what a chat model can do. */
    val abilities: List<String>
        get() = if (!isChat) emptyList() else listOfNotNull(
            when {
                alwaysThinks -> "Always thinks"
                thinks -> "Thinks"
                else -> null
            },
            if (makesThings) "Makes things" else null,
            if (seesImages) "Sees images" else null,
            if (codes) "Coding" else null,
            // The best three of Tests → Translate test; every chat model until a model has a result there (5.8.96).
            if (TranslateTop.has(id)) "Translates" else null,
        )

    /**
     * A mixture of experts: holds many parameters but uses only a few for each word ("A3B" = about 3 billion active),
     * so it writes much faster than a dense model of the same size. Known from the name only (…-A3B, gpt-oss): a
     * description can mention MoE while comparing, as Qwen3.8-27B's does, and it's dense.
     */
    val isMoE: Boolean
        get() = moeName.containsMatchIn(id) || id.contains("gpt-oss", true)

    /** "3B" for a …-35B-A3B model, when the name says how many parameters are active per word. */
    val activeParams: String?
        get() = moeName.find(id)?.groupValues?.get(1)?.let { "${it}B" } ?: if (id.contains("gpt-oss", true)) "~4B" else null

    /** A model to chat with: text or image+text in, text out. Prompt enhancers (Qwen-Image-…-PE) only rewrite image prompts. */
    val isChat get() = (type == "Text Generation" || type == "Image-Text-to-Text") && !isPromptEnhancer && !isSvg
    /** A model that redraws images as SVG (baidu/Unlimited-SVG, 5.8.95): filed with the chat models by the Tiiny, but no chat model. */
    val isSvg get() = type == "Image-Text-to-Text" && (isSvgName(id) || isSvgName(name))
    /** Qwen-Image's prompt enhancers (…-PE-T2I / -PE-I2I): chat models made to rewrite image prompts, not for tests. */
    val isPromptEnhancer get() = isPromptEnhancerName(id) || isPromptEnhancerName(name) || supported.any { "Prompt Enhance" in it }
    val seesImages get() = (type == "Image-Text-to-Text" || input.contains("Image")) && !isSvg
    val isImageGen get() = type == "Text-to-Image" || type == "Image-to-Image"
    /** Same test as Tiiny Studio: "Image Editing" listed, or images accepted as input. */
    val canEditImages get() = isImageGen && ("Image Editing" in supported || IMAGE_WORD.containsMatchIn(input))
    /** PP-DocLayoutV3 is "Image-to-Text" too, but finds page layouts and reads no text (Tiiny Studio). */
    val isOcr get() = type == "Image-to-Text" && !id.contains("DocLayout", true)
    val isSpeech get() = type == "Text-to-Speech"
    val isAsr get() = type == "ASR"
    /** The type as shown (5.8.24): what it does, with the Tiiny's own term in brackets. */
    val typeShown get() = modelType(type, id)
    /** Projects' search: finds the pieces of files by meaning (embedding) and sorts them (reranking). */
    val isEmbedder get() = type.equals("Text Embedding", true)
    val isMusic get() = type == "Music Generation"
    val isSongModel get() = isMusic && SONG_WORDS.containsMatchIn(id + desc.take(300))
    val isLoopModel get() = isMusic && !isSongModel
    val isVideo get() = type == "Text-to-Video"
    val is3d get() = type == "Image-to-3D"
    val isEmbedding get() = isEmbedder
    /**
     * The name test results are kept under: the Tiiny's own name, not one you gave it in this app, so renaming a model
     * keeps its results (unique per model like its id, and the same as the results made before).
     */
    val testKey get() = fullName.ifBlank { name }
    val isReranker get() = type == "Text Reranking"
    /**
     * TiinyOS needs this embedding model for its own file and chat search: its desktop app doesn't let it be deleted,
     * and neither does this app (found in Tiiny Manager).
     */
    val protected get() = id.equals(PROTECTED_EMBEDDING, ignoreCase = true)
    /** A d3 decision model (vllm-sr): picks one of given options, through /v1/systemone; Auto thinking uses it. */
    val isDecider get() = Decider.chosen.let { c -> if (c.isNotBlank()) id == c else id.startsWith("vllm-sr/d3") }
    val isClassifier get() = type == "Text Classification"
    val running get() = status == "running"
    /** Loaded or loading: on the NPU, or about to be. */
    val onNpu get() = running || status == "loading"
}

data class Catalog(val models: List<ModelInfo>)

/** A model in TiinyOS's Model Store (GET /api/v1/models/online_models). */
data class StoreModel(
    val id: String,
    val name: String,
    val type: String,
    val params: String,
    val npuUsage: Double?,
    val sizeBytes: Long,
    val desc: String,
    val input: String,
    val output: String,
    val supported: List<String>,
    val thinks: Boolean,
    val versionLabel: String,
    val contextWindow: Int?,
) {
    // As ModelInfo has them, from what the Store lists: the Models page's filters work on both lists.
    val isPromptEnhancer get() = isPromptEnhancerName(id) || isPromptEnhancerName(name) || supported.any { "Prompt Enhance" in it }
    val isChat get() = (type == "Text Generation" || type == "Image-Text-to-Text") && !isPromptEnhancer && !isSvg
    val isSvg get() = type == "Image-Text-to-Text" && (isSvgName(id) || isSvgName(name))
    val makesThings get() = isChat && "Tool Use" in supported
    val isMoE get() = moeName.containsMatchIn(id) || id.contains("gpt-oss", true)
    val seesImages get() = isChat && (type == "Image-Text-to-Text" || input.contains("Image"))
    val thinksToo get() = isChat && (thinks || "Reasoning" in supported)
}

/** Words in a download's state: downloading, paused, queued, pending, waiting. */
internal val DOWNLOAD_STATE = Regex("download|pause|queue|pend|wait")

/** A model the Tiiny is downloading (or has paused): status as the Tiiny says it, progress in %. */
data class Download(val id: String, val name: String, val status: String, val progress: Double?) {
    /** A paused download reads "download_stop" on TiinyOS service 0.1.39 (Tiiny Studio's DEVICE-API). */
    val paused get() = status.contains("pause", true) || status.equals("download_stop", true)

    /** Stopped by a problem, e.g. the Tiiny's own Wi-Fi without internet: "Retry" starts it again. */
    val failed get() = status.equals("error", true)
}

// Compiled once: these run for every model on every redraw, and for every log line.
private val IMAGE_WORD = Regex("\\bImage\\b")
private val SONG_WORDS = Regex("song|lyric", RegexOption.IGNORE_CASE)

/**
 * A model type as shown (5.8.24): "ASR" is "Transcribe (ASR)", an OCR model's "Image-to-Text" is "Read text (OCR)"
 * (PP-DocLayoutV3 is "Image-to-Text" too but reads no text: it keeps that name). Other types as the Tiiny names them.
 * Without an [id], a whole type (the Types filter).
 */
fun modelType(type: String, id: String = ""): String = when {
    type == "ASR" -> "Transcribe (ASR)"
    type == "Image-to-Text" && !id.contains("DocLayout", true) -> "Read text (OCR)"
    else -> type
}
