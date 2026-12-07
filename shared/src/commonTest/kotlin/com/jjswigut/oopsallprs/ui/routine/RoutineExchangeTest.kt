package com.jjswigut.oopsallprs.ui.routine

import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.FullAccessGate
import com.jjswigut.oopsallprs.domain.model.LegacyLoggingConfigurations
import com.jjswigut.oopsallprs.domain.model.ReusableRoutine
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.model.UserExerciseConfiguration
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.domain.repository.RoutineRepository
import com.jjswigut.oopsallprs.domain.usecase.FullAccessUseCases
import com.jjswigut.oopsallprs.domain.usecase.RoutineUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.seedExerciseCatalog
import com.jjswigut.oopsallprs.testing.successValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutineExchangeTest {
    @Test
    fun reviewsMixedTemplateInOrderAndProducesAValidPromptExample() = runTest {
        val catalog = catalog()
        val imported = assertIs<TemplateReview.Ready>(
            catalog.review("```json\n$EXAMPLE\n```", emptyMap())
        ).value
        assertNull(imported.draft.routineId)
        assertNull(imported.draft.sourceCompletedWorkoutId)
        val (bench, pullUp, plank) = imported.draft.exercises
        assertEquals(listOf(8, 6), bench.plannedSets.map { it.targetReps })
        assertEquals(WeightKg.fromDisplay(95.25, WeightUnit.POUNDS), bench.plannedSets.first().targetWeight)
        assertNull(bench.plannedSets.last().targetWeight)
        assertEquals(90, bench.rest.durationSeconds)
        assertFalse(pullUp.rest.isEnabled)
        assertEquals(SetKind.BODYWEIGHT, pullUp.plannedSets.single().setKind)
        assertEquals(120, plank.rest.durationSeconds)
        assertEquals(30_000L, plank.plannedSets.single().targetDurationMs)
        assertTrue(imported.conversions.single().contains("95.25 lb"))
        val kg = assertIs<TemplateReview.Ready>(catalog.review(EXAMPLE.replace("\"lb\"", "\"kg\""), emptyMap())).value
        assertEquals(WeightKg(95.25), kg.draft.exercises.first().plannedSets.first().targetWeight)
        assertTrue(kg.conversions.isEmpty())
        val prompt = buildRoutinePrompt(
            "A short workout", catalog.available().take(2), WeightUnit.KILOGRAMS,
            availableEquipment = "  A bench and barbell  "
        )
        assertTrue(prompt.startsWith("A short workout\nAvailable equipment: A bench and barbell\n"))
        assertTrue(prompt.startsWith("A short workout\n"))
        assertIs<TemplateReview.Ready>(catalog.review(prompt.substring(prompt.indexOf('{')), emptyMap()))
    }

    @Test
    fun rejectsInvalidFieldsBoundsAndIncompatibleReplacement() = runTest {
        val catalog = catalog()
        for (payload in listOf(
            "Here's the answer:\n$EXAMPLE",
            EXAMPLE.replace("\"version\": 1", "\"version\": 2"),
            EXAMPLE.replace("\"weight\": 95.25", "\"distance\": 100"),
            EXAMPLE.replace("\"weight\": 95.25", "\"weight\": 1e999"),
            EXAMPLE.replace("\"weight\": 95.25", "\"weight\": \"95.25\""),
            EXAMPLE.replace("\"durationSeconds\": 30", "\"durationSeconds\": 9223372036854776"),
            EXAMPLE + " ".repeat(MAX_TEMPLATE_TEXT),
            "[".repeat(10_000)
        )) {
            assertIs<TemplateReview.Invalid>(catalog.review(payload, emptyMap()))
        }
        val missing = EXAMPLE.replace("oopsallprs_baseline:plank", "local:missing")
        val entries = catalog.available()
        assertEquals(2, assertIs<TemplateReview.MissingExercise>(catalog.review(missing, emptyMap())).index)
        assertIs<TemplateReview.Invalid>(catalog.review(missing, mapOf(2 to entries.first { it.definition.displayName == "Bench Press" }.definition.id)))
        assertIs<TemplateReview.Ready>(catalog.review(missing, mapOf(2 to entries.first { it.definition.displayName == "Plank" }.definition.id)))
    }

    @Test
    fun archivedAndAmbiguousReferencesRequireAnExplicitReplacement() = runTest {
        val catalog = catalog().available()
        val bench = catalog.single { it.definition.displayName == "Bench Press" }
        val archived = bench.copy(definition = bench.definition.copy(archivedAt = instant(1)))
        assertIs<TemplateReview.MissingExercise>(reviewRoutineProposal(EXAMPLE, catalog - bench + archived, 120))
        val duplicate = bench.copy(definition = bench.definition.copy(id = FoundationId("other-bench")))
        assertIs<TemplateReview.MissingExercise>(reviewRoutineProposal(EXAMPLE, catalog + duplicate, 120))
        assertIs<TemplateReview.Ready>(reviewRoutineProposal(
            EXAMPLE, catalog + duplicate, 120, mapOf(0 to duplicate.definition.id)
        ))
    }

    @Test
    fun variationPreservesSetStructureAndSkipsTemplatesWithUnsupportedTargets() = runTest {
        val harness = FoundationHarness()
        harness.seedExerciseCatalog()
        val catalog = RoutineExchangeCatalog(harness.store, harness.store, harness.store)
        val initial = assertIs<TemplateReview.Ready>(catalog.review(EXAMPLE, emptyMap())).value.draft
        val routine = harness.routines.saveRoutine(null, initial.name, initial.toRoutineExercises()).successValue()
        val byId = catalog.available().associateBy { it.definition.id }
        for ((weightUnit, label) in listOf(WeightUnit.KILOGRAMS to "kg", WeightUnit.POUNDS to "lb")) {
            val variation = requireNotNull(routine.toTemplateVariation(byId, weightUnit))
            assertEquals(initial.exercises.map { it.exerciseCatalogId }.toSet(), variation.exerciseIds)
            val prompt = buildRoutinePrompt("Change my template", byId.values.toList(), weightUnit, variation.text)
            assertEquals(2, Regex("\"weightUnit\": \"$label\"").findAll(prompt).count())
            assertTrue(prompt.contains("Use $label for every proposed weight."))
            val parsed = assertIs<TemplateReview.Ready>(
                catalog.review(variation.text.substringAfter('\n'), emptyMap())
            ).value.draft
            assertEquals(
                initial.exercises.flatMap { it.plannedSets }.map { it.targetWeight },
                parsed.exercises.flatMap { it.plannedSets }.map { it.targetWeight }
            )
            assertEquals(listOf(2, 1, 1), parsed.exercises.map { it.plannedSets.size })
        }
        val grouped = routine.copy(exercises = routine.exercises.map {
            it.copy(groupId = FoundationId("circuit"))
        })
        assertNull(grouped.toTemplateVariation(byId, WeightUnit.KILOGRAMS))
    }

    @Test
    fun saveChecksImportGateAndCurrentConfigurationAndSuppressesConcurrentSave() = runTest {
        val harness = FoundationHarness()
        harness.seedExerciseCatalog()
        val catalog = RoutineExchangeCatalog(harness.store, harness.store, harness.store)
        val access = FullAccessUseCases(harness.store)
        var gateWait: CompletableDeferred<Unit>? = null
        val holder = RoutineStateHolder(harness.routines, harness.exerciseCatalog, catalog) {
            gateWait?.await()
            val gate = access.checkGate(FullAccessGate.IMPORT)
            gate.message?.let(FoundationError::Validation)
        }
        val imported = assertIs<TemplateReview.Ready>(catalog.review(EXAMPLE, emptyMap())).value
        holder.beginCreateRoutine()
        holder.updateEditorName("Unfinished manual draft")
        holder.beginImportedRoutine(imported)
        holder.cancelEditor()
        assertEquals("Unfinished manual draft", holder.state.value.editorDraft?.name)
        assertTrue(harness.routines.listRoutines().isEmpty())
        holder.cancelEditor()

        holder.beginImportedRoutine(imported)
        holder.updateEditorName("Edited import")
        assertIs<FoundationResult.Failure>(holder.saveEditor())
        assertEquals("Edited import", holder.state.value.editorDraft?.name)
        assertTrue(harness.routines.listRoutines().isEmpty())

        access.enableDeveloperDemoAccess().successValue()
        val bench = catalog.available().first { it.definition.displayName == "Bench Press" }.definition
        harness.store.saveUserExerciseConfiguration(
            UserExerciseConfiguration(bench.id, LegacyLoggingConfigurations.timed, bench.definitionRevision, instant(1))
        ).successValue()
        assertIs<FoundationResult.Failure>(holder.saveEditor())
        harness.store.clearUserExerciseConfiguration(bench.id).successValue()

        val release = CompletableDeferred<Unit>()
        gateWait = release
        val saving = async { holder.saveEditor(instant(2_000)) }
        testScheduler.runCurrent()
        assertIs<FoundationError.Conflict>(assertIs<FoundationResult.Failure>(holder.saveEditor()).error)
        holder.cancelEditor()
        assertTrue(holder.state.value.editorDraft?.isSaving == true)
        release.complete(Unit)
        val saved = saving.await().successValue()
        assertEquals(listOf("Edited import"), harness.routines.listRoutines().map { it.name })
        val launched = harness.lifecycle.startFromRoutine(saved.id, instant(3_000)).successValue()
        assertTrue(launched.exercises.flatMap { it.sets }.all { it.loggedAt == null })
        assertEquals(listOf(8, 6), launched.exercises.first().sets.map { it.reps })
    }

    @Test
    fun retriesImportedSaveUsingTheSameRoutineAfterPersistenceWasInterrupted() = runTest {
        val harness = FoundationHarness()
        harness.seedExerciseCatalog()
        val catalog = RoutineExchangeCatalog(harness.store, harness.store, harness.store)
        var interrupted = false
        val repository = object : RoutineRepository by harness.store {
            override suspend fun saveRoutine(routine: ReusableRoutine): FoundationResult<ReusableRoutine> {
                val saved = harness.store.saveRoutine(routine)
                if (!interrupted) {
                    interrupted = true
                    error("Save result was lost after commit")
                }
                return saved
            }
        }
        val holder = RoutineStateHolder(
            RoutineUseCases(harness.store, repository), harness.exerciseCatalog, catalog
        ) { null }
        val imported = assertIs<TemplateReview.Ready>(catalog.review(EXAMPLE, emptyMap())).value
        holder.beginImportedRoutine(imported)
        assertNull(holder.state.value.editorDraft?.routineId)

        assertIs<FoundationResult.Failure>(holder.saveEditor(instant(2_000)))
        val committed = repository.routines().single()
        assertTrue(holder.state.value.editorDraft?.isImported == true)
        holder.updateEditorName("Reviewed import")
        val saved = holder.saveEditor(instant(3_000)).successValue()

        assertEquals(committed.id, saved.id)
        assertEquals(committed.createdAt, saved.createdAt)
        assertEquals(listOf(saved), repository.routines())
        assertEquals("Reviewed import", saved.name)
        assertNull(holder.state.value.editorDraft)
    }

    private suspend fun catalog(): RoutineExchangeCatalog {
        val harness = FoundationHarness()
        harness.seedExerciseCatalog()
        return RoutineExchangeCatalog(harness.store, harness.store, harness.store)
    }

    private companion object {
        val EXAMPLE = """
            {
              "type": "oopsallprs.routine", "version": 1, "name": "Mixed template", "weightUnit": "lb",
              "exercises": [
                {"exerciseRef":"oopsallprs_baseline:bench press","restSeconds":90,"sets":[{"reps":8,"weight": 95.25},{"reps":6}]},
                {"exerciseRef":"oopsallprs_baseline:pull-up","restSeconds":0,"sets":[{"reps":5}]},
                {"exerciseRef":"oopsallprs_baseline:plank","sets":[{"durationSeconds": 30}]}
              ]
            }
        """.trimIndent()
    }
}
