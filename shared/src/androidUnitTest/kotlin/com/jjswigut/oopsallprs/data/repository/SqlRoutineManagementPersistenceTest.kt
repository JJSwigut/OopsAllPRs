package com.jjswigut.oopsallprs.data.repository

import com.jjswigut.oopsallprs.data.exercise.ExerciseSeedIngestion
import com.jjswigut.oopsallprs.domain.model.BackupLinkedFile
import com.jjswigut.oopsallprs.domain.model.BackupSyncOutcome
import com.jjswigut.oopsallprs.domain.model.BackupSyncState
import com.jjswigut.oopsallprs.domain.model.ExerciseReference
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.FullAccessGate
import com.jjswigut.oopsallprs.domain.usecase.FullAccessUseCases
import com.jjswigut.oopsallprs.domain.usecase.PreviousWorkoutDefaultsUseCase
import com.jjswigut.oopsallprs.domain.usecase.WorkoutLifecycleUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.testing.SAMPLE_CSV
import com.jjswigut.oopsallprs.ui.routine.RoutineExchangeCatalog
import com.jjswigut.oopsallprs.ui.routine.RoutineStateHolder
import com.jjswigut.oopsallprs.ui.routine.TemplateReview
import com.jjswigut.oopsallprs.domain.model.OrderedPosition
import com.jjswigut.oopsallprs.domain.model.RestConfiguration
import com.jjswigut.oopsallprs.domain.model.RoutineExercise
import com.jjswigut.oopsallprs.domain.model.RoutineSetTemplate
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SqlRoutineManagementPersistenceTest {
    @Test
    fun routineCreateAndUpdateRecoverAfterRepositoryRecreation() = runTest {
        val harness = SqlFoundationStoreTestHarness()
        val repos = harness.repositories()
        val saved = repos.routineUseCases.saveRoutine(
            routineId = null,
            name = "Push",
            exercises = listOf(routineExercise("routine-draft", "routine-exercise-1", "Bench Press", 100.0, 120)),
            now = instant(1_000)
        ).successValue()

        repos.routineUseCases.saveRoutine(
            routineId = saved.id,
            name = "Push Day",
            exercises = listOf(routineExercise(saved.id.value, saved.exercises.single().id.value, "Bench Press", 110.0, 180)),
            now = instant(2_000)
        ).successValue()

        val recovered = harness.repositories().routineUseCases.listRoutines().single()

        assertEquals("Push Day", recovered.name)
        assertEquals(WeightKg(110.0), recovered.exercises.single().plannedSets.single().targetWeight)
        assertEquals(RestConfiguration(durationSeconds = 180), recovered.exercises.single().rest)
    }

    @Test
    fun routineExerciseGroupMetadataRecoversAfterRepositoryRecreation() = runTest {
        val harness = SqlFoundationStoreTestHarness()
        val repos = harness.repositories()
        val groupId = FoundationId("routine-group-1")

        repos.routineUseCases.saveRoutine(
            routineId = null,
            name = "Upper",
            exercises = listOf(
                routineExercise("routine-draft", "routine-exercise-1", "Bench Press", 100.0, 120, groupId, 0),
                routineExercise("routine-draft", "routine-exercise-2", "Seated Row", 80.0, 120, groupId, 0, exercisePosition = 1)
            ),
            now = instant(1_000)
        ).successValue()

        val recovered = harness.repositories().routineUseCases.listRoutines().single()

        assertEquals(listOf(groupId, groupId), recovered.exercises.map { it.groupId })
        assertEquals(listOf(0, 0), recovered.exercises.map { it.groupPosition?.value })
        assertEquals(listOf("Bench Press", "Seated Row"), recovered.exercises.map { it.displayNameSnapshot })
    }

    @Test
    fun importedTemplatePersistsTargetsAndLeavesExistingActiveWorkoutAlone() = runTest {
        val harness = SqlFoundationStoreTestHarness()
        val repos = harness.repositories()
        ExerciseSeedIngestion(repos.exercises).ingest(SAMPLE_CSV).successValue()
        val access = FullAccessUseCases(repos.store)
        access.enableDeveloperDemoAccess().successValue()
        val benchDefinition = repos.exercises.all().single { it.displayName == "Bench Press" }
        val previous = repos.lifecycle.startEmpty(instant(100)).successValue()
        val previousBench = repos.setLogging.addExercise(
            previous.id,
            ExerciseReference(benchDefinition.id, benchDefinition.displayName, isBodyweight = false),
            instant(200)
        ).successValue()
        repos.setLogging.confirmSet(
            previous.id, previousBench.id, SetKind.WEIGHTED, 8, WeightKg(40.0), 0, instant(300)
        ).successValue()
        repos.setLogging.confirmSet(
            previous.id, previousBench.id, SetKind.WEIGHTED, 6, WeightKg(45.0), 1, instant(400)
        ).successValue()
        val completed = repos.routineUseCases.finishWorkout(previous.id, instant(500)).successValue().workout
        val existing = repos.routineUseCases.saveCompletedWorkoutAsRoutine(
            completed.id, "Prior benchmark", instant(600)
        ).successValue()
        val backup = SqlBackupSyncRepository(harness.database)
        backup.saveSyncState(BackupSyncState(
            linkedFile = BackupLinkedFile("training-backup.json", "mem://training-backup", "memory"),
            lastOutcome = BackupSyncOutcome.CLEAN,
            lastLocalRevision = "local-before-import",
            lastBackupRevision = "backup-before-import",
            updatedAt = instant(700)
        )).successValue()
        val backupBefore = backup.loadSyncState()
        val ledgerBefore = repos.workouts.completedWorkouts()
        val recordsBefore = repos.progress.personalRecords()
        assertTrue(recordsBefore.isNotEmpty())
        val accessBefore = repos.store.loadFullAccess()
        val active = repos.lifecycle.startEmpty(instant(1_000)).successValue()
        val catalog = RoutineExchangeCatalog(repos.exercises, repos.store, repos.store)
        val holder = RoutineStateHolder(repos.routineUseCases, repos.exerciseCatalog, catalog) {
            access.checkGate(FullAccessGate.IMPORT).message?.let(FoundationError::Validation)
        }
        val reply = """
            {
              "type":"oopsallprs.routine","version":1,"name":"Imported mix","weightUnit":"kg",
              "exercises":[
                {"exerciseRef":"oopsallprs_baseline:bench press","restSeconds":75,"sets":[{"reps":8,"weight":42.75},{"reps":6}]},
                {"exerciseRef":"oopsallprs_baseline:plank","restSeconds":0,"sets":[{"durationSeconds":30}]}
              ]
            }
        """.trimIndent()
        holder.beginImportedRoutine(assertIs<TemplateReview.Ready>(catalog.review(reply, emptyMap())).value)
        val saved = holder.saveEditor(instant(2_000)).successValue()
        assertIs<FoundationResult.Failure>(holder.saveEditor(instant(2_001)))

        val reopened = harness.repositories()
        val savedTemplates = reopened.routineUseCases.listRoutines().associateBy { it.id }
        assertEquals(setOf(saved.id, existing.id), savedTemplates.keys)
        assertEquals(existing, savedTemplates[existing.id])
        assertNull(savedTemplates.getValue(saved.id).exercises.first().plannedSets[1].targetWeight)
        assertEquals(active.id, reopened.lifecycle.currentActiveWorkout()?.id)
        assertTrue(reopened.lifecycle.currentActiveWorkout()?.exercises.orEmpty().isEmpty())
        assertEquals(ledgerBefore, reopened.workouts.completedWorkouts())
        assertEquals(recordsBefore, reopened.progress.personalRecords())
        assertEquals(accessBefore, reopened.store.loadFullAccess())
        assertEquals(backupBefore, SqlBackupSyncRepository(harness.database).loadSyncState())
        reopened.lifecycle.discard(active.id).successValue()

        val lifecycle = WorkoutLifecycleUseCases(
            reopened.workouts, reopened.workouts, reopened.routines,
            activeUx = reopened.workouts,
            preferences = reopened.store,
            previousDefaults = PreviousWorkoutDefaultsUseCase(reopened.workouts, reopened.store)
        )
        val launched = lifecycle.startFromRoutine(saved.id, instant(3_000)).successValue()
        val (bench, plank) = launched.exercises
        assertEquals(listOf("Bench Press", "Plank"), launched.exercises.map { it.reference.displayNameSnapshot })
        assertEquals(listOf(8, 6), bench.sets.map { it.reps })
        assertEquals(WeightKg(42.75), bench.sets[0].weight)
        assertEquals(WeightKg(45.0), bench.sets[1].weight)
        assertEquals(75, bench.rest.durationSeconds)
        assertEquals(RestConfiguration.disabled(), plank.rest)
        assertEquals(30_000L, plank.sets.single().durationMs)
        assertTrue(launched.exercises.flatMap { it.sets }.all { it.loggedAt == null })
    }

    private fun routineExercise(
        routineId: String,
        routineExerciseId: String,
        name: String,
        weight: Double,
        restSeconds: Int,
        groupId: FoundationId? = null,
        groupPosition: Int? = null,
        exercisePosition: Int = 0
    ): RoutineExercise =
        RoutineExercise(
            id = FoundationId(routineExerciseId),
            routineId = FoundationId(routineId),
            exerciseCatalogId = FoundationId("exercise-bench"),
            displayNameSnapshot = name,
            position = OrderedPosition(exercisePosition),
            groupId = groupId,
            groupPosition = groupPosition?.let(::OrderedPosition),
            rest = RestConfiguration(durationSeconds = restSeconds),
            plannedSets = listOf(
                RoutineSetTemplate(
                    id = FoundationId("routine-set-1"),
                    routineExerciseId = FoundationId(routineExerciseId),
                    position = OrderedPosition(0),
                    targetWeight = WeightKg(weight),
                    targetReps = 5,
                    setKind = SetKind.WEIGHTED
                )
            )
        )
}
