package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationFailure
import com.jjswigut.oopsallprs.domain.validation.FoundationError

internal const val LOCAL_ROUTINE_RELAY_URL = "http://127.0.0.1:8769/v1/routine"
internal const val LOCAL_ROUTINE_RELAY_HEADER = "X-OopsAllPRs-Local-Test"

internal expect suspend fun requestLocalRoutine(prompt: String, token: String, maxBytes: Int): FoundationResult<String>

internal fun localRoutineRelayUnavailable(token: String): FoundationResult<String> =
    foundationFailure(FoundationError.Platform(
        if (token == "1") "Couldn't get a simulated template. Check that the local test relay is running."
        else "The OpenAI relay couldn't generate a template. Check the local relay output."
    ))
