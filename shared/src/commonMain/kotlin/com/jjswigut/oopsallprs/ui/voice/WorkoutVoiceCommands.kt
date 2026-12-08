package com.jjswigut.oopsallprs.ui.voice

import com.jjswigut.oopsallprs.domain.model.ExerciseCatalogItem
import com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode
import com.jjswigut.oopsallprs.domain.model.ExerciseReference
import com.jjswigut.oopsallprs.domain.model.ExerciseSet
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.LoggingConfiguration
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.MeasureRequirement
import com.jjswigut.oopsallprs.domain.model.MeasureSpec
import com.jjswigut.oopsallprs.domain.model.snapshotReference
import com.jjswigut.oopsallprs.domain.usecase.ExerciseCatalogUseCases
import com.jjswigut.oopsallprs.domain.usecase.ExerciseLoggingConfigurationUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.ui.workout.ActiveWorkoutStateHolder
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal sealed interface VoiceCommandResult {
    data class Done(val message: String) : VoiceCommandResult
    data class Retry(val message: String) : VoiceCommandResult
    data class Confirm(val command: VoiceSetCommand, val exercise: VoiceExerciseChoice? = null) : VoiceCommandResult
    data class MissingMeasurements(
        val command: VoiceSetCommand.LogNamed,
        val exercise: VoiceExerciseChoice,
        val measures: List<MeasureSpec>,
        val requireConfirmation: Boolean
    ) : VoiceCommandResult
    data class Choose(
        val command: VoiceSetCommand.LogNamed,
        val options: List<VoiceExerciseChoice>,
        val canCreate: Boolean,
        val requireConfirmation: Boolean = false
    ) : VoiceCommandResult
}

internal sealed interface VoiceExerciseChoice {
    val label: String

    data class Active(val id: FoundationId, override val label: String) : VoiceExerciseChoice
    data class Catalog(val item: ExerciseCatalogItem) : VoiceExerciseChoice {
        override val label = item.displayName
    }
}

internal class WorkoutVoiceCommands(
    private val workout: ActiveWorkoutStateHolder,
    private val catalog: ExerciseCatalogUseCases,
    private val configurations: ExerciseLoggingConfigurationUseCases?
) {
    suspend fun execute(
        workoutId: FoundationId,
        command: VoiceSetCommand,
        requireConfirmation: Boolean = false
    ): VoiceCommandResult {
        val state = workout.state.value
        val active = state.workout?.takeIf { it.workoutId == workoutId } ?: return workoutChanged()
        if (state.isSaving || state.editDraft != null || state.isFinishConfirmationVisible || state.isDiscardConfirmationVisible) {
            return VoiceCommandResult.Retry("Finish what you’re doing in the workout, then try voice again.")
        }
        if (requireConfirmation && command !is VoiceSetCommand.LogNamed) return VoiceCommandResult.Confirm(command)
        return when (command) {
            VoiceSetCommand.LogCurrent -> workout.confirmFocusedDraft().asVoiceResult("Set logged.")
            VoiceSetCommand.Undo -> workout.undoLastLoggedSet().asVoiceResult("Last set undone.")
            is VoiceSetCommand.LogNamed -> {
                val name = voiceCatalogName(command.exercise)
                val activeMatches = active.exerciseBlocks.filter { voiceCatalogName(it.displayName) == name }
                val focused = activeMatches.firstOrNull { it.exerciseInstanceId == active.focus?.exerciseInstanceId }
                when {
                    focused != null -> log(
                        workoutId, VoiceExerciseChoice.Active(focused.exerciseInstanceId, focused.displayName),
                        command, requireConfirmation
                    )
                    activeMatches.size == 1 -> activeMatches.single().let {
                        log(workoutId, VoiceExerciseChoice.Active(it.exerciseInstanceId, it.displayName), command, requireConfirmation)
                    }
                    activeMatches.size > 1 -> VoiceCommandResult.Choose(
                        command, activeMatches.map {
                            VoiceExerciseChoice.Active(it.exerciseInstanceId, "${it.displayName} • Exercise ${it.position.value + 1}")
                        }, canCreate = false, requireConfirmation = requireConfirmation
                    )
                    else -> chooseFromCatalog(workoutId, command, name, requireConfirmation)
                }
            }
        }
    }

    private suspend fun chooseFromCatalog(
        workoutId: FoundationId,
        command: VoiceSetCommand.LogNamed,
        name: String,
        requireConfirmation: Boolean
    ): VoiceCommandResult {
        val items = catalog.defaultResults(Int.MAX_VALUE).filter { it.archivedAt == null }
        val exact = items.matchVoiceExercise(name)
        if (exact.size == 1) {
            return log(workoutId, VoiceExerciseChoice.Catalog(exact.single()), command, requireConfirmation)
        }
        val suggestions = exact.ifEmpty { items.suggestVoiceExercises(name) }
        return VoiceCommandResult.Choose(
            command, suggestions.map { VoiceExerciseChoice.Catalog(it) },
            canCreate = exact.isEmpty(), requireConfirmation = requireConfirmation
        )
    }

    suspend fun createAndLog(workoutId: FoundationId, command: VoiceSetCommand.LogNamed): VoiceCommandResult {
        if (workout.state.value.workout?.workoutId != workoutId || workout.state.value.isSaving) return workoutChanged()
        val existing = catalog.defaultResults(Int.MAX_VALUE).filter { it.archivedAt == null }
            .matchVoiceExercise(voiceCatalogName(command.exercise))
        if (existing.isNotEmpty()) return execute(workoutId, command)
        val name = command.exercise.replaceFirstChar { it.titlecase() }
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            when (val created = catalog.createCustomExercise(
                name = name,
                isBodyweight = command.mode != ExerciseLoggingMode.WEIGHTED,
                loggingMode = command.mode
            )) {
                is FoundationResult.Failure -> VoiceCommandResult.Retry(created.error.message)
                is FoundationResult.Success -> when (val logged = log(workoutId, VoiceExerciseChoice.Catalog(created.value), command)) {
                    is VoiceCommandResult.Retry -> logged.copy(message = "Created $name. ${logged.message}")
                    else -> logged
                }
            }
        }
    }

    suspend fun log(
        workoutId: FoundationId,
        choice: VoiceExerciseChoice,
        command: VoiceSetCommand.LogNamed,
        requireConfirmation: Boolean = false
    ): VoiceCommandResult {
        val state = workout.state.value
        val active = state.workout?.takeIf { it.workoutId == workoutId } ?: return workoutChanged()
        if (state.isSaving || state.editDraft != null || state.isFinishConfirmationVisible || state.isDiscardConfirmationVisible) {
            return VoiceCommandResult.Retry("Finish what you’re doing in the workout, then try voice again.")
        }
        val block = when (choice) {
            is VoiceExerciseChoice.Active -> active.exerciseBlocks.firstOrNull { it.exerciseInstanceId == choice.id }
                ?: return VoiceCommandResult.Retry("This exercise is no longer in the workout.")
            is VoiceExerciseChoice.Catalog -> {
                val matches = active.exerciseBlocks.filter { it.exerciseCatalogId == choice.item.id }
                val match = matches.firstOrNull { it.exerciseInstanceId == active.focus?.exerciseInstanceId }
                    ?: matches.singleOrNull()
                if (matches.size > 1 && match == null) {
                    return VoiceCommandResult.Choose(command, matches.map {
                        VoiceExerciseChoice.Active(it.exerciseInstanceId, "${it.displayName} • Exercise ${it.position.value + 1}")
                    }, canCreate = false, requireConfirmation = requireConfirmation)
                }
                match
            }
        }
        val reference = if (block == null && choice is VoiceExerciseChoice.Catalog) {
            when (val resolved = exerciseReference(choice.item)) {
                is FoundationResult.Failure -> return VoiceCommandResult.Retry(resolved.error.message)
                is FoundationResult.Success -> resolved.value
            }
        } else null
        val configuration = block?.draft?.loggingConfiguration ?: requireNotNull(reference).resolvedLoggingConfiguration.configuration
        if (!configuration.matchesSpokenMeasures(command)) {
            return VoiceCommandResult.Retry("Those values don’t match how ${choice.label} is tracked.")
        }
        val missing = configuration.missingVoiceMeasures(command)
        if (missing.isNotEmpty()) return VoiceCommandResult.MissingMeasurements(command, choice, missing, requireConfirmation)
        if (requireConfirmation) return VoiceCommandResult.Confirm(command, choice)
        if (workout.state.value.workout?.workoutId != workoutId) return workoutChanged()
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) {
            val targetId = block?.exerciseInstanceId ?: when (val added = workout.addExercise(workoutId, requireNotNull(reference))) {
                is FoundationResult.Failure -> return@withContext VoiceCommandResult.Retry(added.error.message)
                is FoundationResult.Success -> added.value
            }
            val logged = workout.confirmVoiceSet(workoutId, targetId, command)
                .asVoiceResult("Logged ${choice.label} • ${command.targetLabel()}")
            if (block == null && logged is VoiceCommandResult.Retry) {
                logged.copy(message = "Added ${choice.label} to the workout. The set wasn’t logged. ${logged.message}")
            } else logged
        }
    }

    private suspend fun exerciseReference(exercise: ExerciseCatalogItem): FoundationResult<ExerciseReference> {
        val current = catalog.exercise(exercise.id)?.takeIf { it.archivedAt == null }
            ?: return FoundationResult.Failure(FoundationError.Validation(
                "This exercise is no longer in the catalog."
            ))
        return configurations?.snapshotReference(exercise.id) ?: FoundationResult.Success(current.snapshotReference())
    }
}

private fun List<ExerciseCatalogItem>.matchVoiceExercise(name: String): List<ExerciseCatalogItem> =
    filter { voiceCatalogName(it.displayName) == name }.ifEmpty {
        filter { voiceCatalogName("${it.equipment} ${it.displayName}") == name }
    }

private fun voiceCatalogName(value: String): String = voiceWords(value).replace(" ", "")

private fun List<ExerciseCatalogItem>.suggestVoiceExercises(name: String): List<ExerciseCatalogItem> {
    val query = name.windowed(size = 3).toSet()
    if (query.isEmpty()) return emptyList()
    return map { item ->
        val candidate = voiceCatalogName(item.displayName).windowed(size = 3).toSet()
        val shared = candidate.count { it in query }
        item to (2.0 * shared / (candidate.size + query.size))
    }.filter { (_, score) -> score >= 0.30 }
        .sortedByDescending { (_, score) -> score }
        .take(4)
        .map { (item, _) -> item }
}

internal fun LoggingConfiguration.acceptsVoiceSet(command: VoiceSetCommand.LogNamed): Boolean =
    matchesSpokenMeasures(command) && missingVoiceMeasures(command).isEmpty()

private fun LoggingConfiguration.matchesSpokenMeasures(command: VoiceSetCommand.LogNamed): Boolean =
    (command.reps == null || measures.any { it.kind == MeasureKind.REPETITIONS }) &&
        (command.weight == null || measures.any { it.kind == MeasureKind.LOAD && it.loadRole == command.loadRole }) &&
        (command.durationMs == null || measures.any { it.kind == MeasureKind.DURATION }) &&
        (command.distanceMeters == null || measures.any { it.kind == MeasureKind.DISTANCE })

private fun LoggingConfiguration.missingVoiceMeasures(command: VoiceSetCommand.LogNamed): List<MeasureSpec> =
    measures.filter { measure ->
        measure.requirement == MeasureRequirement.REQUIRED && when (measure.kind) {
            MeasureKind.REPETITIONS -> command.reps == null
            MeasureKind.LOAD -> command.weight == null
            MeasureKind.DURATION -> command.durationMs == null
            MeasureKind.DISTANCE -> command.distanceMeters == null
        }
    }

internal fun VoiceSetCommand.LogNamed.targetLabel(): String = buildList {
    val resistance = spokenWeight
    if (reps != null) add(if (resistance == null) "$reps reps" else "$reps reps at $resistance")
    else if (resistance != null) add(resistance)
    if (durationMs != null) add("${durationMs / 1_000} sec")
    if (distanceMeters != null) add("$distanceMeters m")
}.joinToString(" · ")

private fun workoutChanged() = VoiceCommandResult.Retry("The active workout changed. Try again.")

private fun FoundationResult<ExerciseSet>.asVoiceResult(message: String): VoiceCommandResult = when (this) {
    is FoundationResult.Success -> VoiceCommandResult.Done(message)
    is FoundationResult.Failure -> VoiceCommandResult.Retry(error.message)
}
