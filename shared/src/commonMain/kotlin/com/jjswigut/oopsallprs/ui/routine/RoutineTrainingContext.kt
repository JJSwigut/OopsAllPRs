package com.jjswigut.oopsallprs.ui.routine

import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.LegacyLoggingConfigurations
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.LoggingConfigurationId
import com.jjswigut.oopsallprs.domain.model.ProgressEvidenceMetric
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.domain.repository.LoggingConfigurationRepository
import com.jjswigut.oopsallprs.domain.repository.WorkoutRepository
import com.jjswigut.oopsallprs.domain.usecase.PersonalRecordDerivationUseCase
import com.jjswigut.oopsallprs.domain.usecase.RecentTrainingReviewUseCase
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonPrimitive

internal const val MAX_PROMPT_LENGTH = 48_000

internal enum class TrainingContextPeriod(val days: Int) { WEEK(7), FOUR_WEEKS(28) }

internal data class SharedTrainingContext(
    val text: String,
    val summary: String,
    val setCount: Int
)

class RoutineTrainingContext(
    private val workouts: WorkoutRepository,
    private val configurations: LoggingConfigurationRepository,
    private val records: PersonalRecordDerivationUseCase
) {
    internal suspend fun exerciseChoices(): Map<FoundationId, String> =
        workouts.completedWorkouts().sortedByDescending { it.finishedAt }.flatMap { it.exercises }
            .filter { exercise -> exercise.loggedSets.any { it.isLogged } }
            .distinctBy { it.exerciseCatalogId }
            .sortedBy { it.displayNameSnapshot }
            .associate { it.exerciseCatalogId to it.displayNameSnapshot }

    internal suspend fun read(
        period: TrainingContextPeriod,
        unit: WeightUnit,
        exerciseIds: Set<FoundationId>? = null,
        now: Instant = Clock.System.now(),
        zone: TimeZone = TimeZone.currentSystemDefault()
    ): SharedTrainingContext {
        val window = RecentTrainingReviewUseCase().windowAt(now, zone, period.days)
        val startDate = window.startInclusive.toLocalDateTime(zone).date
        val lastDate = now.toLocalDateTime(zone).date
        val ledger = workouts.completedWorkouts()
        val included = ledger.filter { window.includes(it.finishedAt) }.sortedBy { it.finishedAt }
        val setsByWorkout = mutableMapOf<FoundationId, MutableMap<FoundationId, String>>()
        val unitLabel = if (unit == WeightUnit.POUNDS) "lb" else "kg"
        val loadRoles = mutableMapOf<LoggingConfigurationId, String>()
        val facts = buildString {
            appendLine("Recorded training facts for $startDate through $lastDate (local dates)")
            included.forEach { workout ->
                val workoutNumber = setsByWorkout.size + 1
                val setRefs = mutableMapOf<FoundationId, String>()
                workout.exercises.sortedBy { it.position.value }.forEach exerciseLoop@ { exercise ->
                    if (exerciseIds != null && exercise.exerciseCatalogId !in exerciseIds) return@exerciseLoop
                    exercise.loggedSets.sortedBy { it.position.value }.forEach setLoop@ { set ->
                        val loggedDate = set.loggedAt?.toLocalDateTime(zone)?.date ?: return@setLoop
                        val reference = "W$workoutNumber-S${setRefs.size + 1}"
                        if (setRefs.isEmpty()) appendLine("W$workoutNumber • ${workout.finishedAt.toLocalDateTime(zone).date}")
                        setRefs[set.id] = reference
                        val fields = buildList {
                            set.reps?.let { add("reps=$it") }
                            set.weight?.let { weight ->
                                val role = loadRoles.getOrPut(set.captureConfigurationId) {
                                    val configuration = configurations.loggingConfiguration(set.captureConfigurationId)
                                        ?: LegacyLoggingConfigurations.all.firstOrNull { it.id == set.captureConfigurationId }
                                    configuration?.measures?.firstOrNull { it.kind == MeasureKind.LOAD }
                                        ?.loadRole?.wireCode?.value ?: "load_role_unknown"
                                }
                                add("$role=${weight.displayValue(unit)} $unitLabel")
                            }
                            set.durationMs?.let { add("duration=$it ms") }
                            set.distanceMeters?.let { add("distance=$it m") }
                            set.observedEffort?.let { effort ->
                                effort.rpeTenths?.let { add("RPE=${it / 10.0}") }
                                effort.rir?.let { add("RIR=$it") }
                                effort.failureOutcome?.let { add("failure=${it.wireCode.value}") }
                            }
                        }
                        appendLine("$reference $loggedDate ${JsonPrimitive(exercise.displayNameSnapshot)} | ${fields.joinToString(", ")}")
                    }
                }
                if (setRefs.isNotEmpty()) setsByWorkout[workout.id] = setRefs
            }
            if (setsByWorkout.isEmpty()) appendLine("No confirmed sets in the selected scope.")
        }
        val setCount = setsByWorkout.values.sumOf { it.size }
        val earned = if (setCount == 0) emptyList() else records.snapshotFrom(ledger).records
            .filter { setsByWorkout[it.sourceWorkoutId]?.containsKey(it.sourceSetId) == true }
            .sortedWith(compareBy({ it.achievedAt }, { it.metricCode.value }))
        val text = buildString {
            append(facts)
            appendLine("Personal records earned by the included sets")
            if (earned.isEmpty()) appendLine("None")
            earned.forEach { record ->
                val ref = setsByWorkout.getValue(record.sourceWorkoutId).getValue(record.sourceSetId)
                val value = when (ProgressEvidenceMetric.fromWireCode(record.metricCode.value)) {
                    ProgressEvidenceMetric.WEIGHT_FOR_REPS, ProgressEvidenceMetric.ESTIMATED_ONE_REP_MAX -> "${record.value} kg"
                    ProgressEvidenceMetric.VOLUME -> "${record.value} kg·reps"
                    ProgressEvidenceMetric.LONGEST_DURATION -> "${record.value} ms"
                    ProgressEvidenceMetric.LONGEST_DISTANCE -> "${record.value} m"
                    else -> record.value.toString()
                }
                val reps = record.reps?.let { " at $it reps" }.orEmpty()
                appendLine("$ref | ${record.metricCode.value} | $value$reps")
            }
        }.trimEnd()
        return SharedTrainingContext(
            text = text,
            summary = "$startDate through $lastDate • ${setsByWorkout.size} workouts • $setCount sets",
            setCount = setCount
        )
    }
}
