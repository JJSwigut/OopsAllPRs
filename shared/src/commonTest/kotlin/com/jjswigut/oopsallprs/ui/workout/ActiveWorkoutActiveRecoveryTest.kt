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
        assertEquals(listOf(lift.id), restored.state.value.workout?.exerciseBlocks?.map { it.exerciseInstanceId })
    }

    @Test
    fun openingBikeRideCountsFromTheStartOfTheInterval() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(Instant.fromEpochMilliseconds(1_000)).successValue()
        val bike = harness.setLogging.addExercise(workout.id, harness.timedReference).successValue()
        harness.setLogging.confirmSet(
            workout.id, bike.id, SetKind.TIMED, null, null, 0,
            loggedAt = Instant.fromEpochMilliseconds(311_000), durationMs = 300_000
        ).successValue()
        val saved = assertNotNull(harness.lifecycle.activeWorkout(workout.id))
        assertEquals(11_000L, saved.effectiveStartedAt(true).toEpochMilliseconds())
        assertEquals(workout.startedAt, saved.effectiveStartedAt(false))
    }

    @Test
    fun twoRecoveryIntervalsReuseOneActivityAndAnExpiredRestStaysExpired() = runTest {
        val harness = FoundationHarness()
        val now = Clock.System.now()
        val workout = harness.lifecycle.startEmpty(now).successValue()
        val lift = harness.setLogging.addExercise(workout.id, harness.weightedReference, now).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        holder.hydrate(workout.id, now = now)
        holder.updateDraftWeight(lift.id, WeightKg(50.0))
        holder.confirmDraft(lift.id).successValue()
        val first = holder.addActiveRecovery(harness.timedReference).successValue()
        holder.updateDraftTimerTarget(first, 120_000)
        assertEquals(120_000L, holder.confirmFocusedDraft().successValue().durationMs)
        holder.confirmDraft(lift.id).successValue()
        val second = holder.addActiveRecovery(harness.timedReference).successValue()
        assertEquals(first, second)
        holder.updateDraftTimerTarget(second, 120_000)
        holder.toggleDraftTimer(second, now)
        holder.toggleDraftTimer(second, Instant.fromEpochMilliseconds(now.toEpochMilliseconds() + 45_000))
        holder.refreshTimers(Instant.fromEpochMilliseconds(now.toEpochMilliseconds() + 300_000))
        assertEquals(45_000L, holder.confirmFocusedDraft().successValue().durationMs)
        val view = assertNotNull(holder.state.value.workout)
        assertNull(view.activeRest)
        assertEquals(lift.id, view.focus?.exerciseInstanceId)
        assertEquals(2, view.exerciseBlocks.size)
        assertEquals(listOf(120_000L, 45_000L), view.exerciseBlocks.single { it.exerciseInstanceId == first }.loggedRows.mapNotNull { it.durationMs })
    }
}
