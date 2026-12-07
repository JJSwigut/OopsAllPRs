package com.jjswigut.oopsallprs.ui.routine

import com.jjswigut.oopsallprs.domain.model.ExerciseCatalogItem
import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.LoadRole
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.OrderedPosition
import com.jjswigut.oopsallprs.domain.model.RestConfiguration
import com.jjswigut.oopsallprs.domain.model.ReusableRoutine
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.LoggingConfiguration
import com.jjswigut.oopsallprs.domain.model.UserExerciseConfiguration
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.domain.model.newFoundationId
import com.jjswigut.oopsallprs.domain.model.resolveLoggingConfiguration
import com.jjswigut.oopsallprs.ui.workout.weightUnitLabel
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal const val MAX_TEMPLATE_TEXT = 65_536
internal const val MAX_TEMPLATE_EXERCISES = 30
private const val MAX_SETS_PER_EXERCISE = 30
private const val ROUTINE_TYPE = "oopsallprs.routine"
private const val ROUTINE_VERSION = 1
private val json = Json { prettyPrint = true }
private val fencedJson = Regex("\\A```(?:json)?[ \\t]*\\r?\\n([\\s\\S]*)\\r?\\n```\\z", RegexOption.IGNORE_CASE)

internal data class ExchangeExercise(
    val definition: ExerciseCatalogItem,
    val mode: ExerciseLoggingMode?
) {
    val reference: String
        get() = definition.seedKey?.value ?: "local:${definition.id.value}"
}

internal fun ExerciseCatalogItem.toExchangeExercise(default: UserExerciseConfiguration?): ExchangeExercise {
    return ExchangeExercise(this, resolveLoggingConfiguration(default).configuration.exchangeMode())
}

internal fun LoggingConfiguration.exchangeMode(): ExerciseLoggingMode? {
    val byKind = measures.associateBy { it.kind }
    return when (byKind.keys) {
        setOf(MeasureKind.REPETITIONS) -> ExerciseLoggingMode.BODYWEIGHT
        setOf(MeasureKind.DURATION) -> ExerciseLoggingMode.TIMED
        setOf(MeasureKind.REPETITIONS, MeasureKind.LOAD) ->
            ExerciseLoggingMode.WEIGHTED.takeIf { byKind[MeasureKind.LOAD]?.loadRole == LoadRole.EXTERNAL_RESISTANCE }
        else -> null
    }
}

@Serializable
private data class RoutineProposal(
    val type: String,
    val version: Int,
    val name: String,
    val weightUnit: String,
    val exercises: List<ExerciseProposal>
)

@Serializable
private data class ExerciseProposal(
    val exerciseRef: String,
    val restSeconds: Int? = null,
    val sets: List<SetProposal>
)

@Serializable
private data class SetProposal(
    val reps: Int? = null,
    val weight: Double? = null,
    val durationSeconds: Long? = null
)

internal data class TemplateImport(
    val draft: RoutineEditorDraft,
    val conversions: List<String>
)

internal sealed interface TemplateReview {
    data class Ready(val value: TemplateImport) : TemplateReview
    data class Invalid(val message: String) : TemplateReview
    data class MissingExercise(val index: Int, val reference: String) : TemplateReview
}

internal fun buildRoutinePrompt(
    request: String,
    exercises: List<ExchangeExercise>,
    weightUnit: WeightUnit,
    context: String? = null,
    availableEquipment: String = ""
): String = buildString {
    val unit = weightUnitLabel(weightUnit)
    appendLine(request.trim())
    val equipment = availableEquipment.trim()
    if (equipment.isNotEmpty()) appendLine("Available equipment: $equipment")
    appendLine()
    appendLine("Eligible exercises (reference | name | equipment | targets)")
    exercises.forEach { exercise ->
        val targets = when (exercise.mode) {
            ExerciseLoggingMode.WEIGHTED -> "reps, optional weight"
            ExerciseLoggingMode.BODYWEIGHT -> "reps"
            ExerciseLoggingMode.TIMED -> "durationSeconds"
            null -> error("Prompt exercises must support template targets")
        }
        appendLine("${exercise.reference} | ${exercise.definition.displayName} | ${exercise.definition.equipment} | $targets")
    }
    if (!context.isNullOrBlank()) {
        appendLine()
        appendLine(context)
    }
    appendLine()
    appendLine("Use only the listed exercise references. Ask follow-up questions if needed.")
    appendLine("When I ask for the final template, return one JSON object using the format below, with no surrounding prose.")
    appendLine("Return at most $MAX_TEMPLATE_EXERCISES exercises and $MAX_SETS_PER_EXERCISE sets per exercise.")
    appendLine("Use $unit for every proposed weight. If a source value uses another unit, convert it before using it.")
    appendLine("Use positive whole reps or seconds. Omit weight when I ask you to leave it open or when the evidence is insufficient.")
    appendLine("Omit restSeconds for the app default or use 0 to disable rest.")
    appendLine("I will review the template in Oops All PRs.")
    val example = exercises.first()
    val set = when (example.mode) {
        ExerciseLoggingMode.TIMED -> SetProposal(durationSeconds = 30)
        else -> SetProposal(reps = 8)
    }
    append(json.encodeToString(RoutineProposal(
        ROUTINE_TYPE, ROUTINE_VERSION, "Example template", unit, listOf(ExerciseProposal(example.reference, 90, listOf(set)))
    )))
}

internal fun reviewRoutineProposal(
    input: String,
    catalog: List<ExchangeExercise>,
    defaultRestSeconds: Int,
    replacements: Map<Int, FoundationId> = emptyMap()
): TemplateReview = try {
    val proposal = parseProposal(input)
    val unit = if (proposal.weightUnit == "lb") WeightUnit.POUNDS else WeightUnit.KILOGRAMS
    val activeCatalog = catalog.filter { it.definition.archivedAt == null }
    val conversions = mutableListOf<String>()
    val exercises = proposal.exercises.mapIndexed { index, exercise ->
        val replacement = replacements[index]
        val resolved = activeCatalog.singleOrNull {
            if (replacement == null) it.reference == exercise.exerciseRef else it.definition.id == replacement
        } ?: throw MissingReference(index, exercise.exerciseRef)
        val number = index + 1
        val mode = resolved.mode ?: invalid("Exercise $number uses a logging configuration that templates from AI do not support.")
        val rest = exercise.restSeconds ?: defaultRestSeconds
        val sets = exercise.sets.mapIndexed { setIndex, set ->
            val location = "Exercise $number, set ${setIndex + 1}"
            validateTargets(set, mode, location)
            val weight = set.weight?.let {
                val converted = WeightKg.fromDisplay(it, unit)
                if (!converted.value.isFinite()) invalid("$location has a weight that is too large.")
                if (unit == WeightUnit.POUNDS) {
                    conversions += "${resolved.definition.displayName}, set ${setIndex + 1}: $it lb → ${converted.value} kg"
                }
                converted
            }
            RoutineSetDraft(
                draftId = newFoundationId("routine-set-draft"),
                position = OrderedPosition(setIndex),
                setKind = mode.exchangeSetKind(),
                targetWeight = weight,
                targetReps = set.reps,
                targetDurationMs = set.durationSeconds?.times(1_000)
            )
        }
        RoutineExerciseDraft(
            draftId = newFoundationId("routine-exercise-draft"),
            exerciseCatalogId = resolved.definition.id,
            displayName = resolved.definition.displayName,
            isBodyweight = resolved.definition.isBodyweight,
            loggingMode = mode,
            position = OrderedPosition(index),
            rest = if (rest == 0) RestConfiguration.disabled() else RestConfiguration(rest),
            plannedSets = sets
        )
    }
    TemplateReview.Ready(TemplateImport(RoutineEditorDraft(name = proposal.name, exercises = exercises), conversions))
} catch (error: MissingReference) {
    TemplateReview.MissingExercise(error.index, error.reference)
} catch (error: InvalidProposal) {
    TemplateReview.Invalid(error.message.orEmpty())
} catch (_: SerializationException) {
    TemplateReview.Invalid("Paste one valid JSON object or a single JSON code block.")
}

private fun parseProposal(input: String): RoutineProposal {
    if (input.length > MAX_TEMPLATE_TEXT) invalid("Template text exceeds $MAX_TEMPLATE_TEXT characters.")
    val trimmed = input.trim().removePrefix("\uFEFF").trimStart()
    val body = fencedJson.matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
    // Bound nesting before constructing the JSON tree. Escaped quotes must stay inside strings.
    var depth = 0
    var inString = false
    var escaped = false
    for (character in body) {
        if (inString) {
            if (escaped) escaped = false
            else if (character == '\\') escaped = true
            else if (character == '"') inString = false
        } else when (character) {
            '"' -> inString = true
            '{', '[' -> if (++depth > 5) invalid("Template JSON is nested too deeply.")
            '}', ']' -> depth--
        }
    }
    val root = json.parseToJsonElement(body).objectAt("Template")
    root.checkKeys("Template", "type", "version", "name", "weightUnit", "exercises")
    if (root["type"].stringValue() != ROUTINE_TYPE) invalid("Template type must be $ROUTINE_TYPE.")
    if (root["version"].numberValue()?.intOrNull != ROUTINE_VERSION) invalid("Template version must be $ROUTINE_VERSION.")
    val name = root["name"].stringValue()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 120 }
        ?: invalid("Use a template name of 1 to 120 characters.")
    val unit = root["weightUnit"].stringValue()?.takeIf { it == "lb" || it == "kg" }
        ?: invalid("Weight unit must be lb or kg.")
    val exercises = root["exercises"].boundedArray("Template exercises", MAX_TEMPLATE_EXERCISES).mapIndexed { index, value ->
        val location = "Exercise ${index + 1}"
        val exercise = value.objectAt(location)
        exercise.checkKeys(location, "exerciseRef", "restSeconds", "sets")
        val ref = exercise["exerciseRef"].stringValue()?.takeIf { it.isNotBlank() && it.length <= 256 }
            ?: invalid("$location needs a valid exerciseRef.")
        val rest = exercise["restSeconds"]?.let {
            it.numberValue()?.intOrNull?.takeIf { seconds -> seconds >= 0 }
                ?: invalid("$location restSeconds must be a nonnegative whole number.")
        }
        val sets = exercise["sets"].boundedArray("$location sets", MAX_SETS_PER_EXERCISE).mapIndexed { setIndex, entry ->
            val setLocation = "$location, set ${setIndex + 1}"
            val set = entry.objectAt(setLocation)
            set.checkKeys(setLocation, "reps", "weight", "durationSeconds")
            SetProposal(
                reps = set["reps"]?.let {
                    it.numberValue()?.intOrNull?.takeIf { reps -> reps > 0 }
                        ?: invalid("$setLocation reps must be a positive whole number.")
                },
                weight = set["weight"]?.let {
                    it.numberValue()?.doubleOrNull?.takeIf { weight -> weight.isFinite() && weight >= 0.0 }
                        ?: invalid("$setLocation weight must be a finite, nonnegative number.")
                },
                durationSeconds = set["durationSeconds"]?.let {
                    it.numberValue()?.longOrNull?.takeIf { seconds -> seconds in 1..Long.MAX_VALUE / 1_000 }
                        ?: invalid("$setLocation durationSeconds must be a positive whole number within range.")
                }
            )
        }
        ExerciseProposal(ref, rest, sets)
    }
    return RoutineProposal(ROUTINE_TYPE, ROUTINE_VERSION, name, unit, exercises)
}

private fun validateTargets(set: SetProposal, mode: ExerciseLoggingMode, location: String) {
    when (mode) {
        ExerciseLoggingMode.TIMED -> if (set.durationSeconds == null || set.reps != null || set.weight != null) {
            invalid("$location requires durationSeconds only.")
        }
        ExerciseLoggingMode.BODYWEIGHT -> if (set.reps == null || set.durationSeconds != null || set.weight != null) {
            invalid("$location requires reps only.")
        }
        ExerciseLoggingMode.WEIGHTED -> if (set.reps == null || set.durationSeconds != null) {
            invalid("$location requires reps and accepts optional weight.")
        }
    }
}

private fun JsonElement?.objectAt(location: String): JsonObject =
    this as? JsonObject ?: invalid("$location must be a JSON object.")

private fun JsonElement?.boundedArray(location: String, max: Int): JsonArray =
    (this as? JsonArray)?.takeIf { it.size in 1..max }
        ?: invalid("$location must contain 1 to $max entries.")

private fun JsonObject.checkKeys(location: String, vararg supported: String) {
    keys.firstOrNull { it !in supported }?.let { invalid("$location has an unsupported field: ${it.take(60)}.") }
}

private fun JsonElement?.stringValue(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.numberValue(): JsonPrimitive? =
    (this as? JsonPrimitive)?.takeUnless { it.isString }

private class InvalidProposal(message: String) : Exception(message)
private class MissingReference(val index: Int, val reference: String) : Exception()
private fun invalid(message: String): Nothing = throw InvalidProposal(message)

internal fun ExerciseLoggingMode.exchangeSetKind(): SetKind = when (this) {
    ExerciseLoggingMode.WEIGHTED -> SetKind.WEIGHTED
    ExerciseLoggingMode.BODYWEIGHT -> SetKind.BODYWEIGHT
    ExerciseLoggingMode.TIMED -> SetKind.TIMED
}

internal data class TemplateVariation(val name: String, val exerciseIds: Set<FoundationId>, val text: String)

internal fun ReusableRoutine.toTemplateVariation(
    catalog: Map<FoundationId, ExchangeExercise>,
    weightUnit: WeightUnit
): TemplateVariation? {
    if (name.isBlank() || name.length > 120 || exercises.size !in 1..MAX_TEMPLATE_EXERCISES) return null
    val entries = exercises.sortedBy { it.position.value }.map { exercise ->
        val current = catalog[exercise.exerciseCatalogId] ?: return null
        val mode = current.mode ?: return null
        if (exercise.resolvedLoggingConfiguration.configuration.exchangeMode() != mode ||
            exercise.groupId != null || exercise.groupRounds != null || exercise.groupPosition != null ||
            (!exercise.rest.autoStart && exercise.rest.durationSeconds != 0) ||
            exercise.plannedSets.size !in 1..MAX_SETS_PER_EXERCISE
        ) return null
        val sets = exercise.plannedSets.sortedBy { it.position.value }.map { set ->
            val weight = set.targetWeight?.displayValue(weightUnit)
            if (set.setKind != mode.exchangeSetKind() ||
                set.targetDistanceMeters != null || set.effortTarget != null ||
                weight?.isFinite() == false
            ) return null
            val duration = set.targetDurationMs
            if (duration != null && (duration <= 0L || duration % 1_000L != 0L)) return null
            val proposal = SetProposal(set.targetReps, weight, duration?.div(1_000))
            try {
                validateTargets(proposal, mode, "Source template")
                if (proposal.reps != null && proposal.reps <= 0) return null
            } catch (_: InvalidProposal) {
                return null
            }
            proposal
        }
        ExerciseProposal(current.reference, exercise.rest.durationSeconds, sets)
    }
    val encoded = json.encodeToString(
        RoutineProposal(ROUTINE_TYPE, ROUTINE_VERSION, name, weightUnitLabel(weightUnit), entries)
    )
    if (encoded.length > MAX_TEMPLATE_TEXT) return null
    return TemplateVariation(
        name,
        exercises.map { it.exerciseCatalogId }.toSet(),
        "Starting template (planned targets, not workout results)\n$encoded"
    )
}
