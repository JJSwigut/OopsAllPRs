package com.jjswigut.oopsallprs.ui.routine

import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.SetKind
import com.jjswigut.oopsallprs.domain.repository.ExerciseRepository
import com.jjswigut.oopsallprs.domain.repository.PreferencesRepository
import com.jjswigut.oopsallprs.domain.repository.UserExerciseConfigurationRepository
import com.jjswigut.oopsallprs.domain.validation.FoundationError

class RoutineExchangeCatalog(
    private val exercises: ExerciseRepository,
    private val configurations: UserExerciseConfigurationRepository,
    private val preferences: PreferencesRepository
) {
    internal suspend fun available(): List<ExchangeExercise> =
        exercises.all().filter { it.archivedAt == null }.map { definition ->
            definition.toExchangeExercise(configurations.userExerciseConfiguration(definition.id))
        }

    internal suspend fun review(
        text: String,
        replacements: Map<Int, FoundationId>
    ): TemplateReview = reviewRoutineProposal(text, available(), preferences.defaultRestSeconds(), replacements)

    internal suspend fun validateEditedImport(draft: RoutineEditorDraft): FoundationError? {
        for ((index, exercise) in draft.exercises.withIndex()) {
            val definition = exercises.exercise(exercise.exerciseCatalogId)?.takeIf { it.archivedAt == null }
            val mode = definition?.toExchangeExercise(configurations.userExerciseConfiguration(definition.id))?.mode
            val expectedKind = mode?.exchangeSetKind()
            if (expectedKind == null || exercise.plannedSets.any {
                it.setKind != expectedKind ||
                    (it.targetWeight != null && (expectedKind != SetKind.WEIGHTED || !it.targetWeight.value.isFinite()))
            }) {
                return FoundationError.Validation(
                    "Exercise ${index + 1} (${exercise.displayName}) no longer matches the template targets. Remove it or choose a compatible exercise."
                )
            }
        }
        return null
    }
}
