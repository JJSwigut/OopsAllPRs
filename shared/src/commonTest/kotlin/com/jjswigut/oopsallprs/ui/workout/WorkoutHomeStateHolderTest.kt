package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import com.jjswigut.oopsallprs.testing.workoutWithLoggedWeightedSet
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WorkoutHomeStateHolderTest {
    @Test
    fun startEmptyCreatesResumableActiveSession() = runTest {
        val harness = FoundationHarness()
        val holder = WorkoutHomeStateHolder(harness.lifecycle)

        val workout = holder.startEmpty().successValue()

        assertEquals(workout.id, holder.state.value.activeSession?.activeWorkoutId)
        assertNotNull(harness.lifecycle.restoreActiveSession(instant(2_000)))
    }

    @Test
    fun hydrateSurfacesExistingActiveSession() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val holder = WorkoutHomeStateHolder(harness.lifecycle)

        holder.hydrate()

        assertEquals(workout.id, holder.state.value.activeSession?.activeWorkoutId)
    }

    @Test
    fun discardActiveClearsResumableSession() = runTest {
        val harness = FoundationHarness()
        harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val holder = WorkoutHomeStateHolder(harness.lifecycle)
        holder.hydrate()

        holder.discardActive().successValue()

        assertNull(holder.state.value.activeSession)
        assertNull(harness.lifecycle.restoreActiveSession(instant(2_000))?.activeWorkoutId)
    }

    @Test
    fun hydrateIgnoresRouteOnlySessionAfterWorkoutFinishes() = runTest {
        val harness = FoundationHarness()
        val workoutId = harness.workoutWithLoggedWeightedSet()
        harness.routines.finishWorkout(workoutId, instant(2_000)).successValue().workout
        harness.lifecycle.saveLastOpenedRoute("history", instant(2_200)).successValue()
        val holder = WorkoutHomeStateHolder(harness.lifecycle)

        holder.hydrate()

        assertNull(holder.state.value.activeSession)
    }

    @Test
    fun hydrateSummarizesRecentExercisesAndLoggedSetCounts() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val bench = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val pullUp = harness.setLogging.addExercise(workout.id, harness.bodyweightReference, instant(1_200)).successValue()
        harness.setLogging.confirmSet(workout.id, bench.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, instant(1_300)).successValue()
        harness.setLogging.confirmSet(workout.id, bench.id, SetKind.WEIGHTED, 5, WeightKg(105.0), 1, instant(1_400)).successValue()
        harness.setLogging.confirmSet(workout.id, pullUp.id, SetKind.BODYWEIGHT, 8, null, 0, instant(1_500)).successValue()
        harness.routines.finishWorkout(workout.id, instant(2_000)).successValue()
        val holder = WorkoutHomeStateHolder(harness.lifecycle)

        holder.hydrate()

        val summary = assertNotNull(holder.state.value.latestCompletedWorkout)
        assertEquals(
            listOf(RecentWorkoutExercise("Bench Press", 2), RecentWorkoutExercise("Pull-Up", 1)),
            summary.exercises
        )
        assertEquals(3, summary.loggedSetCount)
    }
}
