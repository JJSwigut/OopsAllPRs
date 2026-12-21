package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ActiveWorkoutActiveRecoveryTest {
    @Test
    fun reusedTimedExerciseReturnsToLiftWithoutReplacingRestOrDrafts() = runTest {
        val harness = FoundationHarness()
        val now = Clock.System.now()
        val workout = harness.lifecycle.startEmpty(now).successValue()
        val lift = harness.setLogging.addExercise(workout.id, harness.weightedReference, now).successValue()
        val timed = harness.setLogging.addExercise(workout.id, harness.timedReference, now).successValue()
        val logged = harness.setLogging.confirmSet(
            workout.id, lift.id, SetKind.WEIGHTED,
            reps = 5, weight = WeightKg(100.0), position = 0, loggedAt = now
        ).successValue()
        harness.lifecycle.startRestTimer(workout.id, logged.id, 120, now).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        holder.hydrate(workout.id, now = now)
        holder.updateDraftReps(lift.id, 8)
        holder.updateDraftDuration(timed.id, 30_000)
        val deadline = holder.state.value.workout?.activeRest?.endsAt

        assertEquals(timed.id, holder.addActiveRecovery(harness.timedReference, now).successValue())
        assertEquals(lift.id, holder.state.value.workout?.activeRecovery?.originExerciseInstanceId)
        assertEquals(deadline, holder.state.value.workout?.activeRest?.endsAt)
        holder.updateDraftDuration(timed.id, 45_000)
        val result = holder.confirmFocusedDraft().successValue()

        assertEquals(45_000L, result.durationMs)
        val view = assertNotNull(holder.state.value.workout)
        assertNull(view.activeRecovery)
        assertEquals(lift.id, view.focus?.exerciseInstanceId)
        assertEquals(deadline, view.activeRest?.endsAt)
        assertEquals(8, view.exerciseBlocks.first { it.exerciseInstanceId == lift.id }.draft.reps)
        assertEquals(30_000L, view.exerciseBlocks.first { it.exerciseInstanceId == timed.id }.draft.durationMs)
    }

    @Test
    fun recoverySurvivesHydrationAndSkipThenCancelsToLift() = runTest {
        val harness = FoundationHarness()
        val now = Clock.System.now()
        val workout = harness.lifecycle.startEmpty(now).successValue()
        val lift = harness.setLogging.addExercise(workout.id, harness.weightedReference, now).successValue()
        val logged = harness.setLogging.confirmSet(
            workout.id, lift.id, SetKind.WEIGHTED,
            reps = 5, weight = WeightKg(100.0), position = 0, loggedAt = now
        ).successValue()
        harness.lifecycle.startRestTimer(workout.id, logged.id, 120, now).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        holder.hydrate(workout.id, now = now)
        val timedId = holder.addActiveRecovery(harness.timedReference, now).successValue()
        holder.updateDraftTimerTarget(timedId, 60_000)
        holder.toggleDraftTimer(timedId, now)
        holder.toggleDraftTimer(timedId, Instant.fromEpochMilliseconds(now.toEpochMilliseconds() + 5_000))
        holder.skipActiveRest(now).successValue()

        val restored = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        restored.hydrate(workout.id, now = now)
        val view = assertNotNull(restored.state.value.workout)
        assertEquals(timedId, view.activeRecovery?.exerciseInstanceId)
        assertNull(view.activeRest)
        val draft = view.exerciseBlocks.first { it.exerciseInstanceId == timedId }.draft
        assertEquals(60_000L, draft.timerTargetMs)
        assertEquals(5_000L, draft.durationMs)
        restored.cancelActiveRecovery(now).successValue()
        assertEquals(lift.id, restored.state.value.workout?.focus?.exerciseInstanceId)
        assertNull(restored.state.value.workout?.activeRecovery)
    }
}
