package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.ui.ai.AiWorkoutFiles
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.*
import platform.UIKit.*
import platform.darwin.NSObject
import kotlin.coroutines.resume

@OptIn(ExperimentalForeignApi::class)
class IosAiWorkoutFiles(private val presenter: UIViewController?) : AiWorkoutFiles {
    private var activeDelegate: PickerDelegate? = null

    override suspend fun share(markdown: String) {
        val url = withContext(Dispatchers.Default) {
            val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + "workout-prompt-" + NSUUID().UUIDString + ".md")
            check(NSString.create(string = markdown).writeToURL(
                url = file, atomically = true, encoding = NSUTF8StringEncoding, error = null
            )) { "Unable to prepare workout prompt" }
            file
        }
        try {
            withContext(Dispatchers.Main) {
                val controller = requireNotNull(presenter) { "iOS share presenter is unavailable" }
                val sheet = UIActivityViewController(activityItems = listOf(url), applicationActivities = null)
                sheet.completionWithItemsHandler = { _, _, _, _ ->
                    NSFileManager.defaultManager.removeItemAtURL(url, error = null)
                }
                sheet.popoverPresentationController?.let { popover ->
                    controller.view?.let { view ->
                        popover.sourceView = view
                        popover.sourceRect = view.bounds
                    }
                }
                controller.presentViewController(sheet, animated = true, completion = null)
            }
        } catch (error: Exception) {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Default) {
                NSFileManager.defaultManager.removeItemAtURL(url, error = null)
            }
            throw error
        }
    }

    override suspend fun pick(): String? = withContext(Dispatchers.Main) {
        val controller = requireNotNull(presenter) { "iOS document presenter is unavailable" }
        check(activeDelegate == null) { "A file picker is already open" }
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.json", "public.plain-text"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeImport
        )
        val url = suspendCancellableCoroutine<NSURL?> { continuation ->
            val delegate = PickerDelegate { selected ->
                activeDelegate = null
                if (continuation.isActive) continuation.resume(selected)
            }
            activeDelegate = delegate
            picker.delegate = delegate
            controller.presentViewController(picker, animated = true, completion = null)
            continuation.invokeOnCancellation {
                platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) {
                    activeDelegate = null
                    picker.dismissViewControllerAnimated(true, completion = null)
                }
            }
        } ?: return@withContext null
        withContext(Dispatchers.Default) {
            val name = url.lastPathComponent.orEmpty()
            require(name.endsWith(".json", true) || name.endsWith(".txt", true)) { "Choose a .json or .txt file" }
            val accessed = url.startAccessingSecurityScopedResource()
            try {
                val stream = NSInputStream.inputStreamWithURL(url) ?: error("Cannot open workout file")
                stream.open()
                try {
                    val buffer = ByteArray(AiWorkoutFiles.MAX_BYTES + 1)
                    var count = 0
                    buffer.usePinned { pinned ->
                        while (count < buffer.size) {
                            val read = stream.read(pinned.addressOf(count).reinterpret(), (buffer.size - count).toULong())
                            if (read < 0) error(stream.streamError?.localizedDescription ?: "Cannot read workout file")
                            if (read == 0L) break
                            count += read.toInt()
                        }
                    }
                    require(count <= AiWorkoutFiles.MAX_BYTES) { "Workout file exceeds 128 KiB" }
                    buffer.decodeToString(endIndex = count, throwOnInvalidSequence = true)
                } finally {
                    stream.close()
                }
            } finally {
                if (accessed) url.stopAccessingSecurityScopedResource()
            }
        }
    }

    private class PickerDelegate(private val complete: (NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
        override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
            complete(didPickDocumentsAtURLs.firstOrNull() as? NSURL)
        }
        override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
            complete(null)
        }
    }
}
