package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationFailure
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import com.jjswigut.oopsallprs.domain.validation.FoundationError
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileCoordinator
import platform.Foundation.NSFileCoordinatorReadingWithoutChanges
import platform.Foundation.NSURL
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.posix.fopen
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fread
import platform.darwin.NSObject
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
actual class RoutineExchangeHandoff actual constructor(context: Any?) {
    private val host = context as? UIViewController
    private var activeDelegate: PickerDelegate? = null

    actual fun copyPrompt(text: String) {
        UIPasteboard.generalPasteboard.string = text
    }

    internal fun showPastePrompt(controller: RoutinePasteViewController) {
        presenter()?.presentViewController(controller, animated = true, completion = null)
    }

    actual fun sharePrompt(text: String): FoundationResult<Unit> {
        val presenter = presenter() ?: return unavailable("Sharing is unavailable.")
        val sheet = UIActivityViewController(activityItems = listOf(text), applicationActivities = null)
        sheet.popoverPresentationController?.sourceView = presenter.view
        presenter.presentViewController(sheet, animated = true, completion = null)
        return foundationSuccess(Unit)
    }

    actual suspend fun openTemplateFile(maxBytes: Int): FoundationResult<String?> {
        val presenter = presenter() ?: return unavailable("The document picker is unavailable.")
        if (activeDelegate != null) return unavailable("A document picker is already open.")
        val url = pick(presenter) ?: return foundationSuccess(null)
        return withContext(Dispatchers.Default) { read(url, maxBytes) }
    }

    private fun presenter(): UIViewController? {
        var current = host ?: return null
        while (true) {
            current = current.presentedViewController ?: return current
        }
    }

    private suspend fun pick(presenter: UIViewController): NSURL? = suspendCancellableCoroutine { continuation ->
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.json", "public.text"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeOpen
        )
        val delegate = PickerDelegate { url ->
            activeDelegate = null
            continuation.resume(url)
        }
        activeDelegate = delegate
        picker.delegate = delegate
        presenter.presentViewController(picker, animated = true, completion = null)
        continuation.invokeOnCancellation {
            activeDelegate = null
            picker.dismissViewControllerAnimated(true, completion = null)
        }
    }

    private fun read(url: NSURL, maxBytes: Int): FoundationResult<String?> {
        val accessing = url.startAccessingSecurityScopedResource()
        return try {
            var result: FoundationResult<String?> = unavailable("Couldn't read the selected file.")
            NSFileCoordinator().coordinateReadingItemAtURL(url, NSFileCoordinatorReadingWithoutChanges, null) { coordinated ->
                val path = coordinated?.path ?: return@coordinateReadingItemAtURL
                val file = fopen(path, "rb") ?: return@coordinateReadingItemAtURL
                try {
                    val bytes = ByteArray(maxBytes + 1)
                    val count = bytes.usePinned {
                        fread(it.addressOf(0), 1uL, bytes.size.toULong(), file).toInt()
                    }
                    result = when {
                        ferror(file) != 0 -> unavailable("Couldn't read the selected file.")
                        count > maxBytes -> unavailable("The template file is too large.")
                        else -> foundationSuccess(bytes.decodeToString(endIndex = count, throwOnInvalidSequence = true))
                    }
                } finally {
                    fclose(file)
                }
            }
            result
        } finally {
            if (accessing) url.stopAccessingSecurityScopedResource()
        }
    }

    private fun <T> unavailable(message: String): FoundationResult<T> =
        foundationFailure(FoundationError.Platform(message))

    private class PickerDelegate(private val onResult: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            onResult(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
        }

        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            onResult(null)
        }
    }
}
