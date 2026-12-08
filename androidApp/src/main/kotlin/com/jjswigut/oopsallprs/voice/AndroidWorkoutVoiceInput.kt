package com.jjswigut.oopsallprs.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.jjswigut.oopsallprs.ui.voice.WorkoutVoiceCapture
import com.jjswigut.oopsallprs.ui.voice.WorkoutVoiceInput
import com.jjswigut.oopsallprs.ui.voice.workoutVoiceModelPrompt
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class AndroidWorkoutVoiceInput(private val activity: ComponentActivity) : WorkoutVoiceInput {
    private val model = lazy { Generation.getClient() }
    private var pendingPermission: CancellableContinuation<Boolean>? = null
    private val microphonePermission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val continuation = pendingPermission
        pendingPermission = null
        if (continuation?.isActive == true) continuation.resume(granted)
    }

    override fun isForeground(): Boolean = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    override suspend fun checkAvailability(): String? = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            return@withContext "On-device speech recognition is unavailable on this phone."
        }
        when (modelStatus()) {
            FeatureStatus.AVAILABLE -> null
            FeatureStatus.DOWNLOADABLE -> "Download the on-device voice model to log sets by voice."
            FeatureStatus.DOWNLOADING -> "The on-device voice model is still downloading. Try again when it finishes."
            else -> "The on-device Gemini Nano model is unavailable on this phone."
        }
    }

    override suspend fun needsModelDownload(): Boolean = withContext(Dispatchers.Main) {
        SpeechRecognizer.isOnDeviceRecognitionAvailable(activity) && modelStatus() == FeatureStatus.DOWNLOADABLE
    }

    override suspend fun prepareModel(): String? {
        if (!needsModelDownload()) return checkAvailability()
        return try {
            when (model.value.download().firstOrNull {
                it is DownloadStatus.DownloadCompleted || it is DownloadStatus.DownloadFailed
            }) {
                DownloadStatus.DownloadCompleted -> null
                else -> "The on-device voice model couldn't download. Try again later."
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            "The on-device voice model couldn't download. Try again later."
        }
    }

    override suspend fun transcribe(): String = capture().transcript

    override suspend fun capture(): WorkoutVoiceCapture = withContext(Dispatchers.Main) {
        check(requestMicrophonePermission()) { "Allow microphone access to log a set with your voice." }
        val resumed = withTimeoutOrNull(5_000) {
            activity.lifecycle.currentStateFlow.first {
                it.isAtLeast(Lifecycle.State.RESUMED) || it == Lifecycle.State.DESTROYED
            }
        }
        val interrupted = "Voice logging was interrupted. Try again."
        check(resumed == Lifecycle.State.RESUMED && isForeground()) { interrupted }
        check(SpeechRecognizer.isOnDeviceRecognitionAvailable(activity)) {
            "On-device speech recognition is unavailable on this phone."
        }
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
        try {
            coroutineScope {
                val command = async {
                    withTimeoutOrNull(12_000) { recognize(recognizer) }
                        ?: error("No command heard. Try saying the exercise, reps, and weight again.")
                }
                val paused = async {
                    activity.lifecycle.currentStateFlow.first { !it.isAtLeast(Lifecycle.State.RESUMED) }
                }
                try {
                    select {
                        command.onAwait { capture -> capture }
                        paused.onAwait { error(interrupted) }
                    }
                } finally {
                    command.cancel()
                    paused.cancel()
                }
            }
        } finally {
            recognizer.destroy()
        }
    }

    override suspend fun interpret(transcript: String): String {
        check(modelStatus() == FeatureStatus.AVAILABLE) {
            "The on-device voice model is unavailable. Try again or log the set manually."
        }
        val request = generateContentRequest(TextPart(workoutVoiceModelPrompt(transcript))) {
            temperature = 0.0f
            maxOutputTokens = 128
            candidateCount = 1
        }
        val result = try {
            withTimeoutOrNull(15_000) { model.value.generateContent(request) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        val candidate = result?.candidates?.singleOrNull()
        check(candidate?.finishReason == Candidate.FinishReason.STOP || candidate?.finishReason == null) {
            "The on-device model didn't finish the command. Try again."
        }
        return candidate?.text?.takeIf { it.isNotBlank() }
            ?: error("The on-device model couldn't interpret the command. Try again.")
    }

    fun close() {
        pendingPermission?.cancel()
        pendingPermission = null
        if (model.isInitialized()) model.value.close()
    }

    private suspend fun modelStatus(): Int? = try {
        withTimeoutOrNull(5_000) { model.value.checkStatus() }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun requestMicrophonePermission(): Boolean {
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        check(pendingPermission == null) { "Finish the microphone permission prompt to use voice logging." }
        return suspendCancellableCoroutine { continuation ->
            pendingPermission = continuation
            try {
                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            } catch (error: Exception) {
                pendingPermission = null
                continuation.resumeWithException(error)
            }
        }
    }

    private suspend fun recognize(recognizer: SpeechRecognizer): WorkoutVoiceCapture = suspendCancellableCoroutine { continuation ->
        val listener = object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                if (!continuation.isActive) return
                val transcripts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val transcript = transcripts.firstOrNull()?.trim()
                val confidence = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()
                if (transcript.isNullOrEmpty()) {
                    continuation.resumeWithException(IllegalStateException("I didn’t catch any words. Tap the mic and try again."))
                } else {
                    continuation.resume(WorkoutVoiceCapture(transcript, confidence, transcripts.drop(1)))
                }
            }

            override fun onError(error: Int) {
                if (!continuation.isActive) return
                val message = when (error) {
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "On-device speech recognition is unavailable for the current language."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow microphone access to use voice logging."
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        "No clear command heard. Try again."
                    else -> "On-device speech recognition stopped. Try again."
                }
                continuation.resumeWithException(IllegalStateException(message))
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }
        recognizer.setRecognitionListener(listener)
        recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        })
    }
}
