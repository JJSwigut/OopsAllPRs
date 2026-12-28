package com.jjswigut.oopsallprs.ui.voice

import com.jjswigut.oopsallprs.data.exercise.ExerciseSeedIngestion
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.LegacyLoggingConfigurations
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.testing.FoundationHarness
import com.jjswigut.oopsallprs.testing.SAMPLE_CSV
import com.jjswigut.oopsallprs.testing.instant
import com.jjswigut.oopsallprs.testing.successValue
import com.jjswigut.oopsallprs.ui.workout.ActiveWorkoutStateHolder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutVoiceCommandsTest {
    @Test
    fun namedCommandAddsCatalogExerciseLogsImmediatelyAndCanUndo() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Log dumbell squat ten reps at twenty-five pounds.", modelReply)
        )
        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, command))
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals("Dumbbell Squat", exercise.reference.displayNameSnapshot)
        val set = exercise.sets.single()
        assertEquals(10, set.reps)
        assertEquals(WeightKg.fromDisplay(25.0, WeightUnit.POUNDS), set.weight)
        assertNotNull(set.loggedAt)
        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, command))
        assertEquals(2, assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single().sets.size)
        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, VoiceSetCommand.Undo))
        assertEquals(1, assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single().sets.size)
    }

    @Test
    fun unmatchedExerciseSuggestsCatalogOptionsAndCreationKeepsTargets() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val name = "paused dumbbell squat"
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Log $name 10 reps at 25 lbs", modelReply.replace("dumbbell squat", name))
        )
        val choice = assertIs<VoiceCommandResult.Choose>(voice.execute(workoutId, command))
        assertTrue(choice.canCreate)
        assertTrue(choice.options.any { it.label == "Dumbbell Squat" })
        assertTrue(harness.exerciseCatalog.userCreatedExercises().isEmpty())
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())

        assertIs<VoiceCommandResult.Done>(voice.createAndLog(workoutId, choice.command))
        val item = harness.exerciseCatalog.userCreatedExercises().single()
        assertEquals("Paused dumbbell squat", item.displayName)
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals(item.id, exercise.reference.exerciseCatalogId)
        assertEquals(10, exercise.sets.single().reps)
        assertEquals(WeightKg.fromDisplay(25.0, WeightUnit.POUNDS), exercise.sets.single().weight)
    }

    @Test
    fun unfamiliarFacePullOffersCableAsAChoiceAndKeepsTheOptionToCreate() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Banded facepull 10 reps at 25 lbs", modelReply.replace("dumbbell squat", "banded face pull"))
        )
        val choice = assertIs<VoiceCommandResult.Choose>(voice.execute(workoutId, command))
        assertEquals(listOf("Cable Face Pull"), choice.options.map { it.label })
        assertTrue(choice.canCreate)
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertTrue(harness.exerciseCatalog.userCreatedExercises().isEmpty())

        assertIs<VoiceCommandResult.Done>(voice.createAndLog(workoutId, choice.command))
        val created = harness.exerciseCatalog.userCreatedExercises().single()
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals("Banded face pull", created.displayName)
        assertEquals(created.id, exercise.reference.exerciseCatalogId)
        assertEquals(10, exercise.sets.single().reps)
    }

    @Test
    fun uncertainSpeechShowsExerciseChoicesBeforeOfferingToLog() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val capture = WorkoutVoiceCapture("Band facepull 10 reps", confidence = 0.4f)
        val reply = """{"action":"log_set","exercise":"bandface pull","reps":10}"""
        val command = assertIs<VoiceSetCommand.LogNamed>(decodeVoiceCommand(capture.transcript, reply))

        val choice = assertIs<VoiceCommandResult.Choose>(
            voice.execute(workoutId, command, requireConfirmation = capture.needsConfirmation())
        )
        assertEquals(listOf("Cable Face Pull"), choice.options.map { it.label })
        assertTrue(choice.canCreate)
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertTrue(harness.exerciseCatalog.userCreatedExercises().isEmpty())

        val selected = choice.options.single()
        val followUp = assertIs<VoiceCommandResult.MissingMeasurements>(
            voice.log(workoutId, selected, choice.command, choice.requireConfirmation)
        )
        val completed = assertNotNull(
            followUp.command.withSpokenMeasurement(followUp.measures.single(), "25 pounds", WeightUnit.POUNDS)
        )
        assertIs<VoiceCommandResult.Confirm>(
            voice.log(workoutId, selected, completed, followUp.requireConfirmation)
        )
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
    }

    @Test
    fun fuzzyRankingPrefersTheBandExerciseAndExactSpacingVariantsLogDirectly() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout(
            "Band Face Pull,Shoulders,Resistance Band,Pull,Strength,Beginner,Upper\n"
        )
        val fuzzy = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Banded facepull 10 reps at 25 lbs", modelReply.replace("dumbbell squat", "banded face pull"))
        )
        val choices = assertIs<VoiceCommandResult.Choose>(voice.execute(workoutId, fuzzy))
        assertEquals(listOf("Band Face Pull", "Cable Face Pull"), choices.options.map { it.label })
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        val exact = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Band facepull 10 reps at 25 lbs", modelReply.replace("dumbbell squat", "band face pull"))
        )
        val confirmation = assertIs<VoiceCommandResult.Confirm>(
            voice.execute(workoutId, exact, requireConfirmation = true)
        )
        assertEquals("Band Face Pull", assertNotNull(confirmation.exercise).label)
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, exact))
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals("Band Face Pull", exercise.reference.displayNameSnapshot)
    }

    @Test
    fun repsOnlyForBandNeedsNoWeightButCablePromptsAndKeepsTheReps() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout(
            "Band Face Pull,Shoulders,Resistance Band,Pull,Strength,Beginner,Upper\n"
        )
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand(
                "Band facepull 10 reps",
                """{"action":"log_set","exercise":"bandface pull","reps":10}"""
            )
        )
        val catalog = harness.exerciseCatalog.defaultResults()
        val band = catalog.single { it.displayName == "Band Face Pull" }
        val cable = VoiceExerciseChoice.Catalog(catalog.single { it.displayName == "Cable Face Pull" })
        val followUp = assertIs<VoiceCommandResult.MissingMeasurements>(voice.log(workoutId, cable, command))
        val weight = followUp.measures.single()
        assertEquals(MeasureKind.LOAD, weight.kind)
        assertEquals(10, followUp.command.reps)
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertNull(followUp.command.withMeasurement(weight, "-5", WeightUnit.POUNDS))
        assertNull(followUp.command.withSpokenMeasurement(weight, "25 or 30 pounds", WeightUnit.KILOGRAMS))
        assertNull(followUp.command.withSpokenMeasurement(weight, "minus twenty-five pounds", WeightUnit.KILOGRAMS))
        assertNull(followUp.command.withSpokenMeasurement(weight, "25 meters", WeightUnit.KILOGRAMS))
        val completed = assertNotNull(followUp.command.withSpokenMeasurement(weight, "Twenty-five pounds.", WeightUnit.KILOGRAMS))
        assertEquals("25 lb", completed.spokenWeight)
        assertIs<VoiceCommandResult.Done>(voice.log(workoutId, cable, completed))
        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, command))
        val exercises = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises
        val cableSet = exercises.single { it.reference.exerciseCatalogId == cable.item.id }.sets.single()
        assertEquals(10, cableSet.reps)
        assertEquals(WeightKg.fromDisplay(25.0, WeightUnit.POUNDS), cableSet.weight)
        val bandSet = exercises.single { it.reference.exerciseCatalogId == band.id }.sets.single()
        assertEquals(10, bandSet.reps)
        assertNull(bandSet.weight)
    }

    @Test
    fun spokenWeightWithoutRepsPromptsForRepsAndKeepsTheWeight() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand(
                "Cable facepull at 25 pounds",
                """{"action":"log_set","exercise":"cable face pull","weight":25,"unit":"lb"}"""
            )
        )
        val followUp = assertIs<VoiceCommandResult.MissingMeasurements>(
            voice.execute(workoutId, command, requireConfirmation = true)
        )
        val reps = followUp.measures.single()
        assertEquals(MeasureKind.REPETITIONS, reps.kind)
        val completed = assertNotNull(followUp.command.withSpokenMeasurement(reps, "ten reps", WeightUnit.POUNDS))
        assertIs<VoiceCommandResult.Confirm>(
            voice.log(workoutId, followUp.exercise, completed, requireConfirmation = followUp.requireConfirmation)
        )
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertIs<VoiceCommandResult.Done>(voice.log(workoutId, followUp.exercise, completed))
        val set = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single().sets.single()
        assertEquals(10, set.reps)
        assertEquals(WeightKg.fromDisplay(25.0, WeightUnit.POUNDS), set.weight)
    }

    @Test
    fun reseedingUpdatesOldBandDefaultsWithoutChangingExerciseIdentity() = runTest {
        val harness = FoundationHarness()
        val csv = SAMPLE_CSV + "Band Face Pull,Shoulders,Resistance Band,Pull,Strength,Beginner,Upper\n"
        val seed = ExerciseSeedIngestion(harness.store).ingest(csv).successValue()
        val current = harness.exerciseCatalog.defaultResults().single { it.displayName == "Band Face Pull" }
        harness.store.saveSeedItems(
            listOf(current.copy(defaultLoggingConfiguration = LegacyLoggingConfigurations.weighted)), seed
        ).successValue()

        assertEquals(1, assertNotNull(harness.exerciseCatalog.ensureSeeded(csv).successValue()).rowCount)
        assertEquals(current.defaultLoggingConfiguration, harness.exerciseCatalog.exercise(current.id)?.defaultLoggingConfiguration)
        assertNull(harness.exerciseCatalog.ensureSeeded(csv).successValue())
    }

    @Test
    fun incompatibleConfigurationDoesNotAddAnExercise() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand("Log plank 10 reps at 25 lbs", modelReply.replace("dumbbell squat", "plank"))
        )
        assertIs<VoiceCommandResult.Retry>(voice.execute(workoutId, command))
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertFalse(harness.exerciseCatalog.userCreatedExercises().any())
    }

    @Test
    fun lowConfidenceSpeechCanBeReviewedWithoutDiscardingTheCommand() {
        val transcript = "Log dumbbell squat 10reps at 25lbs"
        val uncertain = WorkoutVoiceCapture(transcript, 0.4f)
        assertIs<VoiceSetCommand.LogNamed>(decodeVoiceCommand(uncertain.transcript, modelReply))
        assertTrue(uncertain.needsConfirmation())
        assertTrue(uncertain.copy(alternatives = listOf(transcript.replace("25", "35"))).needsConfirmation())
        assertFalse(uncertain.copy(alternatives = listOf(
            "Log dumbbell squat ten repetitions at twenty-five pounds."
        )).needsConfirmation())
        assertFalse(uncertain.copy(confidence = 0.8f).needsConfirmation())
        assertFalse(uncertain.copy(confidence = -1f).needsConfirmation())
    }

    @Test
    fun shorthandLogsTheCatalogExerciseWithMatchingEquipment() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val reply = """{"action":"log_set","exercise":"barbell deadlift","reps":5,"weight":200,"unit":"lb","seconds":null}"""
        val command = assertIs<VoiceSetCommand.LogNamed>(decodeVoiceCommand("Barbell deadlift 5 reps 200lbs", reply))
        assertEquals(command, decodeVoiceCommand("Barbell deadlift five reps at two hundred pounds", reply))

        assertIs<VoiceCommandResult.Done>(voice.execute(workoutId, command))
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals("Deadlift", exercise.reference.displayNameSnapshot)
        val set = exercise.sets.single()
        assertEquals(5, set.reps)
        assertEquals(WeightKg.fromDisplay(200.0, WeightUnit.POUNDS), set.weight)
        assertTrue(harness.exerciseCatalog.userCreatedExercises().isEmpty())
        assertNull(decodeVoiceCommand("Barbell deadlift 5 reps", reply))
        assertNull(decodeVoiceCommand("Barbell deadlift 5 reps 200lbs?", reply))
        assertNull(decodeVoiceCommand("I did barbell deadlift 5 reps 200lbs", reply.replace("barbell deadlift", "I did barbell deadlift")))
    }

    @Test
    fun modelCannotInventTargetsChangeUnitsDropModifiersOrWriteFromNegatedSpeech() {
        val transcript = "Log dumbbell squat 10 reps at 25 lbs"
        assertNull(decodeVoiceCommand(transcript, modelReply.replace("25", "50")))
        assertNull(decodeVoiceCommand(transcript, modelReply.replace("lb", "kg")))
        assertNull(decodeVoiceCommand(transcript, modelReply.replace("\"seconds\":null", "\"seconds\":60")))
        assertNull(decodeVoiceCommand("Log single leg dumbbell squat 10 reps at 25 lbs", modelReply))
        assertNull(decodeVoiceCommand("Don't log dumbbell squat 10 reps at 25 lbs", modelReply))
        assertNull(decodeVoiceCommand("Log dumbbell squat 10 reps at -25 lbs", modelReply))
        assertNull(decodeVoiceCommand("Log dumbbell squat 10 reps at 25 lbs or 35 lbs", modelReply))
    }

    @Test
    fun selectingASuggestionWritesNoCustomExerciseAndRejectsStaleWorkout() = runTest {
        val harness = FoundationHarness()
        val (workoutId, voice) = harness.readyWorkout()
        val command = assertIs<VoiceSetCommand.LogNamed>(
            decodeVoiceCommand(
                "Log goblet squat 10 reps at 25 lbs",
                "```json\n${modelReply.replace("dumbbell squat", "goblet squat")}\n```"
            )
        )
        val decision = assertIs<VoiceCommandResult.Choose>(voice.execute(workoutId, command))
        val goblet = decision.options.single { it.label == "Dumbbell Goblet Squat" }
        assertIs<VoiceCommandResult.Retry>(voice.log(FoundationId("old-workout"), goblet, command))
        assertTrue(assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.isEmpty())
        assertIs<VoiceCommandResult.Done>(voice.log(workoutId, goblet, command))
        val exercise = assertNotNull(harness.lifecycle.activeWorkout(workoutId)).exercises.single()
        assertEquals("Dumbbell Goblet Squat", exercise.reference.displayNameSnapshot)
        assertEquals(10, exercise.sets.single().reps)
        assertTrue(harness.exerciseCatalog.userCreatedExercises().isEmpty())
    }

    private suspend fun FoundationHarness.readyWorkout(additionalExercises: String = ""): Pair<FoundationId, WorkoutVoiceCommands> {
        ExerciseSeedIngestion(store).ingest(SAMPLE_CSV +
            "Dumbbell Squat,Quads,Dumbbell,Squat,Strength,Beginner,Lower\n" +
            "Dumbbell Goblet Squat,Quads,Dumbbell,Squat,Strength,Beginner,Lower\n" +
            "Deadlift,Glutes,Barbell,Hinge,Strength,Beginner,Lower\n" +
            "Cable Face Pull,Shoulders,Cable,Pull,Strength,Beginner,Upper\n" +
            additionalExercises).successValue()
        val id = lifecycle.startEmpty(instant(1_000)).successValue().id
        val holder = ActiveWorkoutStateHolder(setLogging, lifecycle, store)
        holder.hydrate(id)
        return id to WorkoutVoiceCommands(holder, exerciseCatalog, null)
    }

    private companion object {
        const val modelReply = """{"action":"log_set","exercise":"dumbbell squat","reps":10,"weight":25,"unit":"lb","seconds":null}"""
    }
}
