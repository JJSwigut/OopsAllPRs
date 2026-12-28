package com.jjswigut.oopsallprs.ui.voice

/** One foreground utterance, interpreted by the platform's on-device model. */
interface WorkoutVoiceInput {
    fun isForeground(): Boolean = true
    suspend fun checkAvailability(): String?
    suspend fun needsModelDownload(): Boolean = false
    suspend fun prepareModel(): String? = checkAvailability()
    suspend fun transcribe(): String
    suspend fun capture(): WorkoutVoiceCapture = WorkoutVoiceCapture(transcribe())
    suspend fun interpret(transcript: String): String
}

data class WorkoutVoiceCapture(
    val transcript: String,
    val confidence: Float? = null,
    val alternatives: List<String> = emptyList()
)

fun workoutVoiceModelPrompt(transcript: String): String = """
    Extract one command from a speech transcript for an active workout.
    Return exactly one JSON object with keys action, exercise, reps, weight, unit, seconds.
    action is log_set, undo, or unclear. Exercise is the exact spoken name, or null for "log set".
    reps and seconds are integers or null. Weight is a number or null. Unit is lb, kg, or null.
    A spoken exercise name with explicit set targets is log_set even without the word "log".
    Preserve exercise modifiers, including equipment and variations. Copy values and units without filling in missing details.
    Use null for fields not supplied. Use unclear for questions, multiple commands, corrections, or negated requests.
    "Barbell deadlift 5 reps 200lbs" means {"action":"log_set","exercise":"barbell deadlift","reps":5,"weight":200,"unit":"lb","seconds":null}
    Transcript: ${kotlinx.serialization.json.JsonPrimitive(transcript)}
""".trimIndent()
