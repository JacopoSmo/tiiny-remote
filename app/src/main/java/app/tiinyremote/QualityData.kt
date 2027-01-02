package app.tiinyremote

import org.json.JSONArray
import org.json.JSONObject

// What a quality test is made of and leaves: tasks, answers, sets, scores, kept results.

/*
 * The quality test: every chosen model answers the same tasks, then the strongest chat model on the Tiiny grades the
 * answers of each task side by side without knowing which model wrote which (A, B, C… in a shuffled order). The
 * tasks, the grading prompt and the numbers live here, the same for the phone and the NAS agent (which is sent the
 * tasks and returns what it got). No Android in this file: the automated tests check it on every build.
 */

/**
 * One task of the quality test: what the models are asked, and what the grader checks ([rubric], with the right
 * answer where there is one). [check]: graded by the app's own code instead of the grader (a task with one right
 * answer: "math153", "extract", "bullets3"; see QualityCheck); blank: the grader grades it.
 */
data class QualityTask(
    val id: String, val title: String, val prompt: String, val rubric: String, val maxTokens: Int = 1500, val check: String = "",
    /**
     * Who wrote this task (a model's test name; blank: the set's [QualitySet.by]). The model best at a task writes
     * it and grades it for the others; its own answer is graded by the second best at that task.
     */
    val by: String = "",
    /**
     * An image that goes with the prompt (5.8.101): what [QualityImage.url] makes of it ("5830:3:4"); blank: none. A
     * model that doesn't see images isn't asked such a task ([QualityMath.NOT_ASKED]) and has no grade for it.
     */
    val image: String = "",
)

/**
 * One model's answer to one task, and the seconds it took (thinking included). An empty text: no answer (an error).
 * [noThink]: its thinking used up all its room without an answer, so it was asked once more with thinking off.
 * [doubleRoom]: its thinking ran out of room (no answer, or one cut off), and with twice the room it answered.
 * [cut]: the answer stopped at the task's own length limit, with no more room to give (a model that doesn't think,
 * or one asked again without thinking); it is graded as it is (5.8.60; the NAS agent 2.9.18 marks it the same way).
 */
data class QualityAnswer(
    val task: String, val model: String, val text: String, val secs: Double, val noThink: Boolean = false,
    val doubleRoom: Boolean = false, val cut: Boolean = false,
)

/**
 * What a quality test brings back: the answers, and for each task the grader's reply and the order the answers were
 * shown in (labels A, B, C… in that order).
 */
data class QualityRaw(
    val judgeName: String,
    val answers: List<QualityAnswer>,
    val order: Map<String, List<String>>,
    val verdicts: Map<String, String>,
    /** Which set of tasks was asked (QualitySet.id): "reference2" for the thirteen built in ("reference": the first eight, until 5.8.26). */
    val set: String = QualityMath.REFERENCE,
    /**
     * The grader was among the tested models: the second grader ([judge2Name]) graded the same tasks side by side,
     * and the grader's own grade comes from that ([verdicts2]), so no model grades itself. Blank: not needed.
     */
    val judge2Name: String = "",
    val verdicts2: Map<String, String> = emptyMap(),
    /** Per task, who graded it ([judges]) and who graded that grader's own answer ([judges2]); a task not named: [judgeName] / [judge2Name]. */
    val judges: Map<String, String> = emptyMap(),
    val judges2: Map<String, String> = emptyMap(),
) {
    fun graderOf(task: String) = judges[task] ?: judgeName
    fun grader2Of(task: String) = judges2[task] ?: judge2Name
}

/**
 * A set of tasks. The reference set is built in and never changes, so its grades stay comparable over months; a fresh
 * set is written by the strongest chat model on the Tiiny (when the reference set gets too easy, or once a month in
 * the night shift), with the date and the model that made it.
 */
data class QualitySet(val id: String, val title: String, val made: Long, val by: String, val tasks: List<QualityTask>)

/** A model's grades: per task (1–10, NaN if not graded), the average, and the average seconds per answer. */
data class QualityScore(val model: String, val perTask: Map<String, Double>, val average: Double, val secs: Double, val notes: Map<String, String>)

/** One model in one quality test, for History. */
data class QualityRecord(
    val at: Long, val model: String, val judge: String, val average: Double, val secs: Double,
    val perTask: Map<String, Double>, val by: String = "phone",
    /** What may have skewed it (SpeedRecord.noteOf); blank: nothing seen. */
    val note: String = "",
    /** The set of tasks (QualitySet.id): grades compare only within one set. */
    val set: String = QualityMath.REFERENCE,
    /** The tasks it answered without thinking (its thinking ran out of room; asked again with it off). */
    val noThink: Set<String> = emptySet(),
    /** The tasks it answered only with twice the room to think (it ran out with the usual room). */
    val doubleRoom: Set<String> = emptySet(),
    /** The tasks whose answer is word for word the one it gave the last time ([same]) or another one ([differ]); 5.8.28. */
    val same: Set<String> = emptySet(),
    val differ: Set<String> = emptySet(),
    /** The tasks whose answer stopped at the task's length limit and was graded as it was (5.8.60). */
    val cut: Set<String> = emptySet(),
    /** "Choosing a tool" was marked by the rule of 5.8.103 (arguments in a block of their own are right too). */
    val toolRule: Boolean = false,
    /** The grader's short reason per task (5.8.127; results before it have none): a doubtful mark explains itself. */
    val whys: Map<String, String> = emptyMap(),
) {
    /** Marked down by the rule until 5.8.102, perhaps only for where the arguments stood. */
    fun oldToolMark(task: String): Boolean = !toolRule && task in QualityMath.TOOL_TASKS && perTask[task].let { it != null && it < 10 }

    fun json(): JSONObject = JSONObject().put("at", at).put("model", model).put("judge", judge).putNum("average", average)
        .putNum("secs", secs).put("by", by).put("set", set).apply { if (note.isNotBlank()) put("note", note) }
        .put("tasks", JSONObject().apply { perTask.forEach { (k, v) -> if (!v.isNaN()) put(k, v) } })
        .apply { if (noThink.isNotEmpty()) put("no_think", JSONArray(noThink.toList())) }
        .apply { if (doubleRoom.isNotEmpty()) put("double_room", JSONArray(doubleRoom.toList())) }
        .apply { if (same.isNotEmpty()) put("same", JSONArray(same.toList())) }
        .apply { if (differ.isNotEmpty()) put("differ", JSONArray(differ.toList())) }
        .apply { if (cut.isNotEmpty()) put("cut", JSONArray(cut.toList())) }
        .apply { if (toolRule) put("tool_rule", 2) }
        .apply { if (whys.isNotEmpty()) put("whys", JSONObject().also { o -> whys.forEach { (k, v) -> o.put(k, v) } }) }

    companion object {
        fun from(o: JSONObject): QualityRecord {
            val t = o.optJSONObject("tasks") ?: JSONObject()
            return QualityRecord(
                o.optLong("at"), o.optString("model"), o.optString("judge"), o.optDouble("average"), o.optDouble("secs"),
                t.keys().asSequence().associateWith { t.optDouble(it) }, o.optString("by", "phone").ifBlank { "phone" }, o.optString("note"),
                o.optString("set", QualityMath.REFERENCE_1).ifBlank { QualityMath.REFERENCE_1 }, // kept before sets were named: the first Reference
                o.optJSONArray("no_think")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optJSONArray("double_room")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optJSONArray("same")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optJSONArray("differ")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optJSONArray("cut")?.let { a -> (0 until a.length()).map { a.optString(it) }.toSet() } ?: emptySet(),
                o.optInt("tool_rule") >= 2,
                o.optJSONObject("whys")?.let { w -> w.keys().asSequence().associateWith { w.optString(it) }.filterValues { it.isNotBlank() } } ?: emptyMap(),
            )
        }
    }
}
