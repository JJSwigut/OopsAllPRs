package com.jjswigut.oopsallprs.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.ds.component.FitCard
import com.jjswigut.oopsallprs.ds.component.FitTextField
import com.jjswigut.oopsallprs.ds.theme.FitTheme
import com.jjswigut.oopsallprs.platform.PlatformBackHandler
import com.jjswigut.oopsallprs.ui.designsystem.FoundationMutedText
import com.jjswigut.oopsallprs.ui.designsystem.FoundationText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun AiWorkoutFlow(
    files: AiWorkoutFiles?,
    onPrepare: suspend () -> String,
    onImport: suspend (String) -> Unit,
    onClose: () -> Unit,
) {
    var prompt by remember { mutableStateOf<String?>(null) }
    var inputRevision by remember { mutableStateOf(0) }
    var importing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var response by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current

    fun acceptResponse(value: String) {
        if (value.length > AiWorkoutFiles.MAX_BYTES || value.encodeToByteArray().size > AiWorkoutFiles.MAX_BYTES) {
            response = ""
            inputRevision++
            error = "Response is too large. The limit is 128 KiB."
            return
        }
        response = value
        error = null
    }

    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        busy = true
        error = null
        notice = null
        job = scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message?.takeIf { it.isNotBlank() } ?: "Something went wrong. Please try again."
            } finally {
                busy = false
            }
        }
    }

    fun goBack() {
        if (busy) {
            job?.cancel()
        } else if (importing) {
            focus.clearFocus()
            importing = false
            error = null
            notice = null
        } else if (prompt != null) {
            prompt = null
            expanded = false
            error = null
            notice = null
        } else {
            onClose()
        }
    }

    PlatformBackHandler(enabled = true, onBack = { goBack() })

    Column(
        modifier = Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(FitTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(FitTheme.spacing.md),
    ) {
        FoundationText("AI workout", style = FitTheme.type.title.copy(color = FitTheme.colors.onSurface))
        when {
            importing -> {
                FoundationText("Bring back your workout")
                FoundationMutedText("Choose workout.json or paste the JSON from your AI. Nothing is saved until you approve the workout.")
                if (files != null) {
                    FitButton(
                        text = "Choose file",
                        onClick = {
                            runAction {
                                val picked = files.pick() ?: return@runAction
                                response = ""
                                inputRevision++
                                onImport(picked)
                            }
                        },
                        enabled = !busy,
                        style = FitButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FoundationText("AI response")
                key(inputRevision) {
                    FitTextField(
                        value = response,
                        onValueChange = { acceptResponse(it) },
                        placeholder = "Paste AI response",
                        singleLine = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp)
                            .testTag("ai-workout-response"),
                    )
                }
                FitButton(
                    text = if (busy) "Working…" else "Review workout",
                    onClick = {
                        focus.clearFocus()
                        runAction { onImport(response) }
                    },
                    enabled = !busy && response.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            prompt != null -> {
                val currentPrompt = prompt.orEmpty()
                FoundationText("Share your prompt")
                FoundationMutedText("Send this file to your AI. Add a goal like “30 minutes with dumbbells” in the same message. Your AI will return workout.json or text you can paste.")
                FitButton(
                    text = "Copy prompt",
                    onClick = {
                        try {
                            clipboard.setText(AnnotatedString(currentPrompt))
                            notice = "Prompt copied."
                            error = null
                        } catch (failure: Exception) {
                            error = "Could not copy the prompt. Open the preview to select its text."
                        }
                    },
                    enabled = !busy,
                    style = FitButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (files != null) {
                    FitButton(
                        text = "Share prompt and history",
                        onClick = { runAction { files.share(currentPrompt) } },
                        enabled = !busy,
                        style = FitButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FitButton(
                    text = "Enter AI response",
                    onClick = { importing = true; notice = null; error = null },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                FitButton(
                    text = if (expanded) "Hide prompt preview" else "Preview full prompt",
                    onClick = { expanded = !expanded },
                    style = FitButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (expanded) {
                    FitCard(glow = FitTheme.glow.none) {
                        Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                            // Bound each text layout even for a long training history.
                            SelectionContainer {
                                Column {
                                    remember(currentPrompt) { currentPrompt.chunked(3000) }.forEach {
                                        FoundationText(it)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            else -> {
                FoundationText("Prepare your prompt")
                FoundationMutedText("Get one workout from an AI you already use. Take the file to your AI, then bring its response back here.")
                FitCard(glow = FitTheme.glow.none) {
                    FoundationMutedText("Preview up to 90 days of dates, exercises, sets and weights. The file stays on this device until you copy or share it. Your AI service can read what you send.")
                }
                FitButton(
                    text = if (busy) "Preparing…" else "Prepare prompt",
                    onClick = { runAction { prompt = onPrepare() } },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
                FoundationMutedText("Already have a workout from your AI?")
                FitButton(
                    text = "Enter AI response",
                    onClick = { importing = true; error = null },
                    enabled = !busy,
                    style = FitButtonStyle.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        error?.let { FoundationText(it, style = FitTheme.type.caption.copy(color = FitTheme.colors.danger)) }
        notice?.let { FoundationMutedText(it) }
        FitButton(
            text = if (busy) "Cancel" else if (importing || prompt != null) "Back" else "Close",
            onClick = { goBack() },
            style = FitButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
