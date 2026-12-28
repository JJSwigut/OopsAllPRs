package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.model.ExerciseSet
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.LoggingConfigurationId
import com.jjswigut.oopsallprs.domain.model.OrderedPosition
import com.jjswigut.oopsallprs.domain.model.RestConfiguration
import com.jjswigut.oopsallprs.domain.model.RoutineExercise
import com.jjswigut.oopsallprs.domain.model.RoutineSetTemplate
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.usecase.WorkoutLifecycleUseCases
import com.jjswigut.oopsallprs.platform.RestAlertScheduler
import com.jjswigut.oopsallprs.platform.RestAlertScheduleResult
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ActiveWorkoutStateHolderTest {
    @Test
    fun firstSetTimerStaysPendingDuringSetupThenAdvancesAfterLogging() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(
            workout.id,
            harness.weightedReference,
            instant(2_000)
        ).successValue()
        val holder = ActiveWorkoutStateHolder(
            harness.setLogging,
            harness.lifecycle,
            preferences = harness.store
        )

        holder.hydrate(workout.id, now = instant(5_000))
        holder.refreshTimers(now = instant(7_000))

        assertFalse(holder.state.value.workout?.isTimerStarted ?: true)
        assertEquals(0L, holder.state.value.workout?.elapsedMillis)

        harness.setLogging.confirmSet(
            workout.id,
            exercise.id,
            SetKind.WEIGHTED,
            reps = 5,
            weight = com.jjswigut.oopsallprs.domain.model.WeightKg(100.0),
            position = 0,
            loggedAt = instant(8_000)
        ).successValue()
        holder.hydrate(workout.id, now = instant(10_000))
        holder.refreshTimers(now = instant(12_000))

        assertTrue(holder.state.value.workout?.isTimerStarted == true)
        assertEquals(4_000L, holder.state.value.workout?.elapsedMillis)
    }

    @Test
    fun elapsedTimerUsesEffectiveStartForBothPreferenceModes() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(
            workout.id,
            harness.weightedReference,
            instant(2_000)
        ).successValue()
        harness.setLogging.confirmSet(
            workout.id,
            exercise.id,
            SetKind.WEIGHTED,
            reps = 5,
            weight = com.jjswigut.oopsallprs.domain.model.WeightKg(100.0),
            position = 0,
            loggedAt = instant(3_000)
        ).successValue()
        val firstSetHolder = ActiveWorkoutStateHolder(
            harness.setLogging,
            harness.lifecycle,
            preferences = harness.store
        )

        firstSetHolder.hydrate(workout.id, now = instant(5_000))

        assertEquals(instant(3_000), firstSetHolder.state.value.workout?.startedAt)
        assertEquals(2_000L, firstSetHolder.state.value.workout?.elapsedMillis)

        harness.store.setStartWorkoutTimerWithFirstSet(false).successValue()
        val creationTimeHolder = ActiveWorkoutStateHolder(
            harness.setLogging,
            harness.lifecycle,
            preferences = harness.store
        )
        creationTimeHolder.hydrate(workout.id, now = instant(5_000))

        assertEquals(instant(1_000), creationTimeHolder.state.value.workout?.startedAt)
        assertEquals(4_000L, creationTimeHolder.state.value.workout?.elapsedMillis)
    }

    @Test
    fun hydrateCreatesDefaultDraftForExercise() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)

        holder.hydrate(workout.id)

        val block = holder.state.value.workout?.exerciseBlocks?.single()
        assertEquals(exercise.id, block?.exerciseInstanceId)
        assertEquals(5, block?.draft?.reps)
        assertNull(block?.draft?.weight)
    }

    @Test
    fun focusedCloseShowsExerciseOverviewWithoutChangingWorkoutOrDraft() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(
            workout.id,
            harness.weightedReference,
            instant(1_100)
        ).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        holder.hydrate(workout.id, now = instant(1_200))
        holder.updateDraftReps(exercise.id, 8)

        holder.showExerciseOverview()

        assertTrue(holder.state.value.isExerciseOverviewVisible)
        assertEquals(workout.id, holder.state.value.workout?.workoutId)
        assertEquals(8, holder.state.value.workout?.exerciseBlocks?.single()?.draft?.reps)
        assertEquals(workout.id, harness.store.activeWorkout(workout.id)?.id)

        holder.setFocus(exercise.id, instant(1_300))

        assertFalse(holder.state.value.isExerciseOverviewVisible)
        assertEquals(8, holder.state.value.workout?.exerciseBlocks?.single()?.draft?.reps)
    }

    @Test
    fun oneTapConfirmMovesDraftToLoggedHistory() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)
        holder.hydrate(workout.id)
        holder.updateDraftReps(exercise.id, 8)
        holder.updateDraftWeight(exercise.id, com.jjswigut.oopsallprs.domain.model.WeightKg(100.0))

        holder.confirmDraft(exercise.id).successValue()

        val block = holder.state.value.workout?.exerciseBlocks?.single()
        assertEquals(1, block?.loggedRows?.size)
        assertEquals(8, block?.loggedRows?.single()?.reps)
        assertEquals(1, block?.draft?.position?.value)
    }

    @Test
    fun confirmingNonFirstExerciseKeepsFocusOnNextDraftForSameExercise() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val first = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val second = harness.setLogging.addExercise(workout.id, harness.bodyweightReference, instant(1_200)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)
        holder.hydrate(workout.id)
        holder.setFocus(second.id, instant(1_300))

        holder.confirmDraft(second.id).successValue()

        val view = holder.state.value.workout
        assertEquals(listOf(first.id, second.id), view?.exerciseBlocks?.map { it.exerciseInstanceId })
        assertEquals(second.id, view?.focus?.exerciseInstanceId)
        assertEquals(1, view?.exerciseBlocks?.first { it.exerciseInstanceId == second.id }?.draft?.position?.value)
    }

    @Test
    fun circuitLoggingAdvancesInOrderAndOnlyRestsBetweenRounds() = runTest {
        val harness = FoundationHarness()
        val restAlerts = CountingRestAlerts()
        val lifecycle = WorkoutLifecycleUseCases(
            workouts = harness.store,
            sessions = harness.store,
            routines = harness.store,
            activeUx = harness.store,
            preferences = harness.store,
            notifications = restAlerts,
            previousDefaults = harness.previousDefaults
        )
        val groupId = FoundationId("routine-group-circuit")
        val routine = harness.routines.saveRoutine(
            routineId = null,
            name = "Bodyweight circuit",
            exercises = listOf(
                circuitExercise("routine-exercise-squat", "Squat", "exercise-squat", groupId, 0),
                circuitExercise("routine-exercise-pushup", "Pushup", "exercise-pushup", groupId, 1),
                circuitExercise("routine-exercise-lunge", "Lunge", "exercise-lunge", groupId, 2)
            ),
            now = instant(1_000)
        ).successValue()
        val active = harness.lifecycle.startFromRoutine(routine.id, instant(2_000)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, lifecycle)
        holder.hydrate(active.id, now = instant(2_100))

        assertEquals("Bodyweight circuit", holder.state.value.workout?.routineName)
        val blocks = holder.state.value.workout!!.exerciseBlocks
        val squat = blocks[0].exerciseInstanceId
        val pushup = blocks[1].exerciseInstanceId
        val lunge = blocks[2].exerciseInstanceId

        holder.confirmDraft(squat).successValue()
        assertEquals(pushup, holder.state.value.workout?.focus?.exerciseInstanceId)
        assertEquals(0, holder.state.value.workout?.exerciseBlocks?.first { it.exerciseInstanceId == pushup }?.draft?.position?.value)
        assertNull(holder.state.value.workout?.activeRest)
        assertEquals(0, restAlerts.scheduleCount)

        holder.confirmDraft(pushup).successValue()
        assertEquals(lunge, holder.state.value.workout?.focus?.exerciseInstanceId)
        assertNull(holder.state.value.workout?.activeRest)
        assertEquals(0, restAlerts.scheduleCount)

        val roundOneFinal = holder.confirmDraft(lunge).successValue()
        assertEquals(squat, holder.state.value.workout?.focus?.exerciseInstanceId)
        assertEquals(1, holder.state.value.workout?.exerciseBlocks?.first { it.exerciseInstanceId == squat }?.draft?.position?.value)
        assertEquals(roundOneFinal.id, holder.state.value.workout?.activeRest?.originSetId)
        assertEquals(1, restAlerts.scheduleCount)

        holder.confirmDraft(squat).successValue()
        assertEquals(pushup, holder.state.value.workout?.focus?.exerciseInstanceId)
        assertNull(holder.state.value.workout?.activeRest)

        holder.confirmDraft(pushup).successValue()
        assertEquals(lunge, holder.state.value.workout?.focus?.exerciseInstanceId)
        assertNull(holder.state.value.workout?.activeRest)

        holder.confirmDraft(lunge).successValue()

        val completed = assertNotNull(holder.state.value.workout)
        assertNull(completed.activeRest)
        assertTrue(holder.state.value.isExerciseOverviewVisible)
        assertEquals(lunge, completed.focus?.exerciseInstanceId)
        assertTrue(completed.exerciseBlocks.all { it.circuitProgress?.isComplete == true })
        assertTrue(completed.exerciseBlocks.all { it.circuitProgress?.round == 2 })
        assertEquals(1, restAlerts.scheduleCount)

        val recovered = ActiveWorkoutStateHolder(harness.setLogging, lifecycle, harness.store)
        recovered.hydrate(active.id, now = instant(3_000))

        val recoveredView = assertNotNull(recovered.state.value.workout)
        assertTrue(recovered.state.value.isExerciseOverviewVisible)
        assertNull(recoveredView.activeRest)
        assertTrue(recoveredView.exerciseBlocks.all { it.circuitProgress?.isComplete == true })
        assertTrue(recoveredView.exerciseBlocks.all { it.circuitProgress?.round == 2 })
    }

    @Test
    fun completedCircuitAdvancesToNextWorkoutBlock() = runTest {
        val harness = FoundationHarness()
        val groupId = FoundationId("routine-group-circuit-next-block")
        val routine = harness.routines.saveRoutine(
            routineId = null,
            name = "Circuit then standalone",
            exercises = listOf(
                circuitExercise("routine-exercise-squat-next", "Squat", "exercise-squat", groupId, 0),
                circuitExercise("routine-exercise-pushup-next", "Pushup", "exercise-pushup", groupId, 1),
                RoutineExercise(
                    id = FoundationId("routine-exercise-plank-next"),
                    routineId = FoundationId("routine-draft"),
                    exerciseCatalogId = FoundationId("exercise-plank"),
                    displayNameSnapshot = "Plank",
                    position = OrderedPosition(2),
                    plannedSets = listOf(
                        RoutineSetTemplate(
                            id = FoundationId("set-routine-exercise-plank-next"),
                            routineExerciseId = FoundationId("routine-exercise-plank-next"),
                            position = OrderedPosition(0),
                            targetWeight = null,
                            targetReps = 10,
                            setKind = SetKind.BODYWEIGHT
                        )
                    )
                )
            ),
            now = instant(1_000)
        ).successValue()
        val active = harness.lifecycle.startFromRoutine(routine.id, instant(2_000)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)
        holder.hydrate(active.id, now = instant(2_100))
        val blocks = assertNotNull(holder.state.value.workout).exerciseBlocks
        val first = blocks[0].exerciseInstanceId
        val second = blocks[1].exerciseInstanceId
        val standalone = blocks[2].exerciseInstanceId

        holder.confirmDraft(first).successValue()
        holder.confirmDraft(second).successValue()
        holder.confirmDraft(first).successValue()
        holder.confirmDraft(second).successValue()

        val completed = assertNotNull(holder.state.value.workout)
        assertEquals(standalone, completed.focus?.exerciseInstanceId)
        assertFalse(holder.state.value.isExerciseOverviewVisible)
        assertNull(completed.activeRest)
        assertEquals(0, completed.exerciseBlocks.single { it.exerciseInstanceId == standalone }.draft.position.value)

        val recovered = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)
        recovered.hydrate(active.id, now = instant(3_000))

        val recoveredView = assertNotNull(recovered.state.value.workout)
        assertEquals(standalone, recoveredView.focus?.exerciseInstanceId)
        assertFalse(recovered.state.value.isExerciseOverviewVisible)
        assertNull(recoveredView.activeRest)
    }

    @Test
    fun canCreateCircuitOnTheFlyFromActiveWorkout() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val first = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val second = harness.setLogging.addExercise(workout.id, harness.bodyweightReference, instant(1_200)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)
        holder.hydrate(workout.id, now = instant(1_300))

        holder.groupExercisesAsCircuit(listOf(first.id, second.id)).successValue()

        val grouped = holder.state.value.workout!!.exerciseBlocks
        assertEquals(listOf("Circuit", "Circuit"), grouped.map { it.groupLabel })
        assertEquals(listOf(3, 3), grouped.map { it.groupRounds })

        holder.updateDraftWeight(first.id, com.jjswigut.oopsallprs.domain.model.WeightKg(100.0))
        holder.confirmDraft(first.id).successValue()

        assertEquals(second.id, holder.state.value.workout?.focus?.exerciseInstanceId)
    }

    @Test
    fun groupedExerciseBlocksCollapseForDisplay() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val first = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val second = harness.setLogging.addExercise(workout.id, harness.bodyweightReference, instant(1_200)).successValue()
        val third = harness.setLogging.addExercise(workout.id, harness.timedReference, instant(1_300)).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle)
        holder.hydrate(workout.id, now = instant(1_400))

        holder.groupExercisesAsCircuit(listOf(first.id, second.id)).successValue()

        val displayGroups = holder.state.value.workout!!.exerciseBlockGroups()
        assertEquals(2, displayGroups.size)
        assertEquals(listOf(first.id, second.id), displayGroups[0].blocks.map { it.exerciseInstanceId })
        assertEquals(true, displayGroups[0].isGrouped)
        assertEquals(third.id, displayGroups[1].blocks.single().exerciseInstanceId)
        assertEquals(false, displayGroups[1].isGrouped)
    }

    @Test
    fun missingHistoricalConfigurationIsUnavailableInsteadOfUsingCurrentConfiguration() = runTest {
        val harness = FoundationHarness()
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val exercise = harness.setLogging.addExercise(workout.id, harness.weightedReference, instant(1_100)).successValue()
        val historicalSet = ExerciseSet(
            id = FoundationId("historical-set-missing-config"),
            exerciseInstanceId = exercise.id,
            position = OrderedPosition(0),
            setKind = SetKind.WEIGHTED,
            weight = com.jjswigut.oopsallprs.domain.model.WeightKg(100.0),
            reps = 5,
            loggedAt = instant(1_200),
            createdAt = instant(1_150),
            updatedAt = instant(1_200),
            captureConfigurationId = LoggingConfigurationId("missing-historical-configuration")
        )
        harness.store.saveActiveWorkout(
            harness.store.activeWorkout(workout.id)!!.copy(
                exercises = listOf(exercise.copy(sets = listOf(historicalSet)))
            )
        ).successValue()
        val holder = ActiveWorkoutStateHolder(harness.setLogging, harness.lifecycle, harness.store)

        holder.hydrate(workout.id, now = instant(1_300))

        val row = holder.state.value.workout!!.exerciseBlocks.single().loggedRows.single()
        assertNull(row.loggingConfiguration)
        assertEquals(LoggingConfigurationId("missing-historical-configuration"), row.captureConfigurationId)

        holder.beginEditSet(row.setId)

        assertNull(holder.state.value.editDraft)
        assertTrue(holder.state.value.errorMessage.orEmpty().contains("unavailable", ignoreCase = true))
    }

    private fun circuitExercise(
        id: String,
        name: String,
        exerciseId: String,
        groupId: FoundationId,
        position: Int
    ): RoutineExercise =
        RoutineExercise(
            id = FoundationId(id),
            routineId = FoundationId("routine-draft"),
            exerciseCatalogId = FoundationId(exerciseId),
            displayNameSnapshot = name,
            position = OrderedPosition(position),
            groupId = groupId,
            groupPosition = OrderedPosition(0),
            groupRounds = 2,
            rest = RestConfiguration(durationSeconds = 30),
            plannedSets = listOf(
                RoutineSetTemplate(
                    id = FoundationId("set-$id"),
                    routineExerciseId = FoundationId(id),
                    position = OrderedPosition(0),
                    targetWeight = null,
                    targetReps = 10,
                    setKind = SetKind.BODYWEIGHT
                )
            )
        )

    private class CountingRestAlerts : RestAlertScheduler {
        var scheduleCount: Int = 0

        override fun schedule(
            restEndsAt: Instant,
            soundEnabled: Boolean,
            persistentSurfaceEnabled: Boolean
        ): RestAlertScheduleResult {
            scheduleCount += 1
            return RestAlertScheduleResult.SCHEDULED
        }

        override fun cancel() = Unit
    }
}
