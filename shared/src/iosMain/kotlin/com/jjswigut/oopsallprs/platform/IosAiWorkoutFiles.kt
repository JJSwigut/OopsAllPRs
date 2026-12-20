package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.ui.ai.AiWorkoutFiles
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileHandle
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToURL
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerMode
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIViewController
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@OptIn(ExperimentalForeignApi::class)
class IosAiWorkoutFiles(private val presenter: UIViewController?) : AiWorkoutFiles {
    private var activeDelegate: PickerDelegate? = null

    override suspend fun share(markdown: String) = withContext(Dispatchers.Main) {
        val controller = requireNotNull(presenter) { "iOS share presenter is unavailable" }
        val url = NSURL.fileURLWithPath(NSTemporaryDirectory() + "workout-prompt-" + NSUUID().UUIDString + ".md")
        check(NSString.create(string = markdown).writeToURL(
            url = url, atomically = true, encoding = NSUTF8StringEncoding, error = null
        )) { "Unable to prepare workout prompt" }
        val sheet = UIActivityViewController(activityItems = listOf(url), applicationActivities = null)
        sheet.popoverPresentationController?.let {
            it.sourceView = controller.view
            it.sourceRect = controller.view.bounds
        }
        controller.presentViewController(sheet, animated = true, completion = null)
    }

    override suspend fun pick(): String? = withContext(Dispatchers.Main) {
        val controller = requireNotNull(presenter) { "iOS document presenter is unavailable" }
        check(activeDelegate == null) { "A file picker is already open" }
        val picker = UIDocumentPickerViewController(
            documentTypes = listOf("public.json", "public.plain-text"),
            inMode = UIDocumentPickerMode.UIDocumentPickerModeOpen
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
                activeDelegate = null
                picker.dismissViewControllerAnimated(true, completion = null)
            }
        } ?: return@withContext null
        withContext(Dispatchers.Default) {
            val name = url.lastPathComponent.orEmpty()
            require(name.endsWith(".json", true) || name.endsWith(".txt", true)) { "Choose a .json or .txt file" }
            val accessed = url.startAccessingSecurityScopedResource()
            try {
                val handle = NSFileHandle.fileHandleForReadingFromURL(url, error = null)
                    ?: error("Cannot open workout file")
                try {
                    val data = handle.readDataOfLength((AiWorkoutFiles.MAX_BYTES + 1).toULong())
                    require(data.length <= AiWorkoutFiles.MAX_BYTES.toULong()) { "Workout file exceeds 128 KiB" }
                    val bytes = if (data.length == 0uL) byteArrayOf() else
                        requireNotNull(data.bytes).readBytes(data.length.toInt())
                    bytes.decodeToString(throwOnInvalidSequence = true)
                } finally {
                    handle.closeFile()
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
