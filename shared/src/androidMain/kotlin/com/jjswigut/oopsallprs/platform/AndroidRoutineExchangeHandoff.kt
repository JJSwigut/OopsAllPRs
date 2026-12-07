package com.jjswigut.oopsallprs.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalClipboardManager
import com.jjswigut.oopsallprs.ds.component.FitButton
import com.jjswigut.oopsallprs.ds.component.FitButtonStyle
import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationFailure
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.source

actual class RoutineExchangeHandoff actual constructor(context: Any?) {
    private val activity = context as? ComponentActivity
    private var pendingOpen: CompletableDeferred<Uri?>? = null
    private val launcher = activity?.registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pendingOpen?.complete(uri)
    }

    private val clipboard get() = activity?.getSystemService(ClipboardManager::class.java)

    actual fun copyPrompt(text: String) {
        clipboard?.setPrimaryClip(ClipData.newPlainText("Oops All PRs prompt", text))
    }

    internal fun clipboardText(): String? =
        clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()

    actual fun sharePrompt(text: String): FoundationResult<Unit> {
        val presenter = activity ?: return unavailable("Sharing is unavailable.")
        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            presenter.startActivity(Intent.createChooser(intent, null))
            foundationSuccess(Unit)
        } catch (_: Exception) {
            unavailable("Couldn't open the share sheet. You can still copy the prompt.")
        }
    }

    actual suspend fun openTemplateFile(maxBytes: Int): FoundationResult<String?> {
        val picker = launcher ?: return unavailable("The document picker is unavailable.")
        val resolver = activity?.contentResolver ?: return unavailable("The document picker is unavailable.")
        if (pendingOpen != null) return unavailable("A document picker is already open.")
        val result = CompletableDeferred<Uri?>()
        pendingOpen = result
        return try {
            picker.launch("*/*")
            val uri = result.await() ?: return foundationSuccess(null)
            withContext(Dispatchers.IO) {
                val stream = resolver.openInputStream(uri) ?: return@withContext unavailable("Couldn't read the selected file.")
                stream.source().use { source ->
                    val buffer = Buffer()
                    val bound = maxBytes.toLong() + 1
                    while (buffer.size < bound && source.read(buffer, bound - buffer.size) != -1L) {
                        // Read at most one byte beyond the limit.
                    }
                    if (buffer.size > maxBytes) unavailable("The template file is too large.")
                    else foundationSuccess(buffer.readByteArray().decodeToString(throwOnInvalidSequence = true))
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            unavailable("Couldn't open the template as UTF-8 text.")
        } finally {
            pendingOpen = null
        }
    }

    private fun <T> unavailable(message: String): FoundationResult<T> =
        foundationFailure(FoundationError.Platform(message))
}

@Composable
internal actual fun RoutinePasteButton(
    handoff: RoutineExchangeHandoff?,
    enabled: Boolean,
    onPaste: (String?) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    FitButton(
        "Paste",
        { onPaste(if (handoff == null) clipboard.getText()?.text else handoff.clipboardText()) },
        style = FitButtonStyle.Secondary,
        enabled = enabled
    )
}
