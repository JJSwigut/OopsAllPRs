package com.jjswigut.oopsallprs.ui.voice

import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.LoadRole
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.MeasureSpec
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.ui.workout.formatDisplayWeight
import com.jjswigut.oopsallprs.ui.workout.parseDistanceInput
import com.jjswigut.oopsallprs.ui.workout.parseDurationInput
import com.jjswigut.oopsallprs.ui.workout.parseRepsInput
import com.jjswigut.oopsallprs.ui.workout.parseWeightInput
import com.jjswigut.oopsallprs.ui.workout.weightUnitLabel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal sealed interface VoiceSetCommand {
    data object LogCurrent : VoiceSetCommand
    data object Undo : VoiceSetCommand
    data class LogNamed(
        val exercise: String,
        val reps: Int?,
        val weight: WeightKg?,
        val durationMs: Long?,
        val spokenWeight: String?,
        val distanceMeters: Double? = null,
        val loadRole: LoadRole = LoadRole.EXTERNAL_RESISTANCE
    ) : VoiceSetCommand {
        val mode: ExerciseLoggingMode
            get() = when {
                durationMs != null -> ExerciseLoggingMode.TIMED
                weight != null -> ExerciseLoggingMode.WEIGHTED
                else -> ExerciseLoggingMode.BODYWEIGHT
            }
    }
}

internal fun WorkoutVoiceCapture.needsConfirmation(): Boolean {
    if (confidence == null || confidence !in 0f..<0.5f) return false
    val best = speechComparisonKey(transcript)
    val others = alternatives.filter { it.isNotBlank() }.map(::speechComparisonKey)
    return others.isEmpty() || others.any { it != best }
}

private fun speechComparisonKey(transcript: String): String =
    normalizeNumberWords(voiceWords(transcript))
        .replace(Regex("\\b(?:lbs|pounds?)\\b"), "lb")
        .replace(Regex("\\b(?:kgs|kilograms?|kilos?)\\b"), "kg")
        .replace(Regex("\\b(?:rep|repetitions?)\\b"), "reps")

@Serializable
private data class VoiceModelReply(
    val action: String,
    val exercise: String? = null,
    val reps: Int? = null,
    val weight: Double? = null,
    val unit: String? = null,
    val seconds: Int? = null
)

internal fun decodeVoiceCommand(transcript: String, response: String): VoiceSetCommand? {
    if (transcript.length !in 1..400 || response.length !in 1..1_600) return null
    if (negativeSpeech.containsMatchIn(transcript)) return null
    val text = response.trim()
    val payload = jsonFence.matchEntire(text)?.groupValues?.get(1) ?: text
    val reply = runCatching { Json.decodeFromString<VoiceModelReply>(payload) }.getOrNull() ?: return null
    val words = voiceWords(transcript)
    val command = words.removePrefix("please ").removeSuffix(" please")
    if (reply.exercise == null && reply.reps == null && reply.weight == null && reply.unit == null && reply.seconds == null) {
        return when {
            reply.action == "log_set" && command in setOf("log set", "log this set", "log current set") -> VoiceSetCommand.LogCurrent
            reply.action == "undo" && command in setOf("undo", "undo set", "undo last set", "undo the last set") -> VoiceSetCommand.Undo
            else -> null
        }
    }
    if (reply.action != "log_set" || transcript.trimEnd().endsWith('?') || conversationalPrefix.containsMatchIn(command)) return null
    val exercise = reply.exercise?.trim()?.takeIf { it.length in 1..80 } ?: return null
    val namedSet = if (command.startsWith("log ")) {
        command.removePrefix("log ").removePrefix("a set of ").removePrefix("one set of ")
    } else {
        command
    }
    val spoken = normalizeNumberWords(namedSet)
    val reps = spokenReps.matchEntire(spoken)
    val weighted = spokenWeighted.matchEntire(spoken)
    val timed = spokenTimed.matchEntire(spoken)
    val spokenName = (weighted ?: timed ?: reps)?.groupValues?.get(1) ?: return null
    if (normalizeNumberWords(voiceWords(exercise)).replace(" ", "") != spokenName.replace(" ", "")) return null

    if (timed != null && reply.reps == null && reply.weight == null && reply.unit == null) {
        val seconds = timed.groupValues[2].toIntOrNull()?.takeIf { it in 1..86_400 && it == reply.seconds } ?: return null
        return VoiceSetCommand.LogNamed(exercise, null, null, seconds * 1_000L, null)
    }
    if (reply.seconds != null) return null
    val repsText = (weighted ?: reps)?.groupValues?.get(2).orEmpty()
    val spokenReps = if (repsText.isEmpty()) null else repsText.toIntOrNull()?.takeIf { it in 1..1_000 } ?: return null
    if (spokenReps != reply.reps) return null
    if (weighted == null) {
        if (reply.weight != null || reply.unit != null) return null
        return VoiceSetCommand.LogNamed(exercise, spokenReps, null, null, null)
    }
    val value = weighted.groupValues[3].toDoubleOrNull()?.takeIf { it in 0.0..10_000.0 && it == reply.weight } ?: return null
    val label = if (weighted.groupValues[4] in setOf("lb", "lbs", "pound", "pounds")) "lb" else "kg"
    if (reply.unit != label) return null
    val unit = if (label == "lb") WeightUnit.POUNDS else WeightUnit.KILOGRAMS
    return VoiceSetCommand.LogNamed(
        exercise, spokenReps, WeightKg.fromDisplay(value, unit), null, "${weighted.groupValues[3]} $label"
    )
}

internal fun voiceWords(value: String): String = value.lowercase()
    .replace(Regex("\\bdumbells?\\b")) { if (it.value.endsWith("s")) "dumbbells" else "dumbbell" }
    .replace(Regex("(?<=\\d)(?=(?:lbs?|kgs?|reps?|seconds?)\\b)"), " ")
    .replace(Regex("(?<![0-9])\\.|\\.(?![0-9])"), " ")
    .replace(Regex("[^\\p{L}\\p{N}.]+"), " ").trim()

private val negativeSpeech = Regex("[-−]\\s*\\d|\\b(?:negative|minus)\\b", RegexOption.IGNORE_CASE)
private val conversationalPrefix = Regex("^(?:do not|don t|dont|never|no|i|we|you|what|when|how|can|could|should|would|did|is|was|undo)\\b")
private val spokenReps = Regex("(.+?) ([0-9]+) (?:reps?|repetitions?)")
private val jsonFence = Regex("```(?:json)?[ \\t]*\\r?\\n([\\s\\S]+?)\\r?\\n```", RegexOption.IGNORE_CASE)
private val spokenWeighted = Regex("(.+?) (?:([0-9]+) (?:reps?|repetitions?) )?(?:at |with )?([0-9]+(?:\\.[0-9]+)?) (lb|lbs|pounds?|kg|kgs|kilos?|kilograms?)")
private val spokenTimed = Regex("(.+?) (?:for )?([0-9]+) seconds?")
private val smallNumbers = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
    "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
private val numberWord = Regex(
    "\\b(?:${tens.joinToString("|")})(?: (?:${smallNumbers.subList(1, 10).joinToString("|")}))?\\b|" +
        "\\b(?:${smallNumbers.joinToString("|")})\\b"
)
private val hundreds = Regex("\\b([1-9]) hundred(?: (?:and )?([1-9][0-9]?))?\\b")

private fun normalizeNumberWords(words: String): String = numberWord.replace(words) { match ->
    val parts = match.value.split(" ")
    val tensIndex = tens.indexOf(parts[0])
    if (tensIndex == -1) smallNumbers.indexOf(parts[0]).toString()
    else ((tensIndex + 2) * 10 + (parts.getOrNull(1)?.let(smallNumbers::indexOf) ?: 0)).toString()
}.let { digits ->
    hundreds.replace(digits) { match ->
        val trailing = match.groupValues[2].toIntOrNull() ?: 0
        (match.groupValues[1].toInt() * 100 + trailing).toString()
    }
}

internal fun VoiceSetCommand.LogNamed.withSpokenMeasurement(
    measure: MeasureSpec,
    transcript: String,
    weightUnit: WeightUnit
): VoiceSetCommand.LogNamed? {
    if (transcript.length !in 1..100 || transcript.trimEnd().endsWith('?') || negativeSpeech.containsMatchIn(transcript)) return null
    val words = normalizeNumberWords(voiceWords(transcript)).removePrefix("please ").removeSuffix(" please")
    val (amount, unit) = spokenQuantity.matchEntire(words.replace(" point ", "."))?.destructured ?: return null
    return when (measure.kind) {
        MeasureKind.REPETITIONS ->
            if (unit in setOf("", "rep", "reps", "repetition", "repetitions")) withMeasurement(measure, amount, weightUnit) else null
        MeasureKind.LOAD -> {
            val spokenUnit = when (unit) {
                "" -> weightUnit
                "lb", "lbs", "pound", "pounds" -> WeightUnit.POUNDS
                "kg", "kgs", "kilogram", "kilograms", "kilo", "kilos" -> WeightUnit.KILOGRAMS
                else -> return null
            }
            withMeasurement(measure, amount, spokenUnit)
        }
        MeasureKind.DURATION -> {
            val multiplier = when (unit) {
                "", "s", "sec", "second", "seconds" -> 1_000
                "min", "minute", "minutes" -> 60_000
                else -> return null
            }
            val durationMs = (amount.toDouble() * multiplier).takeIf { it in 1.0..86_400_000.0 } ?: return null
            copy(durationMs = durationMs.toLong())
        }
        MeasureKind.DISTANCE -> {
            val multiplier = when (unit) {
                "", "m", "meter", "meters", "metre", "metres" -> 1
                "km", "kilometer", "kilometers", "kilometre", "kilometres" -> 1_000
                else -> return null
            }
            withMeasurement(measure, (amount.toDouble() * multiplier).toString(), weightUnit)
        }
    }
}

private val spokenQuantity = Regex("([0-9]+(?:\\.[0-9]+)?) ?([a-z]*)")

internal fun VoiceSetCommand.LogNamed.withMeasurement(
    measure: MeasureSpec,
    value: String,
    weightUnit: WeightUnit
): VoiceSetCommand.LogNamed? = when (measure.kind) {
    MeasureKind.REPETITIONS -> parseRepsInput(value).value?.let { copy(reps = it) }
    MeasureKind.LOAD -> {
        val role = requireNotNull(measure.loadRole)
        parseWeightInput(value, weightUnit, role).value?.let { weight ->
            copy(weight = weight, spokenWeight = "${formatDisplayWeight(weight, weightUnit)} ${weightUnitLabel(weightUnit)}", loadRole = role)
        }
    }
    MeasureKind.DURATION -> parseDurationInput(value)?.takeIf { it > 0 }?.let { copy(durationMs = it) }
    MeasureKind.DISTANCE -> parseDistanceInput(value).value?.let { copy(distanceMeters = it) }
}
