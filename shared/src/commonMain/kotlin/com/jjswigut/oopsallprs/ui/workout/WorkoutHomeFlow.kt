package com.jjswigut.oopsallprs.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jjswigut.oopsallprs.domain.model.FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.component.FitCard
import com.jjswigut.oopsallprs.ds.component.FitDialog
import com.jjswigut.oopsallprs.ds.component.FitStartButton
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.ui.accessibility.foundationTouchTarget
import com.jjswigut.oopsallprs.ui.common.countLabel
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationTextAction
import com.jjswigut.oopsallprs.ui.profile.ProfileFullAccessStatus
import com.jjswigut.oopsallprs.ui.profile.FullAccessPurchaseOptions

@Composable
fun WorkoutHomeFlow(
    state: WorkoutHomeState,
    fullAccessStatus: ProfileFullAccessStatus,
    onStartEmpty: () -> Unit,
    onStartRoutine: (FoundationId) -> Unit,
    onPurchaseLifetimeUnlock: () -> Unit = {},
    onRestorePurchases: () -> Unit = {},
    onRetryStoreOffer: () -> Unit = {},
    onDismissFullAccessPaywall: () -> Unit = {},
    onCreateRoutine: () -> Unit = {},
    onEditRoutine: (FoundationId) -> Unit = {},
    onRequestDeleteTemplate: (FoundationId) -> Unit = {},
    onCancelDeleteTemplate: () -> Unit = {},
    onConfirmDeleteTemplate: () -> Unit = {},
    modifier: Modifier = Modifier,
    onRepeatWorkout: (FoundationId) -> Unit = {}
) {
    Box(modifier = modifier.fillMaxSize()) {
        val hasActiveSession = state.activeSession != null
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = FitTheme.spacing.md),
                verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)
            ) {
                WorkoutHomeContent(
                    state = state,
                    hasActiveSession = hasActiveSession,
                    onStartRoutine = onStartRoutine,
                    onCreateRoutine = onCreateRoutine,
                    onEditRoutine = onEditRoutine,
                    onRequestDeleteTemplate = onRequestDeleteTemplate,
                    onCancelDeleteTemplate = onCancelDeleteTemplate,
                    onConfirmDeleteTemplate = onConfirmDeleteTemplate
                )
            }
            if (!hasActiveSession) {
                WorkoutHomeActionDock(
                    state = state,
                    onStartEmpty = onStartEmpty,
                    onRepeatWorkout = onRepeatWorkout
                )
            }
        }
        if (state.isFullAccessPaywallVisible) {
            FullAccessRequiredDialog(
                access = fullAccessStatus,
                onPurchaseLifetimeUnlock = onPurchaseLifetimeUnlock,
                onRestorePurchases = onRestorePurchases,
                onRetryStoreOffer = onRetryStoreOffer,
                onDismiss = onDismissFullAccessPaywall
            )
        }
    }
}

@Composable
private fun WorkoutHomeContent(
    state: WorkoutHomeState,
    hasActiveSession: Boolean,
    onStartRoutine: (FoundationId) -> Unit,
    onCreateRoutine: () -> Unit,
    onEditRoutine: (FoundationId) -> Unit,
    onRequestDeleteTemplate: (FoundationId) -> Unit,
    onCancelDeleteTemplate: () -> Unit,
    onConfirmDeleteTemplate: () -> Unit
) {
    when {
        hasActiveSession -> FitCard(glow = FitTheme.glow.none) {
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationText("Workout in progress", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                FoundationMutedText("Resume from the active workout banner.")
            }
        }
        state.templates.isEmpty() && state.latestCompletedWorkout == null -> {
            FitCard(modifier = Modifier.fillMaxWidth(), glow = FitTheme.glow.none) {
                Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                    FoundationText("Start with one set", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                    FoundationMutedText("Start a workout, add an exercise, then tap Log set.")
                    if (state.showsTrialIntro) {
                        FoundationMutedText(
                            "$FULL_ACCESS_FREE_COMPLETED_WORKOUT_LIMIT free workouts · One-time unlock · No subscription"
                        )
                    }
                }
            }
        }
        state.templates.isEmpty() && state.latestCompletedWorkout != null -> {
            RecentWorkoutSummary(state.latestCompletedWorkout)
        }
    }

    if (state.templates.isNotEmpty()) {
        WorkoutRoutineList(
            state = state,
            hasActiveSession = hasActiveSession,
            onStartRoutine = onStartRoutine,
            onCreateRoutine = onCreateRoutine,
            onEditRoutine = onEditRoutine,
            onRequestDeleteTemplate = onRequestDeleteTemplate,
            onCancelDeleteTemplate = onCancelDeleteTemplate,
            onConfirmDeleteTemplate = onConfirmDeleteTemplate
        )
    } else if (!hasActiveSession) {
        FitButton(
            text = "Create routine",
            onClick = onCreateRoutine,
            modifier = Modifier.fillMaxWidth(),
            style = FitButtonStyle.Secondary
        )
    }

    state.errorMessage?.let { message ->
        FoundationText(
            text = message,
            style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)
        )
    }
}

@Composable
private fun RecentWorkoutSummary(workout: RecentWorkout) {
    FitCard(glow = FitTheme.glow.none) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
            FoundationText("Last session", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
            FoundationMutedText(
                "${workout.exercises.size.countLabel("exercise")} • " +
                    workout.loggedSetCount.countLabel("logged set", "logged sets")
            )
            workout.exercises.take(3).forEach { exercise ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FoundationText(
                        text = exercise.name,
                        modifier = Modifier.weight(1f),
                        style = FitTheme.type.body.copy(color = FitTheme.colors.onSurface)
                    )
                    FoundationMutedText(exercise.loggedSetCount.countLabel("set", "sets"))
                }
            }
            if (workout.exercises.size > 3) {
                FoundationMutedText("+${workout.exercises.size - 3} more")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutRoutineList(
    state: WorkoutHomeState,
    hasActiveSession: Boolean,
    onStartRoutine: (FoundationId) -> Unit,
    onCreateRoutine: () -> Unit,
    onEditRoutine: (FoundationId) -> Unit,
    onRequestDeleteTemplate: (FoundationId) -> Unit,
    onCancelDeleteTemplate: () -> Unit,
    onConfirmDeleteTemplate: () -> Unit
) {
    FitCard(glow = FitTheme.glow.none) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FoundationText("Your routines", modifier = Modifier.weight(1f), style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                FoundationTextAction("New", onClick = onCreateRoutine)
            }
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
                state.templates.forEach { template ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
                    ) {
                        FoundationText(template.name, style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                        FoundationMutedText(
                            "${template.exerciseCount.countLabel("exercise")} • " +
                                template.setTargetCount.countLabel("planned set", "planned sets")
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                            verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
                        ) {
                            if (!hasActiveSession) {
                                FoundationTextAction("Start", onClick = { onStartRoutine(template.templateId) })
                            }
                            FoundationTextAction("Edit", onClick = { onEditRoutine(template.templateId) })
                            FoundationTextAction("Delete", onClick = { onRequestDeleteTemplate(template.templateId) })
                        }
                    }
                }
            }
            state.pendingDeleteTemplate?.let { template ->
                Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
                    FoundationText("Delete template?", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                    FoundationMutedText(template.name)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FitButton(
                            text = "Cancel",
                            onClick = onCancelDeleteTemplate,
                            modifier = Modifier.weight(1f),
                            style = FitButtonStyle.Secondary
                        )
                        FitButton(
                            text = "Delete",
                            onClick = onConfirmDeleteTemplate,
                            modifier = Modifier.weight(1f),
                            style = FitButtonStyle.Primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutHomeActionDock(
    state: WorkoutHomeState,
    onStartEmpty: () -> Unit,
    onRepeatWorkout: (FoundationId) -> Unit
) {
    val lastWorkout = state.latestCompletedWorkout
    val startLabel = if (lastWorkout == null) "Start workout" else "Start empty workout"
    val repeatLabel = if (LocalDensity.current.fontScale >= 1.3f) "Repeat workout" else "Repeat last workout"
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = FitTheme.spacing.sm, bottom = FitTheme.spacing.sm),
        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
    ) {
        if (lastWorkout != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)
            ) {
                BasicText(
                    text = lastWorkout.title,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = FitTheme.type.caption.copy(color = FitTheme.colors.onSurfaceMuted)
                )
                FoundationMutedText(lastWorkout.dateLabel)
            }
            FitStartButton(
                text = repeatLabel,
                onClick = { onRepeatWorkout(lastWorkout.workoutId) },
                modifier = Modifier.fillMaxWidth().foundationTouchTarget("Repeat last workout")
            )
            FitButton(
                text = startLabel,
                onClick = onStartEmpty,
                modifier = Modifier.fillMaxWidth(),
                style = FitButtonStyle.Secondary
            )
        } else {
            FitStartButton(
                text = startLabel,
                onClick = onStartEmpty,
                modifier = Modifier.fillMaxWidth().foundationTouchTarget(startLabel)
            )
        }
    }
}

@Composable
internal fun FullAccessRequiredDialog(
    access: ProfileFullAccessStatus,
    onPurchaseLifetimeUnlock: () -> Unit,
    onRestorePurchases: () -> Unit,
    onRetryStoreOffer: () -> Unit,
    onDismiss: () -> Unit
) {
    FitDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState())
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
            FoundationText("You've used your free workouts.", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
            FoundationMutedText("Unlock unlimited workout logging forever.")
            FullAccessPurchaseOptions(access, onPurchaseLifetimeUnlock, onRestorePurchases, onRetryStoreOffer)
            FitButton(
                text = "Not now",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                style = FitButtonStyle.Secondary
            )
        }
    }
}
