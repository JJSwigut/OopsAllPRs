package com.jjswigut.oopsallprs.platform

import androidx.compose.runtime.Composable
import com.jjswigut.oopsallprs.domain.model.FoundationResult

expect class RoutineExchangeHandoff(context: Any?) {
    fun copyPrompt(text: String)
    fun sharePrompt(text: String): FoundationResult<Unit>
    suspend fun openTemplateFile(maxBytes: Int): FoundationResult<String?>
}

@Composable
internal expect fun RoutinePasteButton(
    handoff: RoutineExchangeHandoff?,
    enabled: Boolean,
    onPaste: (String?) -> Unit
)
