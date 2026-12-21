package com.jjswigut.oopsallprs.domain.model

import kotlinx.datetime.Instant

enum class WorkoutStatus {
    ACTIVE,
    COMPLETED,
    DISCARDED
}

data class ActiveWorkout(
    val id: FoundationId,
    val startedAt: Instant,
    val routineId: FoundationId? = null,
    val routineSnapshotName: String? = null,
    val exercises: List<ActiveExercise> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant,
    val status: WorkoutStatus = WorkoutStatus.ACTIVE
) {
    fun loggedSets(): List<ExerciseSet> = exercises.flatMap { it.sets }.filter { it.isLogged }

    fun effectiveStartedAt(startTimerWithFirstSet: Boolean): Instant {
        return if (startTimerWithFirstSet) {
            val first = loggedSets().minByOrNull { it.loggedAt!! }
            val loggedAt = first?.loggedAt ?: return startedAt
            if (first.setKind == SetKind.TIMED && first.durationMs != null) {
                // Time spent on an opening warm-up counts, but never backdate before workout creation.
                val sinceStart = (loggedAt.toEpochMilliseconds() - startedAt.toEpochMilliseconds()).coerceAtLeast(0L)
                Instant.fromEpochMilliseconds(loggedAt.toEpochMilliseconds() - first.durationMs.coerceIn(0L, sinceStart))
            } else loggedAt
        } else {
            startedAt
        }
    }
}
