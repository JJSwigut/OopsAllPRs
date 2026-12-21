package com.jjswigut.oopsallprs.ui.ai

import com.jjswigut.oopsallprs.domain.model.*
import com.jjswigut.oopsallprs.testing.*
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class AiWorkoutExchangeTest {
    private val answer = """{"version":1,"name":"Push day","unit":"lb","exercises":[{"catalogId":"bench press","restSeconds":90,"sets":[{"reps":5,"weight":135}]}]}"""

    @Test
    fun previewIsReversibleAndOnlyApprovedTargetsReachTheWorkout() = runTest {
        val h = FoundationHarness()
        h.seedExerciseCatalog()
        val exchange = AiWorkoutExchange(h.store, h.store, h.store)
        val app = testAppState(store = h.store)
        val prompt = exchange.prepare()
        assertTrue(prompt.contains("\"id\":\"bench press\""))
        assertFailsWith<IllegalArgumentException> { exchange.review(answer.replace("bench press", "unknown")) }
        app.routines.reviewAiWorkout(exchange.review(answer))
        app.routines.cancelEditor()
        assertTrue(h.routines.listRoutines().isEmpty())
        assertNull(h.lifecycle.currentActiveWorkout())
        app.routines.reviewAiWorkout(exchange.review(answer))
        val exercise = app.routines.state.value.editorDraft!!.exercises.single()
        app.routines.updateEditorSetWeight(exercise.draftId, exercise.plannedSets.single().draftId, null)
        app.saveAndStartAiWorkout()
        assertTrue(h.routines.listRoutines().isEmpty())
        assertNotNull(app.routines.state.value.editorDraft?.errorMessage)
        app.routines.updateEditorSetWeight(exercise.draftId, exercise.plannedSets.single().draftId, exercise.plannedSets.single().targetWeight)
        app.routines.updateEditorName("My push workout")
        app.routines.updateEditorSetReps(exercise.draftId, exercise.plannedSets.single().draftId, 6)
        app.saveAndStartAiWorkout()
        app.saveAndStartAiWorkout()
        assertEquals("My push workout", h.routines.listRoutines().single().name)
        val active = assertNotNull(h.lifecycle.currentActiveWorkout()).exercises.single()
        assertEquals(90, active.rest.durationSeconds)
        val set = active.sets.single()
        assertEquals(6, set.reps)
        assertEquals(135.0, set.weight!!.displayValue(WeightUnit.POUNDS), 0.001)
        assertFalse(set.isLogged)
        assertTrue(app.navigation.state.value.isActiveWorkoutPresented)
        assertTrue(h.store.completedWorkouts().isEmpty())
    }

    @Test
    fun returnedThreeExercisePlanResolvesOnDifferentInstallations() = runTest {
        // Response from a model given only a synthetic prompt, with no access to app code.
        val response = """{"version":1,"name":"Upper Body and Core","unit":"lb","exercises":[{"catalogId":"bench press","restSeconds":120,"sets":[{"reps":8,"weight":115},{"reps":8,"weight":115},{"reps":8,"weight":115}]},{"catalogId":"pull-up","restSeconds":120,"sets":[{"reps":5},{"reps":5},{"reps":5}]},{"catalogId":"plank","restSeconds":60,"sets":[{"seconds":30},{"seconds":30}]}]}"""
        val first = FoundationHarness()
        val second = FoundationHarness()
        first.seedExerciseCatalog()
        second.seedExerciseCatalog()
        val a = AiWorkoutCodec.parse(response, first.store.all())
        val b = AiWorkoutCodec.parse(response, second.store.all())
        assertNotEquals(a.exercises.first().exerciseCatalogId, b.exercises.first().exerciseCatalogId)
        assertEquals(listOf("Bench Press", "Pull-Up", "Plank"), b.exercises.map { it.displayName })
        assertEquals(listOf(3, 3, 2), b.exercises.map { it.plannedSets.size })
        assertEquals(30_000L, b.exercises.last().plannedSets.first().targetDurationMs)
    }

    @Test
    fun exhaustedTrialCannotStartAnImportedWorkout() = runTest {
        val h = FoundationHarness()
        h.seedExerciseCatalog()
        h.store.setFullAccessForTest(FullAccessState(completedFreeWorkouts = FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT)).successValue()
        val app = testAppState(store = h.store)
        app.routines.reviewAiWorkout(AiWorkoutExchange(h.store, h.store, h.store).review(answer))
        app.saveAndStartAiWorkout()
        assertNull(h.lifecycle.currentActiveWorkout())
        assertTrue(app.workoutHome.state.value.isFullAccessPaywallVisible)
        assertEquals(FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT, h.store.loadFullAccess().completedFreeWorkouts)
    }

    @Test
    fun includesOnlyRecentHistoryAndSerializesTheChosenUnit() = runTest {
        val h = FoundationHarness()
        h.seedExerciseCatalog()
        val completed = h.routines.finishWorkout(h.workoutWithLoggedWeightedSet(), instant(2000)).successValue().workout
        val bench = h.store.all().first { it.displayName == "Bench Press" }.copy(id = h.weightedReference.exerciseCatalogId)
        val day = 86_400_000L
        fun export(age: Long) = AiWorkoutCodec.export(listOf(completed), listOf(bench), WeightUnit.POUNDS, instant(2000 + age))
        val recent = export(90 * day)
        assertTrue(recent.contains("\"weight\":220.462"))
        assertTrue(recent.contains("\"unit\":\"lb\""))
        assertFalse(recent.contains(completed.id.value))
        assertTrue(export(90 * day + 1).contains("\"workouts\":[]"))
        assertTrue(export(-1).contains("\"workouts\":[]"))
    }
}
