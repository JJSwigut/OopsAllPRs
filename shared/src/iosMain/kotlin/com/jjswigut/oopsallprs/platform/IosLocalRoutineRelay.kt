package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import kotlin.coroutines.resume

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
internal actual suspend fun requestLocalRoutine(prompt: String, token: String, maxBytes: Int): FoundationResult<String> =
    suspendCancellableCoroutine { continuation ->
        val url = requireNotNull(NSURL.URLWithString(LOCAL_ROUTINE_RELAY_URL))
        val request = NSURLRequest.requestWithURL(url).mutableCopy() as NSMutableURLRequest
        request.setHTTPMethod("POST")
        request.setValue(token, forHTTPHeaderField = LOCAL_ROUTINE_RELAY_HEADER)
        request.setValue("text/plain; charset=utf-8", forHTTPHeaderField = "Content-Type")
        request.setHTTPBody(NSString.create(string = prompt).dataUsingEncoding(NSUTF8StringEncoding))

        val configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration
        configuration.timeoutIntervalForRequest = if (token == "1") 5.0 else 40.0
        configuration.timeoutIntervalForResource = if (token == "1") 8.0 else 45.0
        val session = NSURLSession.sessionWithConfiguration(configuration, NoRedirects(), null)
        val task = session.dataTaskWithRequest(request) { data, response, error ->
            val text = if (error == null && (response as? NSHTTPURLResponse)?.statusCode == 200L &&
                data != null && data.length <= maxBytes.toULong()
            ) NSString.create(data, NSUTF8StringEncoding)?.toString() else null
            session.finishTasksAndInvalidate()
            continuation.resume(text?.let(::foundationSuccess) ?: localRoutineRelayUnavailable(token))
        }
        continuation.invokeOnCancellation { session.invalidateAndCancel() }
        task.resume()
    }

@OptIn(ExperimentalForeignApi::class)
private class NoRedirects : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit
    ) = completionHandler(null)
}
