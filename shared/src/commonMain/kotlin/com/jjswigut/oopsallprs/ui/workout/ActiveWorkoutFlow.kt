package com.jjswigut.oopsallprs.ui.workout

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.Effort
import com.jjswigut.oopsallprs.domain.model.EffortKind
import com.jjswigut.oopsallprs.domain.model.WeightKg
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.component.FitCard
import com.jjswigut.oopsallprs.ds.component.FitDialog
import com.jjswigut.oopsallprs.ds.component.FitIconButton
import com.jjswigut.oopsallprs.ds.component.FitListRow
import com.jjswigut.oopsallprs.ds.component.FitSegmentedControl
import com.jjswigut.oopsallprs.ds.component.FitToggle
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationTextAction
import com.jjswigut.oopsallprs.ui.progress.toProgressPrRow
import kotlinx.coroutines.delay

@Composable
fun ActiveWorkoutFlow(
    state: ActiveWorkoutState,
    onAddExercise: () -> Unit,
    onLogSet: (FoundationId) -> Unit,
    onDraftRepsChange: (FoundationId, Int?) -> Unit,
    onDraftWeightChange: (FoundationId, WeightKg?) -> Unit,
    onDraftWeightInputChange: (FoundationId, MeasureInputUpdate<WeightKg>) -> Unit,
    onDraftDurationChange: (FoundationId, Long?) -> Unit,
    onDraftDistanceChange: (FoundationId, Double?) -> Unit,
    onDraftDistanceInputChange: (FoundationId, MeasureInputUpdate<Double>) -> Unit,
    onDraftEffortChange: (FoundationId, MeasureInputUpdate<Effort>) -> Unit,
    onDraftTimerToggle: (FoundationId) -> Unit,
    onDraftTimerTargetChange: (FoundationId, Long?) -> Unit,
    onStartRecovery: () -> Unit,
    onCancelRecovery: () -> Unit,
    onBeginEditSet: (FoundationId) -> Unit,
    onEditRepsChange: (Int?) -> Unit,
    onEditWeightChange: (WeightKg?) -> Unit,
    onEditWeightInputChange: (MeasureInputUpdate<WeightKg>) -> Unit,
    onEditDurationChange: (Long?) -> Unit,
    onEditDistanceChange: (Double?) -> Unit,
    onEditDistanceInputChange: (MeasureInputUpdate<Double>) -> Unit,
    onEditEffortChange: (MeasureInputUpdate<Effort>) -> Unit,
    onSaveEditedSet: () -> Unit,
    onCancelEditSet: () -> Unit,
    onDeleteSet: (FoundationId) -> Unit,
    onUndoLastSet: () -> Unit,
    onRequestDiscard: () -> Unit,
    onCancelDiscard: () -> Unit,
    onConfirmDiscard: () -> Unit,
    onRequestFinish: () -> Unit,
    onCancelFinish: () -> Unit,
    onConfirmFinish: (FoundationId) -> Unit,
    onTimerTick: () -> Unit,
    onAdjustActiveRest: (Int) -> Unit,
    onSkipActiveRest: () -> Unit,
    onAdjustExerciseRest: (FoundationId, Int) -> Unit,
    onToggleExerciseRest: (FoundationId) -> Unit,
    onTrackAddedWeightChange: (FoundationId, Boolean) -> Unit,
    onTrackEffortChange: (FoundationId, Boolean) -> Unit,
    onEffortKindChange: (FoundationId, EffortKind) -> Unit,
    onSaveConfigurationAsDefault: (FoundationId) -> Unit,
    onGroupCircuit: (List<FoundationId>) -> Unit,
    onUngroupCircuit: (FoundationId) -> Unit,
    onAdjustCircuitRounds: (FoundationId, Int) -> Unit,
    onFocusExercise: (FoundationId) -> Unit,
    onShowExerciseOverview: () -> Unit,
    onDismiss: () -> Unit,
    weightUnit: WeightUnit = WeightUnit.KILOGRAMS,
    weightStepAmount: Double = weightStep(weightUnit),
    modifier: Modifier = Modifier,
    voiceControl: (@Composable () -> Unit)? = null
) {
    val hasRunningTimedDraft = state.workout?.exerciseBlocks.orEmpty().any { it.draft.isTimerRunning }
    val currentVoiceControl = rememberUpdatedState(voiceControl)
    val movableVoiceControl = remember(state.workout?.workoutId) {
        movableContentOf { currentVoiceControl.value?.invoke() }
    }
    val shouldTick = state.workout?.isTimerStarted == true ||
        state.workout?.activeRest != null ||
        hasRunningTimedDraft
    LaunchedEffect(state.workout?.workoutId, shouldTick) {
        if (!shouldTick) return@LaunchedEffect
        while (true) {
            delay(1_000)
            onTimerTick()
        }
    }
    val current = state.workout
    current?.activeRecovery?.let { recovery ->
        val activity = current.exerciseBlocks.firstOrNull { it.exerciseInstanceId == recovery.exerciseInstanceId }
        val origin = current.exerciseBlocks.firstOrNull { it.exerciseInstanceId == recovery.originExerciseInstanceId }
        if (activity != null && origin != null) {
            RecoveryActivity(
                activity = activity,
                origin = origin.displayName,
                rest = current.activeRest,
                error = state.errorMessage,
                onDurationChange = { onDraftDurationChange(activity.exerciseInstanceId, it) },
                onTimerToggle = { onDraftTimerToggle(activity.exerciseInstanceId) },
                onTargetChange = { onDraftTimerTargetChange(activity.exerciseInstanceId, it) },
                onLog = { onLogSet(activity.exerciseInstanceId) },
                onCancel = onCancelRecovery,
                modifier = modifier
            )
            return
        }
    }
    val displayWeightStep = weightStepAmount
    var isOrganizerOpen by remember(state.workout?.workoutId) { mutableStateOf(false) }
    var settingsExerciseId by remember(state.workout?.workoutId) { mutableStateOf<FoundationId?>(null) }
    var recordsExerciseId by remember(state.workout?.workoutId) { mutableStateOf<FoundationId?>(null) }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FoundationMutedText(
                    state.workout?.let { workout ->
                        workoutElapsedLabel(workout.isTimerStarted, workout.elapsedMillis)
                    }.orEmpty()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
                    state.workout?.takeIf { it.exerciseBlocks.size >= 2 }?.let {
                        FoundationTextAction("Organize", onClick = { isOrganizerOpen = true })
                    }
                    val topAction = activeWorkoutTopAction(
                        isExerciseOverviewVisible = state.isExerciseOverviewVisible,
                        hasExercises = state.workout?.exerciseBlocks?.isNotEmpty() == true
                    )
                    FoundationTextAction(
                        topAction.label,
                        if (topAction == ActiveWorkoutTopAction.SHOW_EXERCISES) onShowExerciseOverview else onDismiss
                    )
                }
            }
            state.workout?.let { workout ->
                if (workout.exerciseBlocks.isEmpty()) {
                    FitCard(modifier = Modifier.fillMaxWidth(), glow = FitTheme.glow.none) {
                        FoundationText("Your workout is ready")
                        FoundationMutedText("Add your first exercise when you're ready.")
                    }
                }
                workoutTimerStartHint(
                    hasExercises = workout.exerciseBlocks.isNotEmpty(),
                    isTimerStarted = workout.isTimerStarted
                )?.let { hint -> FoundationMutedText(hint) }
                workout.exerciseBlockGroups().forEach { group ->
                    if (group.isGrouped) {
                        ExerciseBlockGroupCard(
                            group = group,
                            modifier = Modifier.fillMaxWidth(),
                            focusedExerciseId = workout.focus?.exerciseInstanceId
                                ?.takeUnless { state.isExerciseOverviewVisible },
                            weightUnit = weightUnit,
                            onFocus = onFocusExercise,
                            onSettings = { settingsExerciseId = it },
                            onEditSet = onBeginEditSet,
                            onDeleteSet = onDeleteSet
                        )
                    } else {
                        group.blocks.firstOrNull()?.let { block ->
                            ExerciseBlock(
                                block = block,
                                modifier = Modifier.fillMaxWidth(),
                                isFocused = !state.isExerciseOverviewVisible &&
                                    workout.focus?.exerciseInstanceId == block.exerciseInstanceId,
                                weightUnit = weightUnit,
                                onFocus = { onFocusExercise(block.exerciseInstanceId) },
                                onSettings = { settingsExerciseId = it },
                                onEditSet = onBeginEditSet,
                                onDeleteSet = onDeleteSet
                            )
                        }
                    }
                }
            } ?: FitCard(modifier = Modifier.fillMaxWidth(), glow = FitTheme.glow.none) {
                FoundationText("No active workout loaded")
                FoundationMutedText("Return to Train and start or resume a workout.")
            }
            state.errorMessage?.let { message ->
                FoundationText(
                    text = message,
                    style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)
                )
            }
        }

        state.workout?.let { workout ->
            ActiveWorkoutBottomBar(
                state = state,
                workout = workout,
                voiceControl = voiceControl?.let { movableVoiceControl },
                onAddExercise = onAddExercise,
                onLogSet = onLogSet,
                onDraftRepsChange = onDraftRepsChange,
                onDraftWeightChange = onDraftWeightChange,
                onDraftWeightInputChange = onDraftWeightInputChange,
                onDraftDurationChange = onDraftDurationChange,
                onDraftDistanceChange = onDraftDistanceChange,
                onDraftDistanceInputChange = onDraftDistanceInputChange,
                onDraftEffortChange = onDraftEffortChange,
                onDraftTimerToggle = onDraftTimerToggle,
                onDraftTimerTargetChange = onDraftTimerTargetChange,
                onStartRecovery = onStartRecovery,
                onEditRepsChange = onEditRepsChange,
                onEditWeightChange = onEditWeightChange,
                onEditWeightInputChange = onEditWeightInputChange,
                onEditDurationChange = onEditDurationChange,
                onEditDistanceChange = onEditDistanceChange,
                onEditDistanceInputChange = onEditDistanceInputChange,
                onEditEffortChange = onEditEffortChange,
                onSaveEditedSet = onSaveEditedSet,
                onCancelEditSet = onCancelEditSet,
                onUndoLastSet = onUndoLastSet,
                onRequestDiscard = onRequestDiscard,
                onCancelDiscard = onCancelDiscard,
                onConfirmDiscard = onConfirmDiscard,
                onRequestFinish = onRequestFinish,
                onCancelFinish = onCancelFinish,
                onConfirmFinish = onConfirmFinish,
                onAdjustActiveRest = onAdjustActiveRest,
                onSkipActiveRest = onSkipActiveRest,
                onFocusExercise = onFocusExercise,
                onShowRecords = { recordsExerciseId = it },
                showExerciseOverview = state.isExerciseOverviewVisible,
                weightUnit = weightUnit,
                weightStepAmount = displayWeightStep,
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        // Keep the overview reachable when the logging controls grow or the IME opens.
                        val maxPanelHeight = if (constraints.hasBoundedHeight) {
                            val overviewSpace = minOf(160.dp.roundToPx(), (constraints.maxHeight * 0.4f).toInt())
                            (constraints.maxHeight - overviewSpace).coerceAtLeast(constraints.minHeight)
                        } else {
                            constraints.maxHeight
                        }
                        val panel = measurable.measure(constraints.copy(maxHeight = maxPanelHeight))
                        layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
                    }
                    // Anchor the log and finish actions at the bottom even when the card overflows.
                    .verticalScroll(rememberScrollState(), reverseScrolling = true)
            )
        }
    }

    state.workout?.takeIf { isOrganizerOpen }?.let { workout ->
        ActiveCircuitOrganizerDialog(
            blocks = workout.exerciseBlocks,
            onCreateCircuit = onGroupCircuit,
            onUngroup = onUngroupCircuit,
            onAdjustCircuitRounds = onAdjustCircuitRounds,
            onDismiss = { isOrganizerOpen = false }
        )
    }

    state.workout?.exerciseBlocks
        ?.firstOrNull { it.exerciseInstanceId == settingsExerciseId }
        ?.let { block ->
            ExerciseSettingsDialog(
                block = block,
                onDecreaseRest = { onAdjustExerciseRest(block.exerciseInstanceId, -30) },
                onIncreaseRest = { onAdjustExerciseRest(block.exerciseInstanceId, 30) },
                onToggleRest = { onToggleExerciseRest(block.exerciseInstanceId) },
                onTrackAddedWeightChange = { onTrackAddedWeightChange(block.exerciseInstanceId, it) },
                onTrackEffortChange = { onTrackEffortChange(block.exerciseInstanceId, it) },
                onEffortKindChange = { onEffortKindChange(block.exerciseInstanceId, it) },
                onSaveAsDefault = { onSaveConfigurationAsDefault(block.exerciseInstanceId) },
                onDismiss = { settingsExerciseId = null }
            )
        }

    state.workout?.exerciseBlocks
        ?.firstOrNull { it.exerciseInstanceId == recordsExerciseId }
        ?.let { block ->
            val records = latestWorkoutRecords(state.personalRecords, block.exerciseCatalogId)
                .map { it.toProgressPrRow(block.displayName, weightUnit) }
            FitDialog(onDismissRequest = { recordsExerciseId = null }) {
                Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
                    FoundationText(block.displayName, style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface))
                    FoundationMutedText("Best before this workout")
                    if (records.isEmpty()) {
                        FoundationMutedText("No records for this exercise yet.")
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)
                        ) {
                            items(records, key = { it.recordId.value }) { record ->
                                Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                                    FoundationText(record.kindLabel, style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                                    FoundationMutedText("${record.valueLabel} • ${record.achievedDateLabel}")
                                }
                            }
                        }
                    }
                    FitButton(
                        text = "Done",
                        onClick = { recordsExerciseId = null },
                        modifier = Modifier.fillMaxWidth(),
                        style = FitButtonStyle.Primary
                    )
                }
            }
        }
}

internal enum class ActiveWorkoutTopAction(val label: String) {
    SHOW_EXERCISES("Exercises"),
    CLOSE_WORKOUT("Close workout")
}

internal fun activeWorkoutTopAction(
    isExerciseOverviewVisible: Boolean,
    hasExercises: Boolean
): ActiveWorkoutTopAction =
    if (hasExercises && !isExerciseOverviewVisible) {
        ActiveWorkoutTopAction.SHOW_EXERCISES
    } else {
        ActiveWorkoutTopAction.CLOSE_WORKOUT
    }

@Composable
private fun ExerciseSettingsDialog(
    block: ExerciseBlockState,
    onDecreaseRest: () -> Unit,
    onIncreaseRest: () -> Unit,
    onToggleRest: () -> Unit,
    onTrackAddedWeightChange: (Boolean) -> Unit,
    onTrackEffortChange: (Boolean) -> Unit,
    onEffortKindChange: (EffortKind) -> Unit,
    onSaveAsDefault: () -> Unit,
    onDismiss: () -> Unit
) {
    FitDialog(onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationText(
                    text = block.displayName,
                    style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
                )
                FoundationMutedText("Exercise settings")
            }

            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationMutedText("Auto rest")
                FoundationText(
                    text = if (block.rest.isEnabled) formatRest(block.rest.durationSeconds * 1_000L) else "Off",
                    style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FitButton(text = "-30", onClick = onDecreaseRest, modifier = Modifier.weight(1f), style = FitButtonStyle.Secondary)
                FitButton(text = "+30", onClick = onIncreaseRest, modifier = Modifier.weight(1f), style = FitButtonStyle.Secondary)
                FitButton(
                    text = if (block.rest.isEnabled) "Turn off" else "Turn on",
                    onClick = onToggleRest,
                    modifier = Modifier.weight(1f),
                    style = FitButtonStyle.Secondary
                )
            }

            if (block.isBodyweight) {
                SettingToggleRow(
                    label = "Track added weight",
                    helper = "Show an optional added-weight field for this workout.",
                    checked = block.tracksAddedWeight,
                    onCheckedChange = onTrackAddedWeightChange
                )
            }

            SettingToggleRow(
                label = "Track effort",
                helper = null,
                checked = block.effortKind != null,
                onCheckedChange = onTrackEffortChange
            )
            block.effortKind?.let { selected ->
                val kinds = listOf(EffortKind.RIR, EffortKind.RPE, EffortKind.FAILURE_OUTCOME)
                FitSegmentedControl(
                    options = listOf("RIR", "RPE", "Failure"),
                    selectedIndex = kinds.indexOf(selected).coerceAtLeast(0),
                    onSelect = { onEffortKindChange(kinds[it]) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (block.canSaveConfigurationAsDefault) {
                Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                    FitButton(
                        text = "Save as default",
                        onClick = onSaveAsDefault,
                        modifier = Modifier.fillMaxWidth(),
                        style = FitButtonStyle.Secondary
                    )
                    FoundationMutedText("Use this setting for future workouts. Existing routines won't change.")
                }
            }

            FitButton(
                text = "Done",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                style = FitButtonStyle.Primary
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    label: String,
    helper: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
            FoundationText(label, style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
            helper?.let { FoundationMutedText(it) }
        }
        FitToggle(
            checked = checked,
            onCheckedChange = onCheckedChange,
            label = label
        )
    }
}

@Composable
private fun ActiveCircuitOrganizerDialog(
    blocks: List<ExerciseBlockState>,
    onCreateCircuit: (List<FoundationId>) -> Unit,
    onUngroup: (FoundationId) -> Unit,
    onAdjustCircuitRounds: (FoundationId, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedIds by remember(blocks.map { it.exerciseInstanceId }) { mutableStateOf<Set<FoundationId>>(emptySet()) }
    val selectedBlocks = blocks.filter { it.exerciseInstanceId in selectedIds }
    val canCreateCircuit = selectedBlocks.size >= 2 && blocks.isAdjacentSelection(selectedIds)
    val selectedGroupedBlock = selectedBlocks.firstOrNull { it.groupId != null }

    FitDialog(onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationText(
                    text = "Organize workout",
                    style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
                )
                FoundationMutedText("Select adjacent exercises to create a circuit while you log.")
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
            ) {
                items(blocks, key = { it.exerciseInstanceId.value }) { block ->
                    val isSelected = block.exerciseInstanceId in selectedIds
                    OrganizerExerciseRow(
                        block = block,
                        isSelected = isSelected,
                        onClick = {
                            selectedIds = if (isSelected) {
                                selectedIds - block.exerciseInstanceId
                            } else {
                                selectedIds + block.exerciseInstanceId
                            }
                        }
                    )
                }
            }

            selectedGroupedBlock?.let { block ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FoundationMutedText(block.groupSummary().orEmpty(), modifier = Modifier.weight(1f))
                    OrganizerSymbolButton(
                        symbol = "-",
                        contentDescription = "Decrease rounds",
                        onClick = { onAdjustCircuitRounds(block.exerciseInstanceId, -1) }
                    )
                    OrganizerSymbolButton(
                        symbol = "+",
                        contentDescription = "Increase rounds",
                        onClick = { onAdjustCircuitRounds(block.exerciseInstanceId, 1) }
                    )
                }
            }

            if (selectedBlocks.size >= 2 && !canCreateCircuit) {
                FoundationText(
                    text = "Select adjacent exercises to create a circuit.",
                    style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FitButton(
                    text = "Close",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    style = FitButtonStyle.Secondary
                )
                selectedGroupedBlock?.let { block ->
                    FitIconButton(
                        onClick = {
                            onUngroup(block.exerciseInstanceId)
                            selectedIds = emptySet()
                        },
                        contentDescription = "Ungroup"
                    ) {
                        BrokenLinkIcon()
                    }
                }
                FitButton(
                    text = "Create circuit",
                    onClick = {
                        onCreateCircuit(blocks.filter { it.exerciseInstanceId in selectedIds }.map { it.exerciseInstanceId })
                        selectedIds = emptySet()
                    },
                    modifier = Modifier.weight(1f),
                    enabled = canCreateCircuit,
                    style = FitButtonStyle.Primary
                )
            }
        }
    }
}

@Composable
private fun OrganizerExerciseRow(
    block: ExerciseBlockState,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val selectedModifier = if (isSelected) {
        Modifier.background(
            color = FitTheme.colors.accent.copy(alpha = 0.14f),
            shape = FitTheme.shapes.mediumShape
        )
    } else {
        Modifier
    }
    val titleColor = if (isSelected) FitTheme.colors.accent else FitTheme.colors.onSurface

    FitListRow(
        modifier = selectedModifier,
        onClick = onClick
    ) {
        Column(modifier = Modifier.weight(1f)) {
            FoundationText(
                text = block.displayName,
                style = FitTheme.type.label.copy(color = titleColor)
            )
            FoundationMutedText(
                listOfNotNull(
                    block.groupSummary(),
                    when (block.loggingMode) {
                        com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode.TIMED -> "Timed"
                        com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode.BODYWEIGHT -> "Bodyweight"
                        com.jjswigut.oopsallprs.domain.model.ExerciseLoggingMode.WEIGHTED -> "Weighted"
                    }
                ).joinToString(" • ")
            )
        }
    }
}

@Composable
private fun OrganizerSymbolButton(
    symbol: String,
    contentDescription: String,
    onClick: () -> Unit
) {
    FitIconButton(
        onClick = onClick,
        contentDescription = contentDescription
    ) {
        FoundationText(
            text = symbol,
            style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
        )
    }
}

@Composable
private fun BrokenLinkIcon(modifier: Modifier = Modifier) {
    val color = FitTheme.colors.onSurface
    Canvas(modifier = modifier.size(20.dp)) {
        val strokeWidth = 2.dp.toPx()
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        val linkHeight = size.height * 0.38f
        val linkWidth = size.width * 0.42f
        val linkTop = (size.height - linkHeight) / 2f
        val corner = CornerRadius(linkHeight / 2f, linkHeight / 2f)

        drawRoundRect(
            color = color,
            topLeft = Offset(0f, linkTop),
            size = Size(linkWidth, linkHeight),
            cornerRadius = corner,
            style = stroke
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(size.width - linkWidth, linkTop),
            size = Size(linkWidth, linkHeight),
            cornerRadius = corner,
            style = stroke
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.45f, size.height * 0.22f),
            end = Offset(size.width * 0.36f, size.height * 0.02f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.55f, size.height * 0.78f),
            end = Offset(size.width * 0.64f, size.height * 0.98f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

private fun List<ExerciseBlockState>.isAdjacentSelection(selectedIds: Set<FoundationId>): Boolean {
    if (selectedIds.size < 2) return false
    val positions = mapIndexedNotNull { index, block ->
        index.takeIf { block.exerciseInstanceId in selectedIds }
    }
    return positions == (positions.first()..positions.last()).toList()
}

private fun ExerciseBlockState.groupSummary(): String? {
    val label = groupLabel ?: return null
    val rounds = groupRounds ?: return label
    return "$label x$rounds"
}

@Composable
private fun ActiveWorkoutBottomBar(
    state: ActiveWorkoutState,
    workout: ActiveWorkoutView,
    voiceControl: (@Composable () -> Unit)?,
    onAddExercise: () -> Unit,
    onLogSet: (FoundationId) -> Unit,
    onDraftRepsChange: (FoundationId, Int?) -> Unit,
    onDraftWeightChange: (FoundationId, WeightKg?) -> Unit,
    onDraftWeightInputChange: (FoundationId, MeasureInputUpdate<WeightKg>) -> Unit,
    onDraftDurationChange: (FoundationId, Long?) -> Unit,
    onDraftDistanceChange: (FoundationId, Double?) -> Unit,
    onDraftDistanceInputChange: (FoundationId, MeasureInputUpdate<Double>) -> Unit,
    onDraftEffortChange: (FoundationId, MeasureInputUpdate<Effort>) -> Unit,
    onDraftTimerToggle: (FoundationId) -> Unit,
    onDraftTimerTargetChange: (FoundationId, Long?) -> Unit,
    onStartRecovery: () -> Unit,
    onEditRepsChange: (Int?) -> Unit,
    onEditWeightChange: (WeightKg?) -> Unit,
    onEditWeightInputChange: (MeasureInputUpdate<WeightKg>) -> Unit,
    onEditDurationChange: (Long?) -> Unit,
    onEditDistanceChange: (Double?) -> Unit,
    onEditDistanceInputChange: (MeasureInputUpdate<Double>) -> Unit,
    onEditEffortChange: (MeasureInputUpdate<Effort>) -> Unit,
    onSaveEditedSet: () -> Unit,
    onCancelEditSet: () -> Unit,
    onUndoLastSet: () -> Unit,
    onRequestDiscard: () -> Unit,
    onCancelDiscard: () -> Unit,
    onConfirmDiscard: () -> Unit,
    onRequestFinish: () -> Unit,
    onCancelFinish: () -> Unit,
    onConfirmFinish: (FoundationId) -> Unit,
    onAdjustActiveRest: (Int) -> Unit,
    onSkipActiveRest: () -> Unit,
    onFocusExercise: (FoundationId) -> Unit,
    onShowRecords: (FoundationId) -> Unit,
    showExerciseOverview: Boolean,
    weightUnit: WeightUnit,
    weightStepAmount: Double,
    modifier: Modifier = Modifier
) {
    val canFinishWorkout = workout.exerciseBlocks.any { it.loggedRows.isNotEmpty() }
    val focusedBlock = workout.exerciseBlocks.firstOrNull {
        it.exerciseInstanceId == workout.focus?.exerciseInstanceId
    } ?: workout.exerciseBlocks.firstOrNull()
    var calculatorTarget by remember(workout.workoutId) { mutableStateOf<LoadCalculatorTarget?>(null) }
    var preferredBarWeights by remember(workout.workoutId) { mutableStateOf<Map<WeightUnit, Double>>(emptyMap()) }

    calculatorTarget?.let { target ->
        LoadCalculatorDialog(
            kind = target.kind,
            exerciseName = target.exerciseName,
            weightUnit = weightUnit,
            initialBarWeight = preferredBarWeights[weightUnit] ?: defaultBarbellState(weightUnit).barWeight,
            onBarWeightSelected = { selected ->
                preferredBarWeights = preferredBarWeights + (weightUnit to selected)
            },
            onApply = { weight ->
                onFocusExercise(target.exerciseInstanceId)
                onDraftWeightChange(target.exerciseInstanceId, weight)
                calculatorTarget = null
            },
            onDismiss = { calculatorTarget = null }
        )
    }

    FitCard(
        modifier = modifier,
        glow = FitTheme.glow.none
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
            workout.activeRest?.let { rest ->
                RestTimerPanel(
                    rest = rest,
                    onAddTime = { onAdjustActiveRest(15) },
                    onSubtractTime = { onAdjustActiveRest(-15) },
                    onSkip = onSkipActiveRest
                )
            }

            if (state.isDiscardConfirmationVisible) {
                FoundationText("Discard workout?", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                FoundationMutedText("This permanently removes the active workout and its logged sets from this device. It cannot be undone.")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FitButton(
                        text = "Cancel",
                        onClick = onCancelDiscard,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Secondary
                    )
                    FitButton(
                        text = "Discard workout",
                        onClick = onConfirmDiscard,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Primary
                    )
                }
                return@Column
            }

            if (state.isFinishConfirmationVisible) {
                FoundationText("Finish workout?", style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface))
                FoundationMutedText("This saves the workout to History and closes the active session.")
                state.errorMessage?.let { message ->
                    FoundationText(message, style = FitTheme.type.caption.copy(color = FitTheme.colors.danger))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FitButton(
                        text = "Cancel",
                        onClick = onCancelFinish,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Secondary
                    )
                    FitButton(
                        text = "Finish workout",
                        onClick = { onConfirmFinish(workout.workoutId) },
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Primary
                    )
                }
                return@Column
            }

            state.editDraft?.let { edit ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
                ) {
                    FoundationMutedText("Editing")
                    FoundationText(
                        text = edit.exerciseName,
                        style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                    )
                }
                SetRow(
                    draft = edit.rowDraft,
                    onRepsChange = onEditRepsChange,
                    onWeightChange = onEditWeightChange,
                    onWeightInputChange = onEditWeightInputChange,
                    onDurationChange = onEditDurationChange,
                    onDistanceChange = onEditDistanceChange,
                    onDistanceInputChange = onEditDistanceInputChange,
                    onEffortChange = onEditEffortChange,
                    onLog = onSaveEditedSet,
                    weightUnit = weightUnit,
                    weightStepAmount = weightStepAmount,
                    showTimerControl = false,
                    actionLabel = "Save changes",
                    pendingLabel = "Saving..."
                )
                FitButton(
                    text = "Cancel edit",
                    onClick = onCancelEditSet,
                    modifier = Modifier.fillMaxWidth(),
                    style = FitButtonStyle.Secondary
                )
                return@Column
            }

            if (showExerciseOverview && workout.exerciseBlocks.isNotEmpty()) {
                FoundationText(
                    text = "Exercises",
                    style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                )
                FoundationMutedText("Choose an exercise to keep logging.")
                PrimaryActionWithVoice("Add exercise", onAddExercise, voiceControl)
                if (canFinishWorkout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FitButton(
                            text = "Discard workout",
                            onClick = onRequestDiscard,
                            modifier = Modifier.weight(1f),
                            style = FitButtonStyle.Secondary
                        )
                        FitButton(
                            text = "Finish workout",
                            onClick = onRequestFinish,
                            modifier = Modifier.weight(1f),
                            style = FitButtonStyle.Secondary
                        )
                    }
                } else {
                    FitButton(
                        text = "Discard workout",
                        onClick = onRequestDiscard,
                        modifier = Modifier.fillMaxWidth(),
                        style = FitButtonStyle.Secondary
                    )
                }
                return@Column
            }

            if (workout.exerciseBlocks.isEmpty()) {
                PrimaryActionWithVoice("Add exercise", onAddExercise, voiceControl)
                FitButton(
                    text = "Discard workout",
                    onClick = onRequestDiscard,
                    modifier = Modifier.fillMaxWidth(),
                    style = FitButtonStyle.Secondary
                )
                return@Column
            }

            focusedBlock?.let { block ->
                LoggingContextHeader(
                    block = block,
                    workout = workout,
                    onShowRecords = { onShowRecords(block.exerciseInstanceId) }
                )
            }
            focusedBlock?.let { block ->
                SetRow(
                    draft = block.draft,
                    onRepsChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftRepsChange(block.exerciseInstanceId, it)
                    },
                    onWeightChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftWeightChange(block.exerciseInstanceId, it)
                    },
                    onWeightInputChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftWeightInputChange(block.exerciseInstanceId, it)
                    },
                    onDurationChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftDurationChange(block.exerciseInstanceId, it)
                    },
                    onDistanceChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftDistanceChange(block.exerciseInstanceId, it)
                    },
                    onDistanceInputChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftDistanceInputChange(block.exerciseInstanceId, it)
                    },
                    onEffortChange = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftEffortChange(block.exerciseInstanceId, it)
                    },
                    onTimerTargetChange = { onDraftTimerTargetChange(block.exerciseInstanceId, it) },
                    onTimerToggle = {
                        onFocusExercise(block.exerciseInstanceId)
                        onDraftTimerToggle(block.exerciseInstanceId)
                    },
                    onLog = {
                        onFocusExercise(block.exerciseInstanceId)
                        onLogSet(block.exerciseInstanceId)
                    },
                    voiceControl = voiceControl,
                    weightStepAmount = weightStepAmount,
                    weightUnit = weightUnit,
                    loadCalculatorKind = block.loadCalculatorKind,
                    onOpenLoadCalculator = block.loadCalculatorKind?.let { kind ->
                        {
                            onFocusExercise(block.exerciseInstanceId)
                            calculatorTarget = LoadCalculatorTarget(block.exerciseInstanceId, block.displayName, kind)
                        }
                    }
                )
            }
            if (state.canUndoLastSet) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FitButton(
                        text = "Undo last set",
                        onClick = onUndoLastSet,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Secondary
                    )
                    if (workout.activeRest?.isComplete == false) {
                        FitButton(
                            text = "Activity during rest",
                            onClick = onStartRecovery,
                            modifier = Modifier.weight(1.25f),
                            style = FitButtonStyle.Secondary
                        )
                    }
                }
            }
            if (canFinishWorkout) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FitButton(
                        text = "Add exercise",
                        onClick = onAddExercise,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Secondary
                    )
                    FitButton(
                        text = "Finish workout",
                        onClick = onRequestFinish,
                        modifier = Modifier.weight(1f),
                        style = FitButtonStyle.Secondary
                    )
                }
            } else {
                FitButton(
                    text = "Add exercise",
                    onClick = onAddExercise,
                    modifier = Modifier.fillMaxWidth(),
                    style = FitButtonStyle.Secondary
                )
            }
        }
    }
}

private data class LoadCalculatorTarget(
    val exerciseInstanceId: FoundationId,
    val exerciseName: String,
    val kind: LoadCalculatorKind
)

@Composable
private fun RecoveryActivity(
    activity: ExerciseBlockState,
    origin: String,
    rest: ActiveRestTimerView?,
    error: String?,
    onDurationChange: (Long?) -> Unit,
    onTimerToggle: () -> Unit,
    onTargetChange: (Long?) -> Unit,
    onLog: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md, Alignment.Bottom)
    ) {
        FoundationText(activity.displayName, style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface))
        FitCard(modifier = Modifier.fillMaxWidth(), glow = FitTheme.glow.none) {
            val remaining = rest?.takeUnless { it.isComplete }?.let { formatRest(it.remainingMillis) }
            FoundationText(if (remaining == null) "$origin · Rest complete" else "$origin · Rest $remaining")
            FoundationMutedText("Log this activity to return to your next set.")
        }
        FitCard(modifier = Modifier.fillMaxWidth(), glow = FitTheme.glow.none) {
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
                SetRow(
                    draft = activity.draft,
                    onRepsChange = {},
                    onWeightChange = {},
                    onDurationChange = onDurationChange,
                    onTimerToggle = onTimerToggle,
                    onTimerTargetChange = onTargetChange,
                    onLog = onLog,
                    actionLabel = "Log and return"
                )
                error?.let { FoundationText(it, style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)) }
                FitButton(
                    text = "Cancel activity",
                    enabled = !activity.draft.isPending,
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                    style = FitButtonStyle.Secondary
                )
            }
        }
    }
}

@Composable
private fun RestTimerPanel(
    rest: ActiveRestTimerView,
    onAddTime: () -> Unit,
    onSubtractTime: () -> Unit,
    onSkip: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                FoundationMutedText("Rest")
                FoundationText(
                    text = if (rest.isComplete) "Done" else formatRest(rest.remainingMillis),
                    style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
                )
            }
            FitButton(text = "-15", onClick = onSubtractTime, style = FitButtonStyle.Secondary)
            FitButton(text = "+15", onClick = onAddTime, style = FitButtonStyle.Secondary)
            FoundationTextAction("Skip", onSkip)
        }
    }
}

internal fun formatElapsed(elapsedMillis: Long): String {
    val totalSeconds = (elapsedMillis / 1_000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

internal fun workoutElapsedLabel(isTimerStarted: Boolean, elapsedMillis: Long): String =
    if (isTimerStarted) formatElapsed(elapsedMillis) else "Starts with first set"

internal fun workoutTimerStartHint(hasExercises: Boolean, isTimerStarted: Boolean): String? =
    if (hasExercises && !isTimerStarted) "The workout timer starts when you log your first set." else null

private fun formatRest(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

@Composable
private fun LoggingContextHeader(
    block: ExerciseBlockState,
    workout: ActiveWorkoutView,
    onShowRecords: () -> Unit
) {
    val circuitLabel = block.groupLabel
    if (circuitLabel == null || block.groupId == null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationMutedText(listOfNotNull("Logging", workout.routineName).joinToString(" • "))
                FoundationText(
                    text = block.displayName,
                    style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                )
            }
            FoundationTextAction("PRs", onClick = onShowRecords)
        }
        return
    }

    val progress = block.circuitProgress
    val round = progress?.round ?: 1
    val rounds = progress?.rounds ?: (block.groupRounds ?: 1)
    val next = workout.nextCircuitBlockAfter(block)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)) {
                FoundationText(
                    text = circuitLabel,
                    style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                )
                FoundationMutedText(
                    listOfNotNull(
                        if (progress?.isComplete == true) "Complete" else "Round $round of $rounds",
                        next?.let { "Next: ${it.displayName}" }
                    ).joinToString(" • ")
                )
                FoundationText(
                    text = block.displayName,
                    style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface)
                )
            }
            FoundationTextAction("PRs", onClick = onShowRecords)
        }
    }
}

private fun ActiveWorkoutView.nextCircuitBlockAfter(block: ExerciseBlockState): ExerciseBlockState? {
    if (block.circuitProgress?.isComplete == true) return null
    val groupId = block.groupId ?: return null
    val grouped = exerciseBlocks.filter { it.groupId == groupId }.sortedBy { it.position.value }
    val index = grouped.indexOfFirst { it.exerciseInstanceId == block.exerciseInstanceId }
    if (index == -1) return null
    return when {
        index < grouped.lastIndex -> grouped[index + 1]
        block.draft.position.value + 1 < (block.groupRounds ?: 1) -> grouped.firstOrNull()
        else -> null
    }
}

private fun ExerciseBlockState.loggingContextLabel(): String {
    val label = groupLabel ?: return "Logging"
    val progress = circuitProgress ?: return label
    return if (progress.isComplete) {
        "$label · complete"
    } else {
        "$label · round ${progress.round} of ${progress.rounds}"
    }
}
