package com.jjswigut.oopsallprs.ui.routine

import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.domain.usecase.PersonalRecordDerivationUseCase
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

class RoutineTrainingContextTest {
    @Test
    fun exportsOnlySelectedExercisesFromCompletedWorkouts() = runTest {
        val harness = FoundationHarness()
        val start = Instant.parse("2026-12-03T15:00:00Z")
        val workout = harness.lifecycle.startEmpty(start).successValue()
        val bench = harness.setLogging.addExercise(workout.id, harness.weightedReference, start).successValue()
        val pullUp = harness.setLogging.addExercise(workout.id, harness.bodyweightReference, start).successValue()
        val confirmedBench = harness.setLogging.confirmSet(
            workout.id, bench.id, SetKind.WEIGHTED,
            reps = 5, weight = WeightKg(100.0), position = 0, loggedAt = start + 1.minutes
        ).successValue()
        harness.setLogging.confirmSet(
            workout.id, pullUp.id, SetKind.BODYWEIGHT,
            reps = 11, weight = null, position = 0, loggedAt = start + 2.minutes
        ).successValue()
        harness.routines.finishWorkout(workout.id, start + 3.minutes).successValue()
        val activeStart = start + 60.minutes
        val active = harness.lifecycle.startEmpty(activeStart).successValue()
        val activeBench = harness.setLogging.addExercise(active.id, harness.weightedReference, activeStart).successValue()
        harness.setLogging.confirmSet(
            active.id, activeBench.id, SetKind.WEIGHTED,
            reps = 17, weight = WeightKg(110.0), position = 0, loggedAt = activeStart + 1.minutes
        ).successValue()

        val context = RoutineTrainingContext(harness.store, harness.store, PersonalRecordDerivationUseCase(harness.store))
        val now = Instant.parse("2026-12-06T15:00:00Z")
        val scoped = context.read(
            TrainingContextPeriod.WEEK, WeightUnit.KILOGRAMS,
            exerciseIds = setOf(harness.weightedReference.exerciseCatalogId), now = now, zone = TimeZone.UTC
        )
        assertEquals(1, scoped.setCount)
        assertTrue(scoped.text.contains("W1-S1 2026-12-03 \"Bench Press\" | reps=5, external_resistance=100.0 kg"))
        assertTrue(scoped.text.contains("W1-S1 | weight_for_reps"))
        assertFalse(scoped.text.contains("Pull-Up"))
        assertFalse(scoped.text.contains("reps=17"))
        assertFalse(scoped.text.contains(confirmedBench.id.value))

        val allExercises = context.read(TrainingContextPeriod.WEEK, WeightUnit.KILOGRAMS, now = now, zone = TimeZone.UTC)
        assertEquals(2, allExercises.setCount)
        assertTrue(allExercises.text.contains("W1-S2 2026-12-03 \"Pull-Up\" | reps=11"))
    }

    @Test
    fun derivesRunningRecordsBeforeScopingAndReflectsDeletion() = runTest {
        val harness = FoundationHarness()
        harness.logBench("2026-11-20T15:00:00Z", 100.0)
        harness.logBench("2026-12-01T15:00:00Z", 90.0)
        val record = harness.logBench("2026-12-03T15:00:00Z", 101.25)
        val now = Instant.parse("2026-12-06T15:00:00Z")
        val zone = TimeZone.of("America/New_York")
        val context = RoutineTrainingContext(harness.store, harness.store, PersonalRecordDerivationUseCase(harness.store))
        val before = harness.store.personalRecords()
        val week = context.read(TrainingContextPeriod.WEEK, WeightUnit.KILOGRAMS, now = now, zone = zone)
        assertEquals(2, week.setCount)
        assertTrue(week.summary.startsWith("2026-11-30 through 2026-12-06"))
        assertTrue(week.text.contains("W1-S1 2026-12-01 \"Bench Press\" | reps=5, external_resistance=90.0 kg"))
        assertFalse(week.text.contains("W1-S1 |"))
        assertTrue(week.text.contains("W2-S1 | weight_for_reps | 101.25 kg at 5 reps"))
        assertFalse(week.text.contains(record.value))
        assertEquals(before, harness.store.personalRecords())

        val month = context.read(TrainingContextPeriod.FOUR_WEEKS, WeightUnit.KILOGRAMS, now = now, zone = zone)
        assertEquals(3, month.setCount)
        harness.routines.deleteCompletedWorkout(record, now).successValue()
        val updated = context.read(TrainingContextPeriod.WEEK, WeightUnit.KILOGRAMS, now = now, zone = zone)
        assertEquals(1, updated.setCount)
        assertFalse(updated.text.contains("101.25"))
        assertTrue(updated.text.endsWith("None"))
    }

    private suspend fun FoundationHarness.logBench(date: String, kilograms: Double): com.jjswigut.oopsallprs.domain.model.FoundationId {
        val start = Instant.parse(date)
        val workout = lifecycle.startEmpty(start).successValue()
        val exercise = setLogging.addExercise(workout.id, weightedReference, start).successValue()
        setLogging.confirmSet(
            workout.id, exercise.id, SetKind.WEIGHTED,
            reps = 5, weight = WeightKg(kilograms), position = 0, loggedAt = start + 1.minutes
        ).successValue()
        return routines.finishWorkout(workout.id, start + 2.minutes).successValue().workout.id
    }
}
