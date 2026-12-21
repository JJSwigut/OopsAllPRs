package com.jjswigut.oopsallprs.ui.history

import com.jjswigut.oopsallprs.domain.model.CompletedExercise
import com.jjswigut.oopsallprs.domain.model.CompletedWorkout
import com.jjswigut.oopsallprs.domain.model.ExerciseSet
import com.jjswigut.oopsallprs.domain.model.Effort
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.LoggingConfigurationId
import com.jjswigut.oopsallprs.domain.model.PersonalRecord
import com.jjswigut.oopsallprs.domain.model.PersonalRecordKind
import com.jjswigut.oopsallprs.domain.model.ProgressEvidenceMetric
import com.jjswigut.oopsallprs.domain.model.ReusableRoutine
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.domain.model.WireCode
import com.jjswigut.oopsallprs.ui.common.shortDateLabel
import com.jjswigut.oopsallprs.ui.progress.baselineProgressRecordIds
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class CompletedWorkoutSummary(
    val workoutId: FoundationId,
    val startedAt: Instant,
    val finishedAt: Instant,
    val durationMs: Long,
    val durationLabel: String,
    val exerciseCount: Int,
    val setCount: Int,
    val prCount: Int,
    val baselineCount: Int = 0,
    val exercises: List<CompletedExerciseSummary>
)

data class CompletedExerciseSummary(
    val completedExerciseId: FoundationId,
    val exerciseCatalogId: FoundationId,
    val displayName: String,
    val isBodyweight: Boolean,
    val position: Int,
    val setRows: List<CompletedSetSummary>
)

data class CompletedSetSummary(
    val setId: FoundationId,
    val position: Int,
    val setKind: SetKind,
    val reps: Int?,
    val weight: WeightKg?,
    val durationMs: Long?,
    val distanceMeters: Double? = null,
    val observedEffort: Effort? = null,
    val matchedPreviousSet: Boolean = false,
    val loggedAt: Instant,
    val prMarkers: List<CompletedPrMarker> = emptyList()
)

data class CompletedPrMarker(
    val kind: PersonalRecordKind,
    val metricCode: WireCode = kind.legacyMetricCode(),
    val label: String,
    val value: Double,
    val weight: WeightKg? = null,
    val reps: Int? = null,
    val achievedAt: Instant,
    val recordId: FoundationId,
    val exerciseCatalogId: FoundationId,
    val sourceWorkoutId: FoundationId,
    val sourceSetId: FoundationId,
    val captureConfigurationId: LoggingConfigurationId,
    val isBaseline: Boolean = false
)

data class HistoryListItem(
    val workoutId: FoundationId,
    val title: String,
    val dateLabel: String,
    val finishedAt: Instant,
    val durationLabel: String,
    val exerciseCount: Int,
    val setCount: Int
)

data class TemplateListItem(
    val templateId: FoundationId,
    val name: String,
    val exerciseCount: Int,
    val setTargetCount: Int,
    val sourceCompletedWorkoutId: FoundationId?
)

data class TemplateSaveDraft(
    val completedWorkoutId: FoundationId,
    val name: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null
)

fun CompletedWorkout.toSummary(
    personalRecords: List<PersonalRecord> = emptyList(),
    previousWorkouts: List<CompletedWorkout> = emptyList()
): CompletedWorkoutSummary {
    val baselineRecordIds = baselineProgressRecordIds(personalRecords)
    val priorWorkouts = previousWorkouts.asSequence()
        .filter { it.finishedAt < finishedAt }
        .sortedByDescending { it.finishedAt }
        .toList()
    val recordsBySetId = personalRecords
        .filter { it.sourceWorkoutId == id && it.evidenceMetric() != null }
        .groupBy { it.sourceSetId }
    val exerciseSummaries = exercises
        .sortedBy { it.position.value }
        .map { exercise ->
            val previousExercise = priorWorkouts.firstNotNullOfOrNull { workout ->
                workout.exercises.firstOrNull { it.exerciseCatalogId == exercise.exerciseCatalogId }
            }
            exercise.toSummary(
                recordsBySetId,
                previousExercise?.loggedSets.orEmpty(),
                baselineRecordIds
            )
        }
    val setCount = exerciseSummaries.sumOf { it.setRows.size }
    val prMarkers = exerciseSummaries.flatMap { exercise -> exercise.setRows.flatMap { it.prMarkers } }
    val prCount = prMarkers.size
    val baselineCount = prMarkers.count { it.isBaseline }
    return CompletedWorkoutSummary(
        workoutId = id,
        startedAt = startedAt,
        finishedAt = finishedAt,
        durationMs = durationMs,
        durationLabel = formatDuration(durationMs),
        exerciseCount = exerciseSummaries.size,
        setCount = setCount,
        prCount = prCount,
        baselineCount = baselineCount,
        exercises = exerciseSummaries
    )
}

fun List<CompletedWorkout>.toHistoryRows(): List<HistoryListItem> =
    sortedByDescending { it.finishedAt }.map { workout ->
        HistoryListItem(
            workoutId = workout.id,
            title = workout.historyWorkoutTitle(),
            dateLabel = workout.finishedAt.historyListDateLabel(),
            finishedAt = workout.finishedAt,
            durationLabel = formatDuration(workout.durationMs),
            exerciseCount = workout.exercises.size,
            setCount = workout.exercises.sumOf { exercise -> exercise.loggedSets.count { it.isLogged } }
        )
    }

fun ReusableRoutine.toTemplateListItem(): TemplateListItem =
    TemplateListItem(
        templateId = id,
        name = name,
        exerciseCount = exercises.size,
        setTargetCount = exercises.sumOf { it.plannedSets.size },
        sourceCompletedWorkoutId = sourceCompletedWorkoutId
    )

private fun CompletedExercise.toSummary(
    recordsBySetId: Map<FoundationId, List<PersonalRecord>>,
    previousSets: List<ExerciseSet>,
    baselineRecordIds: Set<FoundationId>
): CompletedExerciseSummary {
    val rows = loggedSets
        .filter { it.loggedAt != null }
        .sortedBy { it.position.value }
        .map { set ->
            val matched = previousSets.any { previous ->
                previous.position == set.position && previous.captureConfigurationId == set.captureConfigurationId &&
                    previous.isLogged && set.matchesCapturedValues(previous)
            }
            set.toSummary(
                recordsBySetId[set.id].orEmpty().filter { it.exerciseCatalogId == exerciseCatalogId },
                matched,
                baselineRecordIds
            )
        }
    return CompletedExerciseSummary(
        completedExerciseId = id,
        exerciseCatalogId = exerciseCatalogId,
        displayName = displayNameSnapshot,
        isBodyweight = rows.any { it.setKind == SetKind.BODYWEIGHT || it.setKind == SetKind.TIMED },
        position = position.value,
        setRows = rows
    )
}

private fun ExerciseSet.toSummary(
    records: List<PersonalRecord>,
    matchedPreviousSet: Boolean,
    baselineRecordIds: Set<FoundationId>
): CompletedSetSummary =
    CompletedSetSummary(
        setId = id,
        position = position.value,
        setKind = setKind,
        reps = reps,
        weight = weight,
        durationMs = durationMs,
        distanceMeters = distanceMeters,
        observedEffort = observedEffort,
        matchedPreviousSet = matchedPreviousSet,
        loggedAt = requireNotNull(loggedAt),
        prMarkers = records
            .distinctBy { it.achievementKey(captureConfigurationId) }
            .sortedBy { it.metricCode.historyOrder() }
            .map { record ->
                record.toMarker(
                    captureConfigurationId,
                    isBaseline = record.id in baselineRecordIds
                )
            }
    )

private data class HistoryAchievementKey(
    val exerciseCatalogId: FoundationId,
    val sourceWorkoutId: FoundationId,
    val sourceSetId: FoundationId,
    val captureConfigurationId: LoggingConfigurationId,
    val metricCode: WireCode,
    val reps: Int?,
    val value: Double,
    val weight: WeightKg?
)

private fun PersonalRecord.achievementKey(configurationId: LoggingConfigurationId) = HistoryAchievementKey(
    exerciseCatalogId, sourceWorkoutId, sourceSetId, configurationId, metricCode, reps, value, weight
)

private fun PersonalRecord.toMarker(configurationId: LoggingConfigurationId, isBaseline: Boolean): CompletedPrMarker =
    CompletedPrMarker(
        kind = recordKind,
        metricCode = metricCode,
        label = when (evidenceMetric()) {
            ProgressEvidenceMetric.WEIGHT_FOR_REPS -> {
                val repsLabel = reps?.let { " x $it" }.orEmpty()
                "${reps ?: 0}-rep PR ${weight?.value?.formatCompact(2).orEmpty()}kg$repsLabel"
            }
            ProgressEvidenceMetric.REPS -> "PR ${historyCountLabel(reps ?: value.roundToInt(), "rep")}"
            ProgressEvidenceMetric.ESTIMATED_ONE_REP_MAX -> "Estimated 1RM PR ${value.formatCompact()}kg"
            ProgressEvidenceMetric.VOLUME -> "PR volume ${value.formatCompact()}"
            ProgressEvidenceMetric.LONGEST_DURATION -> "PR ${value.roundToLong().formatDurationMs()}"
            ProgressEvidenceMetric.LONGEST_DISTANCE -> "PR ${value.formatCompact()} m"
            null -> "Unrecognized record"
        },
        value = value,
        weight = weight,
        reps = reps,
        achievedAt = achievedAt,
        recordId = id,
        exerciseCatalogId = exerciseCatalogId,
        sourceWorkoutId = sourceWorkoutId,
        sourceSetId = sourceSetId,
        captureConfigurationId = configurationId,
        isBaseline = isBaseline
    )

internal fun CompletedSetSummary.historyDisplayLabel(weightUnit: WeightUnit): String {
    val prs = if (prMarkers.isEmpty()) {
        ""
    } else {
        " • ${prMarkers.joinToString { it.historyDetailLabel(weightUnit) }}"
    }
    return historyPerformanceLabel(weightUnit) + prs
}

internal fun CompletedSetSummary.historyPerformanceLabel(weightUnit: WeightUnit): String {
    val valueLabel = listOfNotNull(
        reps?.let { historyCountLabel(it.coerceAtLeast(0), "rep") },
        weight?.historyWeightLabel(weightUnit),
        durationMs?.formatDurationMs(),
        distanceMeters?.let { "${it.formatCompact()} m" }
    ).plus(listOfNotNull(observedEffort?.historyEffortLabel())).joinToString(" • ").ifEmpty { "Performance unavailable" }
    return "Set ${position + 1}: $valueLabel"
}

internal fun CompletedSetSummary.matchedPreviousSetLabel(): String? {
    if (!matchedPreviousSet) return null
    return "Matched last time"
}

private fun WireCode.historyOrder(): Int = when (ProgressEvidenceMetric.fromWireCode(value)) {
    ProgressEvidenceMetric.WEIGHT_FOR_REPS -> 0
    ProgressEvidenceMetric.REPS -> 1
    ProgressEvidenceMetric.ESTIMATED_ONE_REP_MAX -> 2
    ProgressEvidenceMetric.VOLUME -> 3
    ProgressEvidenceMetric.LONGEST_DURATION -> 4
    ProgressEvidenceMetric.LONGEST_DISTANCE -> 5
    null -> Int.MAX_VALUE
}

private fun ExerciseSet.matchesCapturedValues(other: ExerciseSet): Boolean {
    val hasComparableValue = reps != null || weight != null || durationMs != null || distanceMeters != null
    return hasComparableValue && reps == other.reps && weight == other.weight &&
        durationMs == other.durationMs && distanceMeters == other.distanceMeters
}

private fun Effort.historyEffortLabel(): String = when {
    rir != null -> "RIR $rir"
    rpeTenths != null -> "RPE ${(rpeTenths / 10.0).formatCompact()}"
    failureOutcome != null -> if (failureOutcome.name == "REACHED") "Failure reached" else "Failure not reached"
    else -> ""
}

internal fun CompletedPrMarker.historyLabel(weightUnit: WeightUnit): String =
    when (ProgressEvidenceMetric.fromWireCode(metricCode.value)) {
        ProgressEvidenceMetric.WEIGHT_FOR_REPS -> {
            val weightLabel = (weight ?: WeightKg(value)).historyWeightLabel(weightUnit)
            val repsLabel = reps?.let { " x $it" }.orEmpty()
            "${reps ?: 0}-rep PR $weightLabel$repsLabel"
        }
        ProgressEvidenceMetric.REPS -> "PR ${historyCountLabel((reps ?: value.roundToInt()).coerceAtLeast(0), "rep")}"
        ProgressEvidenceMetric.ESTIMATED_ONE_REP_MAX -> "Estimated 1RM PR ${WeightKg(value).historyWeightLabel(weightUnit, decimals = 1)}"
        ProgressEvidenceMetric.VOLUME -> "PR volume ${WeightKg(value).historyWeightLabel(weightUnit, decimals = 1)}·reps"
        ProgressEvidenceMetric.LONGEST_DURATION -> "PR ${value.roundToLong().formatDurationMs()}"
        ProgressEvidenceMetric.LONGEST_DISTANCE -> "PR ${value.formatCompact()} m"
        null -> "Unrecognized record"
    }

internal fun CompletedPrMarker.historyDetailLabel(weightUnit: WeightUnit): String =
    "${historyLabel(weightUnit)} • ${achievedAt.shortDateLabel()}"

private fun WeightKg.historyWeightLabel(unit: WeightUnit, decimals: Int = 2): String =
    "${displayValue(unit).formatCompact(decimals)} ${unit.abbreviation()}"

internal fun Instant.historyDateLabel(timeZone: TimeZone = TimeZone.currentSystemDefault()): String =
    toLocalDateTime(timeZone).let { local ->
        "${local.dayOfWeek.shortLabel()}, ${local.month.shortLabel()} ${local.dayOfMonth}"
    }

internal fun Instant.historyDateTimeLabel(timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
    val local = toLocalDateTime(timeZone)
    return "${local.date} ${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}"
}

internal fun Instant.historyListDateLabel(timeZone: TimeZone = TimeZone.currentSystemDefault()): String {
    val local = toLocalDateTime(timeZone)
    val hour = local.hour % 12
    val displayHour = if (hour == 0) 12 else hour
    val period = if (local.hour < 12) "AM" else "PM"
    return "${local.dayOfWeek.shortLabel()}, ${local.month.shortLabel()} ${local.dayOfMonth} at $displayHour:${local.minute.toString().padStart(2, '0')} $period"
}

internal fun CompletedWorkout.historyWorkoutTitle(): String {
    val exerciseNames = exercises
        .sortedBy { it.position.value }
        .map { it.displayNameSnapshot }
        .filter { it.isNotBlank() }
        .distinct()
    return when (exerciseNames.size) {
        0 -> "Workout"
        1 -> exerciseNames.single()
        2 -> exerciseNames.joinToString(" + ")
        else -> "${exerciseNames.take(2).joinToString(" + ")} +${exerciseNames.size - 2}"
    }
}

private fun kotlinx.datetime.DayOfWeek.shortLabel(): String =
    when (this) {
        kotlinx.datetime.DayOfWeek.MONDAY -> "Mon"
        kotlinx.datetime.DayOfWeek.TUESDAY -> "Tue"
        kotlinx.datetime.DayOfWeek.WEDNESDAY -> "Wed"
        kotlinx.datetime.DayOfWeek.THURSDAY -> "Thu"
        kotlinx.datetime.DayOfWeek.FRIDAY -> "Fri"
        kotlinx.datetime.DayOfWeek.SATURDAY -> "Sat"
        kotlinx.datetime.DayOfWeek.SUNDAY -> "Sun"
    }

private fun kotlinx.datetime.Month.shortLabel(): String =
    when (this) {
        kotlinx.datetime.Month.JANUARY -> "Jan"
        kotlinx.datetime.Month.FEBRUARY -> "Feb"
        kotlinx.datetime.Month.MARCH -> "Mar"
        kotlinx.datetime.Month.APRIL -> "Apr"
        kotlinx.datetime.Month.MAY -> "May"
        kotlinx.datetime.Month.JUNE -> "Jun"
        kotlinx.datetime.Month.JULY -> "Jul"
        kotlinx.datetime.Month.AUGUST -> "Aug"
        kotlinx.datetime.Month.SEPTEMBER -> "Sep"
        kotlinx.datetime.Month.OCTOBER -> "Oct"
        kotlinx.datetime.Month.NOVEMBER -> "Nov"
        kotlinx.datetime.Month.DECEMBER -> "Dec"
    }

internal fun historyCountLabel(count: Int, singular: String, plural: String = singular + "s"): String =
    "$count ${if (count == 1) singular else plural}"

private fun WeightUnit.abbreviation(): String =
    when (this) {
        WeightUnit.KILOGRAMS -> "kg"
        WeightUnit.POUNDS -> "lb"
    }

private fun formatDuration(durationMs: Long): String {
    val normalizedDuration = durationMs.coerceAtLeast(0L)
    if (normalizedDuration in 1L..<60_000L) return "<1m"
    val totalMinutes = normalizedDuration / 60_000L
    val hours = totalMinutes / 60L
    val minutes = totalMinutes % 60L
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
}

internal fun Long?.formatDurationMs(): String {
    val totalSeconds = (((this ?: 0L).coerceAtLeast(0L)) / 1_000L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

private fun Double.formatCompact(decimals: Int = 1): String {
    val factor = if (decimals == 2) 100.0 else 10.0
    val rounded = round(this * factor) / factor
    val whole = rounded.roundToInt()
    return if (abs(rounded - whole.toDouble()) < 0.0001) whole.toString() else rounded.toString()
}

private fun PersonalRecord.evidenceMetric(): ProgressEvidenceMetric? =
    ProgressEvidenceMetric.fromWireCode(metricCode.value)

private fun PersonalRecordKind.legacyMetricCode(): WireCode =
    when (this) {
        PersonalRecordKind.WEIGHT_FOR_REPS -> ProgressEvidenceMetric.WEIGHT_FOR_REPS.wireCode
        PersonalRecordKind.BODYWEIGHT_REPS -> ProgressEvidenceMetric.REPS.wireCode
        PersonalRecordKind.ESTIMATED_ONE_REP_MAX -> ProgressEvidenceMetric.ESTIMATED_ONE_REP_MAX.wireCode
        PersonalRecordKind.VOLUME -> ProgressEvidenceMetric.VOLUME.wireCode
        PersonalRecordKind.TIME -> ProgressEvidenceMetric.LONGEST_DURATION.wireCode
    }
