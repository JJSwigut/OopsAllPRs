package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.ui.voice.WorkoutVoiceCapture
import com.jjswigut.oopsallprs.ui.voice.WorkoutVoiceInput
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface IosWorkoutVoiceOperation {
    fun cancel()
}

interface IosWorkoutVoiceResult {
    fun success(value: String)
    fun failure(message: String)
}

interface IosWorkoutVoiceCaptureResult {
    fun success(value: String, confidence: Float, alternatives: List<String>)
    fun failure(message: String)
}

interface IosWorkoutVoicePlatform {
    fun availabilityMessage(): String?
    fun isForeground(): Boolean
    fun transcribe(result: IosWorkoutVoiceCaptureResult): IosWorkoutVoiceOperation
    fun interpret(transcript: String, result: IosWorkoutVoiceResult): IosWorkoutVoiceOperation
}

internal class IosWorkoutVoiceInput(private val platform: IosWorkoutVoicePlatform) : WorkoutVoiceInput {
    override suspend fun checkAvailability(): String? =
        withContext(Dispatchers.Main.immediate) { platform.availabilityMessage() }

    override fun isForeground(): Boolean = platform.isForeground()

    override suspend fun transcribe(): String = capture().transcript

    override suspend fun capture(): WorkoutVoiceCapture = awaitOperation { continuation ->
        platform.transcribe(object : IosWorkoutVoiceCaptureResult {
            override fun success(value: String, confidence: Float, alternatives: List<String>) =
                continuation.resume(WorkoutVoiceCapture(value, confidence, alternatives))

            override fun failure(message: String) =
                continuation.resumeWithException(IllegalStateException(message))
        })
    }

    override suspend fun interpret(transcript: String): String = awaitOperation { continuation ->
        platform.interpret(transcript, object : IosWorkoutVoiceResult {
            override fun success(value: String) = continuation.resume(value)

            override fun failure(message: String) =
                continuation.resumeWithException(IllegalStateException(message))
        })
    }

    private suspend fun <T> awaitOperation(start: (CancellableContinuation<T>) -> IosWorkoutVoiceOperation): T =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val operation = start(continuation)
                continuation.invokeOnCancellation { operation.cancel() }
            }
        }
}
