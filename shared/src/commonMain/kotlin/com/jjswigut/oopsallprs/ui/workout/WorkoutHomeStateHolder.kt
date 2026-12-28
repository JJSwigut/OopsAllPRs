package com.jjswigut.oopsallprs.ui.workout

import com.jjswigut.oopsallprs.domain.model.ActiveSessionState
import com.jjswigut.oopsallprs.domain.model.ActiveWorkout
import com.jjswigut.oopsallprs.domain.model.FullAccessState
import com.jjswigut.oopsallprs.domain.model.FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationFailure
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import com.jjswigut.oopsallprs.domain.usecase.RoutineUseCases
import com.jjswigut.oopsallprs.domain.usecase.FullAccessUseCases
import com.jjswigut.oopsallprs.domain.usecase.WorkoutLifecycleUseCases
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import com.jjswigut.oopsallprs.ui.history.TemplateListItem
import com.jjswigut.oopsallprs.ui.history.historyDateLabel
import com.jjswigut.oopsallprs.ui.history.historyWorkoutTitle
import com.jjswigut.oopsallprs.ui.history.toTemplateListItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private const val WORKOUT_LIMIT_REACHED_MESSAGE = "You've used your free workouts."

data class RecentWorkout(
    val workoutId: FoundationId,
    val title: String,
    val dateLabel: String,
    val exercises: List<RecentWorkoutExercise> = emptyList(),
    val loggedSetCount: Int = exercises.sumOf { it.loggedSetCount }
)

data class RecentWorkoutExercise(
    val name: String,
    val loggedSetCount: Int
)

data class WorkoutHomeState(
    val activeSession: ActiveSessionState? = null,
    val templates: List<TemplateListItem> = emptyList(),
    val pendingDeleteTemplate: TemplateListItem? = null,
    val fullAccess: FullAccessState = FullAccessState(),
    val isFullAccessPaywallVisible: Boolean = false,
    val fullAccessMessage: String? = null,
    val errorMessage: String? = null,
    val latestCompletedWorkout: RecentWorkout? = null
) {
    val showsTrialIntro: Boolean
        get() = latestCompletedWorkout == null && !fullAccess.hasFullAccess &&
            fullAccess.normalizedCompletedFreeWorkouts == 0

    val trialStatusMessage: String?
        get() = if (fullAccess.hasFullAccess) {
            null
        } else {
            when {
                fullAccess.remainingFreeWorkouts == 0 ->
                    "You've used all $FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT free workouts."
                fullAccess.remainingFreeWorkouts <= 2 -> {
                    val count = fullAccess.remainingFreeWorkouts
                    "$count free ${if (count == 1) "workout" else "workouts"} remaining."
                }
                else -> null
            }
        }
}

class WorkoutHomeStateHolder(
    private val lifecycle: WorkoutLifecycleUseCases,
    private val routines: RoutineUseCases? = null,
    private val fullAccess: FullAccessUseCases? = null
) {
    private val _state = MutableStateFlow(WorkoutHomeState())
    val state: StateFlow<WorkoutHomeState> = _state

    suspend fun hydrate() {
        val accessState = fullAccess?.loadState() ?: _state.value.fullAccess
        _state.value = _state.value.copy(
            activeSession = lifecycle.restoreActiveSession().resumable(),
            templates = routines?.listRoutinesByRecentUse().orEmpty().map { it.toTemplateListItem() },
            pendingDeleteTemplate = null,
            latestCompletedWorkout = lifecycle.latestCompletedWorkout()?.let { workout ->
                RecentWorkout(
                    workoutId = workout.id,
                    title = workout.historyWorkoutTitle(),
                    dateLabel = workout.finishedAt.historyDateLabel(),
                    exercises = workout.exercises
                        .sortedBy { it.position.value }
                        .mapNotNull { exercise ->
                            val setCount = exercise.loggedSets.count { it.isLogged }
                            RecentWorkoutExercise(exercise.displayNameSnapshot, setCount).takeIf { setCount > 0 }
                        }
                )
            },
            fullAccess = accessState,
            isFullAccessPaywallVisible = if (accessState.canStartWorkout()) {
                false
            } else {
                _state.value.isFullAccessPaywallVisible
            }
        )
    }

    suspend fun startEmpty(): FoundationResult<ActiveWorkout> {
        requireWorkoutStartAccess()?.let { return it }
        return recordStartResult(lifecycle.startEmpty())
    }

    suspend fun discardActive(): FoundationResult<Unit> {
        val session = _state.value.activeSession.resumable()
            ?: return foundationFailure(FoundationError.Validation("No active workout to discard"))
        val workoutId = session.activeWorkoutId
            ?: return foundationFailure(FoundationError.Validation("No active workout to discard"))
        return when (val result = lifecycle.discard(workoutId)) {
            is FoundationResult.Failure -> {
                _state.value = _state.value.copy(errorMessage = result.error.message)
                result
            }
            is FoundationResult.Success -> {
                hydrate()
                _state.value = _state.value.copy(activeSession = null, errorMessage = null)
                result
            }
        }
    }

    suspend fun launchTemplate(templateId: FoundationId): FoundationResult<ActiveWorkout> {
        if (_state.value.activeSession.resumable() != null) {
            val error = FoundationError.Conflict("An active workout is already in progress")
            return foundationFailure(error)
        }
        requireWorkoutStartAccess()?.let { return it }
        return recordStartResult(lifecycle.startFromRoutine(templateId))
    }

    suspend fun repeatCompletedWorkout(workoutId: FoundationId): FoundationResult<ActiveWorkout> {
        if (_state.value.activeSession.resumable() != null) {
            return recordStartResult(foundationFailure(
                FoundationError.Conflict("An active workout is already in progress")
            ))
        }
        requireWorkoutStartAccess()?.let { return it }
        return recordStartResult(lifecycle.repeatCompletedWorkout(workoutId))
    }

    private fun recordStartResult(result: FoundationResult<ActiveWorkout>): FoundationResult<ActiveWorkout> {
        _state.value = when (result) {
            is FoundationResult.Failure -> _state.value.copy(errorMessage = result.error.message)
            is FoundationResult.Success -> _state.value.copy(
                activeSession = ActiveSessionState(result.value.id, result.value.startedAt, updatedAt = result.value.updatedAt),
                isFullAccessPaywallVisible = false,
                fullAccessMessage = null,
                errorMessage = null
            )
        }
        return result
    }

    suspend fun refreshFullAccess() {
        fullAccess?.let { access ->
            val accessState = access.loadState()
            _state.value = _state.value.copy(
                fullAccess = accessState,
                isFullAccessPaywallVisible = if (accessState.canStartWorkout()) {
                    false
                } else {
                    _state.value.isFullAccessPaywallVisible
                }
            )
        }
    }

    suspend fun requireWorkoutDataWriteAccess(): FoundationResult<Unit> =
        workoutDataWriteAccessError()?.let { foundationFailure(it) } ?: foundationSuccess(Unit)

    fun dismissFullAccessPaywall() {
        _state.value = _state.value.copy(isFullAccessPaywallVisible = false, fullAccessMessage = null)
    }

    fun requestTemplateDelete(templateId: FoundationId) {
        val template = _state.value.templates.firstOrNull { it.templateId == templateId } ?: return
        _state.value = _state.value.copy(pendingDeleteTemplate = template, errorMessage = null)
    }

    fun cancelTemplateDelete() {
        _state.value = _state.value.copy(pendingDeleteTemplate = null, errorMessage = null)
    }

    suspend fun confirmTemplateDelete(): FoundationResult<Unit> {
        val useCases = routines
            ?: return foundationFailure(FoundationError.Persistence("Template deletion is unavailable"))
        val template = _state.value.pendingDeleteTemplate
            ?: return foundationFailure(FoundationError.Validation("No template selected for deletion"))
        return when (val result = useCases.deleteRoutine(template.templateId)) {
            is FoundationResult.Failure -> {
                _state.value = _state.value.copy(errorMessage = result.error.message)
                result
            }
            is FoundationResult.Success -> {
                hydrate()
                _state.value = _state.value.copy(pendingDeleteTemplate = null, errorMessage = null)
                result
            }
        }
    }

    private suspend fun requireWorkoutStartAccess(): FoundationResult<ActiveWorkout>? {
        return workoutDataWriteAccessError()?.let { foundationFailure(it) }
    }

    private suspend fun workoutDataWriteAccessError(): FoundationError? {
        val access = fullAccess ?: return null
        val accessState = access.loadState()
        _state.value = _state.value.copy(fullAccess = accessState)
        if (accessState.canStartWorkout()) return null
        val message = WORKOUT_LIMIT_REACHED_MESSAGE
        _state.value = _state.value.copy(
            isFullAccessPaywallVisible = true,
            fullAccessMessage = message,
            errorMessage = null
        )
        return FoundationError.Validation(message)
    }
}

private fun ActiveSessionState?.resumable(): ActiveSessionState? =
    this?.takeIf { it.activeWorkoutId != null }
