package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.usecase.ActivePrFeedbackUseCase
import com.jjswigut.oopsallprs.domain.model.ActivePrFeedback
import com.jjswigut.oopsallprs.domain.model.ActivePrFeedbackKind
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.PersonalRecord
import com.jjswigut.oopsallprs.domain.model.PersonalRecordKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import com.jjswigut.oopsallprs.ui.progress.toProgressPrRow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ActiveWorkoutPrFeedbackTest {
    @Test
    fun activeWorkoutLoadsExistingRecordsForSelectedExercise() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exerciseId = harness.weightedReference.exerciseCatalogId
        val record = PersonalRecord(
            id = FoundationId("record-1"),
            exerciseCatalogId = exerciseId,
            recordKind = PersonalRecordKind.WEIGHT_FOR_REPS,
            reps = 5,
            weight = WeightKg(100.0),
            value = 100.0,
            sourceWorkoutId = FoundationId("previous-workout"),
            sourceSetId = FoundationId("previous-set"),
            achievedAt = instant(500),
            createdAt = instant(500)
        )
        harness.store.replaceRecords(listOf(record), emptyList()).successValue()
        val holder = ActiveWorkoutStateHolder(
            harness.setLogging,
            harness.lifecycle,
            progress = harness.store
        )

        holder.hydrate(workout.id)

        assertEquals(listOf(record), holder.state.value.personalRecords)
    }

    @Test
    fun workoutRecordsKeepLatestRepSpecificAndMetricWideBestBeforeValues() {
        val exerciseId = FoundationId("exercise-bench")
        val records = listOf(
            workoutRecord("five-old", exerciseId, PersonalRecordKind.WEIGHT_FOR_REPS, reps = 5, weight = WeightKg(100.0), value = 100.0, achievedAtMs = 100),
            workoutRecord("five-latest", exerciseId, PersonalRecordKind.WEIGHT_FOR_REPS, reps = 5, weight = WeightKg(110.0), value = 110.0, achievedAtMs = 200),
            workoutRecord("eight", exerciseId, PersonalRecordKind.WEIGHT_FOR_REPS, reps = 8, weight = WeightKg(90.0), value = 90.0, achievedAtMs = 300),
            workoutRecord("estimated-old", exerciseId, PersonalRecordKind.ESTIMATED_ONE_REP_MAX, reps = 5, weight = WeightKg(120.0), value = 120.0, achievedAtMs = 250),
            workoutRecord("estimated-latest", exerciseId, PersonalRecordKind.ESTIMATED_ONE_REP_MAX, reps = 3, weight = WeightKg(125.0), value = 125.0, achievedAtMs = 350),
            workoutRecord("volume-old", exerciseId, PersonalRecordKind.VOLUME, reps = 8, weight = WeightKg(300.0), value = 300.0, achievedAtMs = 150),
            workoutRecord("volume-latest", exerciseId, PersonalRecordKind.VOLUME, reps = 5, weight = WeightKg(350.0), value = 350.0, achievedAtMs = 400),
            workoutRecord("other-exercise", FoundationId("exercise-squat"), PersonalRecordKind.WEIGHT_FOR_REPS, reps = 5, weight = WeightKg(200.0), value = 200.0, achievedAtMs = 500)
        )

        val latest = latestWorkoutRecords(records, exerciseId)

        assertEquals(
            setOf("five-latest", "eight", "estimated-latest", "volume-latest"),
            latest.map { it.id.value }.toSet()
        )
        val fiveRepDisplay = latest.single { it.id.value == "five-latest" }
            .toProgressPrRow("Bench Press", WeightUnit.POUNDS)
        assertEquals("242.51 lb x 5", fiveRepDisplay.valueLabel)
    }

    @Test
    fun confirmedRecordSetRendersInlineFeedbackOnLoggedRow() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val holder = ActiveWorkoutStateHolder(
            harness.setLogging,
            harness.lifecycle,
            harness.store,
            ActivePrFeedbackUseCase(harness.store)
        )
        holder.hydrate(workout.id)
        val exerciseId = holder.addExercise(workout.id, harness.weightedReference).successValue()
        holder.updateDraftWeight(exerciseId, WeightKg(100.0))

        holder.confirmDraft(exerciseId).successValue()

        val feedback = holder.state.value.workout?.exerciseBlocks?.single()?.loggedRows?.single()?.prFeedback
        assertNotNull(feedback)
        assertEquals("Baseline set: 100 kg x 5", feedback.label)
    }

    @Test
    fun weightedPrDisplayUsesSelectedWeightUnit() {
        val feedback = ActivePrFeedback(
            setId = FoundationId("set-1"),
            exerciseCatalogId = FoundationId("exercise-1"),
            kind = ActivePrFeedbackKind.WEIGHT_FOR_REPS,
            label = "New 5-rep PR: 100 kg x 5",
            previousValue = 95.0,
            newValue = 100.0
        )

        assertEquals("New 5-rep PR: 220.46 lb x 5", feedback.displayLabel(reps = 5, weightUnit = WeightUnit.POUNDS))
        assertEquals("New 5-rep PR: 100 kg x 5", feedback.displayLabel(reps = 5, weightUnit = WeightUnit.KILOGRAMS))
    }
}

private fun workoutRecord(
    id: String,
    exerciseId: FoundationId,
    kind: PersonalRecordKind,
    reps: Int,
    weight: WeightKg,
    value: Double,
    achievedAtMs: Long
): PersonalRecord = PersonalRecord(
    id = FoundationId(id),
    exerciseCatalogId = exerciseId,
    recordKind = kind,
    reps = reps,
    weight = weight,
    value = value,
    sourceWorkoutId = FoundationId("workout-$id"),
    sourceSetId = FoundationId("set-$id"),
    achievedAt = instant(achievedAtMs),
    createdAt = instant(achievedAtMs)
)
