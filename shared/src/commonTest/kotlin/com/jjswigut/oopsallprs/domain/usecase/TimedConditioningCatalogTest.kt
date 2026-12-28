package com.jjswigut.oopsallprs.domain.usecase

import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.RestConfiguration
import com.jjswigut.oopsallprs.domain.model.defaultRestConfiguration
import com.jjswigut.oopsallprs.domain.model.snapshotReference
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import com.jjswigut.oopsallprs.ui.exercise.toPickerRow
import com.jjswigut.oopsallprs.ui.routine.toRoutineExerciseDraft
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimedConditioningCatalogTest {
    private val oldCatalog = """
        Exercise Name,Muscle Group,Equipment,Movement Pattern,Exercise Type,Experience Level,Body Region
        Bench Press,Chest,Barbell,Push,Strength,Beginner,Upper
        Plank,Core,Bodyweight,Static Hold,Strength,Beginner,Core
    """.trimIndent()

    private val updatedCatalog = oldCatalog + "\n" + """

        Stationary Bike,Full Body,Bike,Cycle,Timed Conditioning,Beginner,Full Body
        Jump Rope,Full Body,Jump Rope,Jump,Timed Conditioning,Beginner,Full Body
    """.trimIndent()

    @Test
    fun refreshAddsTimedSeedsAndSearchesAliasesWithoutChangingExistingDefinitions() = runTest {
        val harness = FoundationHarness()
        harness.exerciseCatalog.ensureSeeded(oldCatalog).successValue()
        val bench = harness.exerciseCatalog.search("Bench Press").single()
        val custom = harness.exerciseCatalog.createCustomExercise("Jump Rope", false).successValue()

        harness.exerciseCatalog.ensureSeeded(updatedCatalog).successValue()
        val bike = harness.exerciseCatalog.search("cycling").single()
        assertEquals("Stationary Bike", bike.displayName)
        assertEquals(bike.id, harness.exerciseCatalog.search("bike").single().id)
        assertEquals(ExerciseLoggingMode.TIMED, bike.loggingMode)
        assertEquals(RestConfiguration.disabled(), bike.snapshotReference().defaultRestConfiguration(240))
        assertEquals(RestConfiguration.disabled(), bike.toPickerRow().toRoutineExerciseDraft(0).rest)
        assertEquals(bench, harness.exerciseCatalog.search("Bench Press").single())
        assertEquals(RestConfiguration(durationSeconds = 240), bench.snapshotReference().defaultRestConfiguration(240))
        val plank = harness.exerciseCatalog.search("Plank").single()
        assertEquals(ExerciseLoggingMode.TIMED, plank.loggingMode)
        assertTrue(plank.snapshotReference().defaultRestConfiguration().isEnabled)
        val jump = harness.exerciseCatalog.search("Jump Rope").single()
        assertEquals(custom.id, jump.id)
        assertTrue(jump.snapshotReference().defaultRestConfiguration().isEnabled)
        harness.exerciseCatalog.ensureSeeded(updatedCatalog).successValue()
        assertEquals(1, harness.exerciseCatalog.search("Stationary Bike").size)
    }

    @Test
    fun newConditioningExerciseStartsWithoutAutomaticRest() = runTest {
        val harness = FoundationHarness()
        harness.exerciseCatalog.ensureSeeded(updatedCatalog).successValue()
        val jump = harness.exerciseCatalog.search("skipping").single()
        assertEquals(ExerciseLoggingMode.TIMED, jump.loggingMode)
        val workout = harness.lifecycle.startEmpty(instant(1_000)).successValue()
        val added = harness.setLogging.addExercise(workout.id, jump.snapshotReference(), instant(1_100)).successValue()
        assertEquals(RestConfiguration.disabled(), added.rest)
    }
}
