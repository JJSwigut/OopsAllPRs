package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.ui.voice.WorkoutVoiceInput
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

interface IosWorkoutVoicePlatform {
    fun availabilityMessage(): String?
    fun isForeground(): Boolean
    fun transcribe(result: IosWorkoutVoiceResult): IosWorkoutVoiceOperation
    fun interpret(transcript: String, result: IosWorkoutVoiceResult): IosWorkoutVoiceOperation
}

internal class IosWorkoutVoiceInput(private val platform: IosWorkoutVoicePlatform) : WorkoutVoiceInput {
    override suspend fun checkAvailability(): String? =
        withContext(Dispatchers.Main.immediate) { platform.availabilityMessage() }

    override fun isForeground(): Boolean = platform.isForeground()

    override suspend fun transcribe(): String = awaitResult(platform::transcribe)

    override suspend fun interpret(transcript: String): String =
        awaitResult { result -> platform.interpret(transcript, result) }

    private suspend fun awaitResult(start: (IosWorkoutVoiceResult) -> IosWorkoutVoiceOperation): String =
        withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { continuation ->
                val operation = start(object : IosWorkoutVoiceResult {
                    override fun success(value: String) = continuation.resume(value)

                    override fun failure(message: String) =
                        continuation.resumeWithException(IllegalStateException(message))
                })
                continuation.invokeOnCancellation { operation.cancel() }
            }
        }
}
