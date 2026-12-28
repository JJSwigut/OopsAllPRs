package com.jjswigut.oopsallprs.ui.ai

import com.jjswigut.oopsallprs.domain.repository.ExerciseRepository
import com.jjswigut.oopsallprs.domain.repository.PreferencesRepository
import com.jjswigut.oopsallprs.domain.repository.WorkoutRepository
import com.jjswigut.oopsallprs.ui.routine.RoutineEditorDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock

/** Read-only. Even a valid response can only produce a new editor draft. */
class AiWorkoutExchange(
    private val workouts: WorkoutRepository,
    private val exercises: ExerciseRepository,
    private val preferences: PreferencesRepository
) {
    suspend fun prepare(): String = withContext(Dispatchers.Default) {
        AiWorkoutCodec.export(
            workouts.completedWorkouts(), exercises.all(), preferences.weightUnit(), Clock.System.now()
        )
    }

    suspend fun review(text: String): RoutineEditorDraft = withContext(Dispatchers.Default) {
        AiWorkoutCodec.parse(text, exercises.all()).copy(fromAi = true)
    }
}
