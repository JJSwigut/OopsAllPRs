package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.OrderedPosition
import com.jjswigut.oopsallprs.domain.model.RoutineExercise
import com.jjswigut.oopsallprs.domain.model.RoutineSetTemplate
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActiveWorkoutMistakeRecoveryTest {
    @Test
    fun freshWeightedDraftDoesNotSuggestZeroAndCannotLogItAsARecord() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        holder.hydrate(workout.id, now = instant(1_100))
        val exerciseId = holder.addExercise(workout.id, harness.weightedReference).successValue()

        val freshDraft = holder.state.value.workout!!.exerciseBlocks.single().draft
        assertEquals(5, freshDraft.reps)
        assertNull(freshDraft.weight)

        holder.updateDraftWeight(exerciseId, WeightKg(0.0))
        val result = holder.confirmFocusedDraft()

        assertTrue(result is com.jjswigut.oopsallprs.domain.model.FoundationResult.Failure)
        assertEquals("Enter the load you lifted", holder.state.value.workout!!.exerciseBlocks.single().draft.inlineError)
        assertTrue(holder.state.value.workout!!.exerciseBlocks.single().loggedRows.isEmpty())
        assertTrue(harness.store.personalRecords().isEmpty())
    }

    @Test
    fun editDraftUpdatesLoggedRowAndLeavesLoggingDraftAvailable() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val set = harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_200)).successValue()

        holder.hydrate(workout.id, now = instant(1_300))
        holder.beginEditSet(set.id)
        holder.updateEditReps(7)
        holder.confirmEditSet(instant(1_500)).successValue()

        val block = holder.state.value.workout!!.exerciseBlocks.single()
        assertNull(holder.state.value.editDraft)
        assertEquals(7, block.loggedRows.single().reps)
        assertEquals(1, block.draft.position.value)
    }

    @Test
    fun correctingLastSetUpdatesUntouchedNextDraftButPreservesUserEdits() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val set = harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_200)).successValue()
        holder.hydrate(workout.id, now = instant(1_300))
        holder.beginEditSet(set.id)
        holder.updateEditWeight(WeightKg(120.0))
        holder.confirmEditSet(instant(1_500)).successValue()
        assertEquals(WeightKg(120.0), holder.state.value.workout!!.exerciseBlocks.single().draft.weight)

        holder.updateDraftWeight(exercise.id, WeightKg(95.0))
        holder.beginEditSet(set.id)
        holder.updateEditWeight(WeightKg(130.0))
        holder.confirmEditSet(instant(1_700)).successValue()
        assertEquals(WeightKg(95.0), holder.state.value.workout!!.exerciseBlocks.single().draft.weight)
    }

    @Test
    fun correctingEarlierIdenticalSetDoesNotChangeNextDraft() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val first = harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_200)).successValue()
        harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 1, instant(1_300)).successValue()
        holder.hydrate(workout.id, now = instant(1_400))
        holder.beginEditSet(first.id)
        holder.updateEditWeight(WeightKg(120.0))

        holder.confirmEditSet(instant(1_500)).successValue()

        assertEquals(WeightKg(100.0), holder.state.value.workout!!.exerciseBlocks.single().draft.weight)
    }

    @Test
    fun correctingSetPreservesPlannedNextSetTarget() = runTest {
        val harness = FoundationHarness()
        val routine = harness.routines.saveRoutine(
            routineId = null,
            name = "Planned bench",
            exercises = listOf(
                RoutineExercise(
                    id = FoundationId("routine-bench"),
                    routineId = FoundationId("routine-draft"),
                    exerciseCatalogId = harness.weightedReference.exerciseCatalogId,
                    displayNameSnapshot = "Bench Press",
                    position = OrderedPosition(0),
                    plannedSets = listOf(100.0, 90.0).mapIndexed { index, target ->
                        RoutineSetTemplate(
                            id = FoundationId("routine-bench-$index"),
                            routineExerciseId = FoundationId("routine-bench"),
                            position = OrderedPosition(index),
                            targetWeight = WeightKg(target),
                            targetReps = 5,
                            setKind = SetKind.WEIGHTED
                        )
                    }
                )
            ),
            now = instant(1_000)
        ).successValue()
        val workout = harness.lifecycle.startFromRoutine(routine.id, instant(1_100)).successValue()
        val exercise = workout.exercises.single()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        holder.hydrate(workout.id, now = instant(1_200))
        holder.updateDraftWeight(exercise.id, WeightKg(100.0))
        val first = holder.confirmDraft(exercise.id).successValue()
        holder.beginEditSet(first.id)
        holder.updateEditWeight(WeightKg(120.0))

        holder.confirmEditSet(instant(1_300)).successValue()

        assertEquals(WeightKg(90.0), holder.state.value.workout!!.exerciseBlocks.single().draft.weight)
    }

    @Test
    fun correctingSetPreservesInvalidTypedNextDraft() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val set = harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_200)).successValue()
        holder.hydrate(workout.id, now = instant(1_300))
        holder.updateDraftWeightInput(exercise.id, MeasureInputUpdate("bad", null, "Enter a valid weight"))
        holder.beginEditSet(set.id)
        holder.updateEditWeight(WeightKg(120.0))

        holder.confirmEditSet(instant(1_500)).successValue()

        val draft = holder.state.value.workout!!.exerciseBlocks.single().draft
        assertNull(draft.weight)
        assertEquals("bad", draft.weightInput)
        assertEquals("Enter a valid weight", draft.inputError)
    }

    @Test
    fun undoLastSetRefreshesUndoAvailability() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        harness.setLogging.confirmSet(workout.id, exercise.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_200))

        holder.hydrate(workout.id, now = instant(1_300))
        assertTrue(holder.state.value.canUndoLastSet)
        holder.undoLastLoggedSet(instant(1_500)).successValue()

        assertFalse(holder.state.value.canUndoLastSet)
        assertTrue(holder.state.value.workout!!.exerciseBlocks.single().loggedRows.isEmpty())
    }

    @Test
    fun discardConfirmationClearsActiveWorkoutState() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()

        holder.hydrate(workout.id, now = instant(1_100))
        holder.requestDiscard()
        holder.confirmDiscard(instant(1_500)).successValue()

        assertNull(holder.state.value.workout)
        assertNull(harness.store.activeWorkout(workout.id))
    }

    @Test
    fun finishRequestRequiresALoggedSet() = runTest {
        val harness = FoundationHarness()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()

        holder.hydrate(workout.id, now = instant(1_100))
        holder.requestFinish()

        assertFalse(holder.state.value.isFinishConfirmationVisible)
        assertFalse(holder.state.value.isDiscardConfirmationVisible)
        assertEquals("Log at least one set before finishing, or discard this workout.", holder.state.value.errorMessage)
        assertEquals(workout.id, holder.state.value.workout?.workoutId)
        assertEquals(workout.id, harness.store.activeWorkout(workout.id)?.id)
    }
}
