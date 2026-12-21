package com.jjswigut.oopsallprs.data.repository

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.jjswigut.oopsallprs.db.WorkoutDatabase
import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.ExerciseReference
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.usecase.SetLoggingUseCases
import com.jjswigut.oopsallprs.domain.usecase.WorkoutLifecycleUseCases
import com.jjswigut.oopsallprs.ui.workout.ActiveWorkoutStateHolder
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Clock
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SqlTimedRecoveryRoundTripTest {
    @Test
    fun timedRecoverySurvivesSqlReopenAndEncodedBackup() = runTest {
        val file = Files.createTempFile("timed-recovery-", ".sqlite")
        val url = "jdbc:sqlite:$file"
        try {
            val now = Clock.System.now()
            val driver = JdbcSqliteDriver(url)
            driver.execute(null, "PRAGMA foreign_keys = ON", 0).value
            val harness = SqlFoundationStoreTestHarness(driver)
            val source = harness.repositories()
            val bench = source.exerciseCatalog.createCustomExercise("Bench Press", false, now).successValue()
            val plank = source.exerciseCatalog.createCustomExercise(
                "Plank", true, now, ExerciseLoggingMode.TIMED
            ).successValue()
            val benchReference = ExerciseReference(bench.id, bench.displayName, false)
            val plankReference = ExerciseReference(plank.id, plank.displayName, true, ExerciseLoggingMode.TIMED)
            val workout = source.lifecycle.startEmpty(now).successValue()
            val lift = source.setLogging.addExercise(workout.id, benchReference, now).successValue()
            val logged = source.setLogging.confirmSet(
                workout.id, lift.id, SetKind.WEIGHTED, 5, WeightKg(100.0), 0, now
            ).successValue()
            source.lifecycle.startRestTimer(workout.id, logged.id, 120, now).successValue()
            val holder = ActiveWorkoutStateHolder(source.setLogging, source.lifecycle, source.store)
            holder.hydrate(workout.id, now = now)
            holder.updateDraftReps(lift.id, 8)
            val timedId = holder.addActiveRecovery(plankReference, now).successValue()
            holder.updateDraftTimerTarget(timedId, 60_000)
            val deadline = assertNotNull(holder.state.value.workout?.activeRest?.endsAt)
            // Saving the aggregate must preserve independently persisted UX and drafts.
            source.store.saveActiveWorkout(requireNotNull(source.workouts.activeWorkout(workout.id))).successValue()
            driver.close()

            val reopenedDriver = JdbcSqliteDriver(url)
            try {
                reopenedDriver.execute(null, "PRAGMA foreign_keys = ON", 0).value
                val reopened = reopen(WorkoutDatabase(reopenedDriver))
                val coldHolder = ActiveWorkoutStateHolder(reopened.setLogging, reopened.lifecycle, reopened.store)
                coldHolder.hydrate(workout.id, now = now)
                assertRecovery(coldHolder, timedId, lift.id, deadline)

                val sourceBackup = SqlBackupRepository(reopened.database, reopened.store)
                val encoded = sourceBackup.encodePackage(sourceBackup.createPackage().successValue()).successValue()
                val decoded = sourceBackup.decodePackage(encoded).successValue()
                val destinationHarness = SqlFoundationStoreTestHarness()
                val destination = destinationHarness.repositories()
                SqlBackupRepository(destinationHarness.database, destination.store).restore(decoded).successValue()
                val restored = destinationHarness.repositories()
                val restoredHolder = ActiveWorkoutStateHolder(restored.setLogging, restored.lifecycle, restored.store)
                restoredHolder.hydrate(workout.id, now = now)
                assertRecovery(restoredHolder, timedId, lift.id, deadline)
                restoredHolder.updateDraftDuration(timedId, 45_000)
                val interval = restoredHolder.confirmFocusedDraft().successValue()
                assertEquals(45_000L, interval.durationMs)
                val view = assertNotNull(restoredHolder.state.value.workout)
                assertNull(view.activeRecovery)
                assertEquals(lift.id, view.focus?.exerciseInstanceId)
                assertEquals(deadline, view.activeRest?.endsAt)
                assertEquals(8, view.exerciseBlocks.first { it.exerciseInstanceId == lift.id }.draft.reps)
                val saved = requireNotNull(restored.workouts.activeWorkout(workout.id))
                assertEquals(1, saved.exercises.first { it.id == timedId }.sets.count { it.isLogged })
                assertEquals(1, saved.exercises.first { it.id == lift.id }.sets.count { it.isLogged })
                destinationHarness.driver.close()
            } finally {
                reopenedDriver.close()
            }
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun assertRecovery(
        holder: ActiveWorkoutStateHolder,
        timedId: com.jjswigut.oopsallprs.domain.model.FoundationId,
        liftId: com.jjswigut.oopsallprs.domain.model.FoundationId,
        deadline: kotlinx.datetime.Instant
    ) {
        val view = assertNotNull(holder.state.value.workout)
        assertEquals(timedId, view.activeRecovery?.exerciseInstanceId)
        assertEquals(liftId, view.activeRecovery?.originExerciseInstanceId)
        assertEquals(deadline, view.activeRest?.endsAt)
        assertEquals(60_000L, view.exerciseBlocks.first { it.exerciseInstanceId == timedId }.draft.timerTargetMs)
    }

    private class Reopened(val database: WorkoutDatabase) {
        val store = SqlFoundationStore(database)
        val workouts = SqlWorkoutRepository(store)
        val lifecycle = WorkoutLifecycleUseCases(
            workouts, workouts, SqlRoutineRepository(store), workouts, preferences = store
        )
        val setLogging = SetLoggingUseCases(workouts, SqlSetLedgerRepository(store), store)
    }

    private fun reopen(database: WorkoutDatabase) = Reopened(database)
}
