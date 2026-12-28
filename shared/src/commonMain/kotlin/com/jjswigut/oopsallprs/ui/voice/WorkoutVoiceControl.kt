package com.jjswigut.oopsallprs.ui.voice

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.jjswigut.oopsallprs.domain.model.FoundationId
import com.jjswigut.oopsallprs.domain.model.MeasureKind
import com.jjswigut.oopsallprs.domain.model.MeasureSpec
import com.jjswigut.oopsallprs.domain.model.WeightUnit
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.component.FitDialog
import com.jjswigut.oopsallprs.ds.component.FitIconButton
import com.jjswigut.oopsallprs.ds.component.FitTextField
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText
import com.jjswigut.oopsallprs.ui.workout.displayLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun WorkoutVoiceControl(
    workoutId: FoundationId,
    input: WorkoutVoiceInput,
    commands: WorkoutVoiceCommands,
    weightUnit: WeightUnit,
    onWorkoutChanged: suspend () -> Unit
) = key(workoutId, input) {
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<Job?>(null) }
    var stage by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<VoiceCommandResult?>(null) }
    var transcript by remember { mutableStateOf<String?>(null) }
    var receipt by remember { mutableStateOf<String?>(null) }
    var canDownload by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var measurementFeedback by remember { mutableStateOf<String?>(null) }

    fun close() {
        if (applying) return
        task?.cancel()
        task = null
        result = null
        stage = null
        transcript = null
        canDownload = false
        measurementFeedback = null
    }

    suspend fun display(outcome: VoiceCommandResult) {
        stage = null
        if (outcome is VoiceCommandResult.Done) {
            result = null
            transcript = null
            receipt = outcome.message
            onWorkoutChanged()
        } else {
            result = outcome
        }
    }

    fun listen() {
        if (task?.isActive == true) return
        receipt = null
        result = null
        transcript = null
        canDownload = false
        stage = "Checking on-device voice…"
        task = scope.launch {
            try {
                val unavailable = input.checkAvailability()
                if (unavailable != null) {
                    canDownload = input.needsModelDownload()
                    display(VoiceCommandResult.Retry(unavailable))
                    return@launch
                }
                stage = "Listening…"
                val capture = input.capture()
                val heard = capture.transcript.trim().take(401)
                if (heard.length !in 1..400) {
                    display(VoiceCommandResult.Retry("Say one short command at a time."))
                    return@launch
                }
                transcript = heard
                stage = understandingVoice
                val command = decodeVoiceCommand(heard, input.interpret(heard))
                if (command == null) {
                    display(VoiceCommandResult.Retry("I couldn’t verify a set command. Try a specific exercise, reps and weight."))
                    return@launch
                }
                if (!input.isForeground()) {
                    close()
                    return@launch
                }
                applying = true
                stage = "Applying command…"
                display(commands.execute(workoutId, command, requireConfirmation = capture.needsConfirmation()))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                stage = null
                result = VoiceCommandResult.Retry(failure.message ?: "Voice couldn’t complete this command. Try again.")
            } finally {
                applying = false
            }
        }
    }

    fun applyChoice(action: suspend () -> VoiceCommandResult) {
        if (task?.isActive == true || !input.isForeground()) return
        applying = true
        result = null
        measurementFeedback = null
        stage = "Applying command…"
        task = scope.launch {
            try {
                display(action())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                display(VoiceCommandResult.Retry("Couldn’t complete the set. Check the active workout before trying again."))
            } finally {
                applying = false
            }
        }
    }

    fun listenForMeasurement(
        outcome: VoiceCommandResult.MissingMeasurements,
        measure: MeasureSpec,
        command: VoiceSetCommand.LogNamed
    ) {
        if (task?.isActive == true || !input.isForeground()) return
        measurementFeedback = null
        stage = "Listening for your answer…"
        task = scope.launch {
            try {
                val capture = input.capture()
                if (!input.isForeground()) {
                    close()
                    return@launch
                }
                val completed = command.withSpokenMeasurement(measure, capture.transcript, weightUnit)
                if (completed == null) {
                    measurementFeedback = "I couldn’t use that answer. Try again or enter the value."
                    return@launch
                }
                applying = true
                stage = "Applying command…"
                display(commands.log(
                    workoutId, outcome.exercise, completed,
                    requireConfirmation = outcome.requireConfirmation || capture.needsConfirmation()
                ))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                measurementFeedback = failure.message ?: "I couldn’t hear your answer. Try again or enter the value."
            } finally {
                stage = null
                applying = false
            }
        }
    }

    LaunchedEffect(receipt) {
        if (receipt != null) {
            delay(6_000)
            receipt = null
        }
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth().heightIn(min = FitTheme.size.controlHeight),
        contentAlignment = Alignment.Center
    ) {
        val fontScale = LocalDensity.current.fontScale
        val showLabel = maxWidth >= 78.dp * fontScale
        FitIconButton(
            onClick = ::listen,
            contentDescription = "Log set by voice",
            modifier = Modifier.fillMaxWidth().heightIn(min = FitTheme.size.controlHeight),
            enabled = task?.isActive != true
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.xs)
            ) {
                WorkoutMicIcon()
                if (showLabel) {
                    FoundationText(
                        "Voice",
                        style = FitTheme.type.label.copy(color = FitTheme.colors.onSurface)
                    )
                }
            }
        }
        receipt?.let { message ->
            val density = LocalDensity.current
            val topInsetPx = WindowInsets.safeDrawing.getTop(density) +
                with(density) { FitTheme.spacing.sm.roundToPx() }
            val receiptPositionProvider = remember(topInsetPx) {
                object : PopupPositionProvider {
                    override fun calculatePosition(
                        anchorBounds: IntRect,
                        windowSize: IntSize,
                        layoutDirection: LayoutDirection,
                        popupContentSize: IntSize
                    ): IntOffset = IntOffset(
                        x = ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0),
                        y = topInsetPx.coerceAtMost((windowSize.height - popupContentSize.height).coerceAtLeast(0))
                    )
                }
            }
            Popup(
                popupPositionProvider = receiptPositionProvider,
                properties = PopupProperties(focusable = false)
            ) {
                FoundationMutedText(
                    message,
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .background(FitTheme.colors.surface, FitTheme.shapes.pillShape)
                        .padding(horizontal = FitTheme.spacing.md, vertical = FitTheme.spacing.xs)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
        }
    }

    if (stage != null || result != null) {
        FitDialog(onDismissRequest = ::close, modifier = Modifier.heightIn(max = 540.dp).verticalScroll(rememberScrollState())) {
            Column(verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md)) {
                FoundationText("Voice log")
                transcript?.let { FoundationMutedText("Heard: $it") }
                stage?.let { status ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    ) {
                        if (status == understandingVoice) VoiceThinkingIndicator()
                        FoundationText(status)
                    }
                }
                when (val outcome = result) {
                    is VoiceCommandResult.MissingMeasurements -> {
                        VoiceMeasurementFields(
                            outcome, weightUnit, enabled = stage == null,
                            onSpeak = { measure, command -> listenForMeasurement(outcome, measure, command) },
                            onLog = { completed -> applyChoice { commands.log(workoutId, outcome.exercise, completed) } }
                        )
                        measurementFeedback?.let {
                            FoundationMutedText(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                    }
                    is VoiceCommandResult.Confirm -> {
                        FoundationText("Confirm what I heard")
                        val command = outcome.command
                        val exercise = outcome.exercise
                        val action = when (command) {
                            VoiceSetCommand.LogCurrent -> "Log current set"
                            VoiceSetCommand.Undo -> "Undo last set"
                            is VoiceSetCommand.LogNamed -> "Log ${exercise?.label ?: command.exercise} · ${command.targetLabel()}"
                        }
                        FitButton(action, onClick = {
                            applyChoice {
                                if (command is VoiceSetCommand.LogNamed && exercise != null) {
                                    commands.log(workoutId, exercise, command)
                                } else {
                                    commands.execute(workoutId, command)
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth())
                        FitButton("Try again", ::listen, style = FitButtonStyle.Secondary)
                    }
                    is VoiceCommandResult.Retry -> {
                        FoundationText(outcome.message)
                        if (canDownload) {
                            FitButton("Download voice model", onClick = {
                                canDownload = false
                                stage = "Preparing the on-device model…"
                                result = null
                                task = scope.launch {
                                    try {
                                        val error = input.prepareModel()
                                        display(VoiceCommandResult.Retry(error ?: "The voice model is ready. Try your command again."))
                                    } catch (cancel: CancellationException) {
                                        throw cancel
                                    } catch (failure: Exception) {
                                        display(VoiceCommandResult.Retry(failure.message ?: "The voice model couldn’t download."))
                                    }
                                }
                            })
                        } else {
                            FoundationMutedText("Try “Dumbbell squat, 10 reps at 25 pounds” or “Log set.”")
                            FitButton("Try again", ::listen)
                        }
                    }
                    is VoiceCommandResult.Choose -> {
                        FoundationText(when {
                            outcome.options.isEmpty() -> "Exercise not found"
                            outcome.options.size == 1 -> "Did you mean this exercise?"
                            else -> "Which exercise did you mean?"
                        })
                        FoundationMutedText("${outcome.command.exercise} · ${outcome.command.targetLabel()}")
                        outcome.options.forEach { choice ->
                            FitButton(choice.label, onClick = {
                                applyChoice { commands.log(workoutId, choice, outcome.command, outcome.requireConfirmation) }
                            }, modifier = Modifier.fillMaxWidth(), style = FitButtonStyle.Secondary)
                        }
                        if (outcome.canCreate) {
                            FitButton("Create ${outcome.command.exercise} and log", onClick = {
                                applyChoice { commands.createAndLog(workoutId, outcome.command) }
                            }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    else -> Unit
                }
                if (!applying) {
                    FitButton(if (stage == null) "Close" else "Cancel", ::close, style = FitButtonStyle.Secondary)
                }
            }
        }
    }
}

@Composable
private fun VoiceMeasurementFields(
    outcome: VoiceCommandResult.MissingMeasurements,
    weightUnit: WeightUnit,
    enabled: Boolean,
    onSpeak: (MeasureSpec, VoiceSetCommand.LogNamed) -> Unit,
    onLog: (VoiceSetCommand.LogNamed) -> Unit
) {
    var values by remember(outcome) { mutableStateOf(emptyMap<MeasureKind, String>()) }
    FoundationText(outcome.exercise.label)
    FoundationMutedText("Already heard ${outcome.command.targetLabel()}")
    outcome.measures.forEach { measure ->
        val label = when (measure.kind) {
            MeasureKind.REPETITIONS -> "How many reps?"
            MeasureKind.LOAD -> "How much ${requireNotNull(measure.loadRole).displayLabel(weightUnit).lowercase()}?"
            MeasureKind.DURATION -> "How long (seconds)?"
            MeasureKind.DISTANCE -> "How far (meters)?"
        }
        FoundationText(label)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitTheme.spacing.sm)) {
            FitTextField(
                value = values[measure.kind].orEmpty(),
                onValueChange = { values = values + (measure.kind to it) },
                modifier = Modifier.weight(1f),
                placeholder = label,
                keyboardOptions = KeyboardOptions(
                    keyboardType = when (measure.kind) {
                        MeasureKind.LOAD, MeasureKind.DISTANCE -> KeyboardType.Decimal
                        MeasureKind.REPETITIONS, MeasureKind.DURATION -> KeyboardType.Number
                    }
                )
            )
            FitIconButton(
                onClick = {
                    val pending = outcome.measures.fold(outcome.command) { command, field ->
                        if (field == measure) command
                        else command.withMeasurement(field, values[field.kind].orEmpty(), weightUnit) ?: command
                    }
                    onSpeak(measure, pending)
                },
                contentDescription = "Answer by voice. $label",
                enabled = enabled
            ) { WorkoutMicIcon() }
        }
    }
    val completed = outcome.measures.fold<MeasureSpec, VoiceSetCommand.LogNamed?>(outcome.command) { command, measure ->
        command?.withMeasurement(measure, values[measure.kind].orEmpty(), weightUnit)
    }
    FitButton("Log set", onClick = { completed?.let(onLog) }, enabled = enabled && completed != null, modifier = Modifier.fillMaxWidth())
}

private const val understandingVoice = "Understanding your command…"

@Composable
private fun VoiceThinkingIndicator() {
    val accent = FitTheme.colors.accent
    val transition = rememberInfiniteTransition(label = "Voice processing")
    val angle = transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1000, easing = LinearEasing)),
        label = "Voice processing arc"
    )
    Canvas(Modifier.size(18.dp)) {
        val stroke = 2.dp.toPx()
        val inset = Offset(stroke / 2, stroke / 2)
        val arcSize = Size(size.width - stroke, size.height - stroke)
        drawCircle(accent.copy(alpha = 0.2f), radius = arcSize.minDimension / 2, style = Stroke(stroke))
        drawArc(accent, angle.value, 115f, false, inset, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        drawCircle(accent, radius = stroke)
    }
}

@Composable
private fun WorkoutMicIcon() {
    val color = FitTheme.colors.onSurface
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 1.7.dp.toPx()
        drawRoundRect(color, Offset(w * .37f, h * .08f), Size(w * .26f, h * .54f), CornerRadius(w * .13f))
        drawArc(
            color, 0f, 180f, false,
            Offset(w * .23f, h * .31f), Size(w * .54f, h * .48f),
            style = Stroke(stroke, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(w * .5f, h * .79f), Offset(w * .5f, h * .93f), stroke, StrokeCap.Round)
        drawLine(color, Offset(w * .34f, h * .93f), Offset(w * .66f, h * .93f), stroke, StrokeCap.Round)
    }
}
