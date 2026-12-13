package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.model.CompletedWorkout
import com.jjswigut.oopsallprs.domain.model.FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.FullAccessState
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.snapshotReference
import com.jjswigut.oopsallprs.domain.usecase.FullAccessUseCases
import com.jjswigut.oopsallprs.domain.usecase.WorkoutLifecycleUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.SAMPLE_CSV
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.setFullAccessForTest
import com.jjswigut.oopsallprs.testing.successValue
import com.jjswigut.oopsallprs.testing.testAppState
import com.jjswigut.oopsallprs.ui.history.historyDateLabel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutRepeatTest {
    @Test
    fun trialIntroIsOnlyVisibleBeforeFirstUseAndHiddenForOwners() {
        assertTrue(WorkoutHomeState().showsTrialIntro)
        assertFalse(WorkoutHomeState(fullAccess = FullAccessState(lifetimeUnlocked = true)).showsTrialIntro)
        assertFalse(WorkoutHomeState(fullAccess = FullAccessState(completedFreeWorkouts = 1)).showsTrialIntro)
    }

    @Test
    fun trialStatusStaysQuietUntilNearTheLimitAndNamesTheExhaustedAction() {
        assertNull(WorkoutHomeState().trialStatusMessage)
        assertEquals(
            "2 free workouts remaining.",
            WorkoutHomeState(
                fullAccess = FullAccessState(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT - 2)
            ).trialStatusMessage
        )
        assertEquals(
            "1 free workout remaining.",
            WorkoutHomeState(
                fullAccess = FullAccessState(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT - 1)
            ).trialStatusMessage
        )
        assertEquals(
            "You've used all $FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT free workouts.",
            WorkoutHomeState(
                fullAccess = FullAccessState(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT)
            ).trialStatusMessage
        )
        assertNull(
            WorkoutHomeState(
                fullAccess = FullAccessState(
                    completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT,
                    lifetimeUnlocked = true
                )
            ).trialStatusMessage
        )
    }

    @Test
    fun trainTracksLatestWithoutTemplatesAndHistoryCanRepeatAnOlderWorkout() = runTest {
        val harness = FoundationHarness()
        val first = harness.completedWorkout("First exercise", 1000)
        val last = harness.completedWorkout("Last exercise", 3000)
        val holder = WorkoutHomeStateHolder(harness.repeatLifecycle(), harness.routines)
        holder.hydrate()

        assertTrue(holder.state.value.templates.isEmpty())
        val recent = assertNotNull(holder.state.value.latestCompletedWorkout)
        assertEquals(last.id, recent.workoutId)
        assertEquals("Last exercise", recent.title)
        assertEquals(last.finishedAt.historyDateLabel(), recent.dateLabel)
        assertFalse(holder.state.value.showsTrialIntro)

        val repeated = holder.repeatCompletedWorkout(first.id).successValue()
        val originalExercise = first.exercises.single()
        val exercise = repeated.exercises.single()
        val originalSet = originalExercise.loggedSets.single()
        val set = exercise.sets.single()
        assertNotEquals(first.sourceActiveWorkoutId, repeated.id)
        assertNotEquals(originalExercise.id, exercise.id)
        assertNotEquals(originalSet.id, set.id)
        assertEquals(originalExercise.exerciseCatalogId, exercise.reference.exerciseCatalogId)
        assertEquals(originalSet.reps, set.reps)
        assertEquals(originalSet.weight, set.weight)
        assertEquals(originalSet.captureConfigurationId, set.captureConfigurationId)
        assertFalse(set.isLogged)
        assertNull(set.observedEffort)
        assertNull(set.editedAt)
        assertEquals(repeated.id, holder.state.value.activeSession?.activeWorkoutId)
        assertEquals(first, harness.store.completedWorkout(first.id))
    }

    @Test
    fun repeatSkipsArchivedExercisesAndFailsIfNoneRemain() = runTest {
        val harness = FoundationHarness()
        val completed = harness.completedWorkout("Available exercise", 1000, "Archived exercise")
        val (available, archived) = completed.exercises
        harness.exerciseCatalog.archiveCustomExercise(archived.exerciseCatalogId).successValue()
        val lifecycle = harness.repeatLifecycle()

        val repeat = lifecycle.repeatCompletedWorkout(completed.id).successValue()
        assertEquals(listOf(available.exerciseCatalogId), repeat.exercises.map { it.reference.exerciseCatalogId })
        lifecycle.discard(repeat.id).successValue()

        harness.exerciseCatalog.archiveCustomExercise(available.exerciseCatalogId).successValue()
        assertIs<FoundationError.Validation>(
            assertIs<FoundationResult.Failure>(lifecycle.repeatCompletedWorkout(completed.id)).error
        )
        assertNull(lifecycle.currentActiveWorkout())
    }

    @Test
    fun repeatRespectsTheTrialGateAndDoesNotReplaceAnActiveWorkout() = runTest {
        val harness = FoundationHarness()
        val completed = harness.completedWorkout("First exercise", 1000)
        val lifecycle = harness.repeatLifecycle()
        val holder = WorkoutHomeStateHolder(
            lifecycle,
            harness.routines,
            FullAccessUseCases(harness.store)
        )
        harness.store.setFullAccessForTest(
            FullAccessState(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT)
        ).successValue()

        assertIs<FoundationResult.Failure>(holder.repeatCompletedWorkout(completed.id))
        assertTrue(holder.state.value.isFullAccessPaywallVisible)
        assertNull(lifecycle.currentActiveWorkout())

        val existing = lifecycle.startEmpty().successValue()
        assertIs<FoundationError.Conflict>(
            assertIs<FoundationResult.Failure>(lifecycle.repeatCompletedWorkout(completed.id)).error
        )
        assertEquals(existing.id, lifecycle.currentActiveWorkout()?.id)
    }

    @Test
    fun dismissingTheInitialPickerKeepsTheNewWorkoutUsable() = runTest {
        val app = testAppState()
        app.exerciseCatalog.ensureSeeded(SAMPLE_CSV).successValue()
        app.startEmptyWorkout()

        val picker = app.exercisePicker.state.value
        val workoutId = assertNotNull(picker.activeWorkoutId)
        assertTrue(picker.isOpen)
        assertTrue(picker.results.isNotEmpty())
        assertTrue(app.navigation.state.value.isActiveWorkoutPresented)
        assertEquals(workoutId, app.activeWorkout.state.value.workout?.workoutId)

        app.exercisePicker.dismiss()

        assertFalse(app.exercisePicker.state.value.isOpen)
        assertTrue(app.navigation.state.value.isActiveWorkoutPresented)
        assertEquals(workoutId, app.workoutLifecycle.currentActiveWorkout()?.id)
    }

    private fun FoundationHarness.repeatLifecycle() =
        WorkoutLifecycleUseCases(store, store, store, exerciseCatalog = store, loggingConfigurations = store)

    private suspend fun FoundationHarness.completedWorkout(
        name: String,
        start: Long,
        vararg additionalExercises: String
    ): CompletedWorkout {
        val workout = lifecycle.startEmpty(instant(start)).successValue()
        for (exerciseName in listOf(name) + additionalExercises) {
            val definition = exerciseCatalog.createCustomExercise(exerciseName, isBodyweight = false).successValue()
            val exercise = setLogging.addExercise(workout.id, definition.snapshotReference()).successValue()
            setLogging.confirmSet(
                workout.id, exercise.id, SetKind.WEIGHTED,
                reps = 5, weight = WeightKg(100.0), position = 0, loggedAt = instant(start + 100)
            ).successValue()
        }
        return routines.finishWorkout(workout.id, instant(start + 200)).successValue().workout
    }
}
