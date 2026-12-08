package com.jjswigut.oopsallprs.platform

import com.jjswigut.oopsallprs.domain.model.FoundationResult
import com.jjswigut.oopsallprs.domain.model.foundationSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okio.Buffer
import okio.source
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

internal actual suspend fun requestLocalRoutine(prompt: String, token: String, maxBytes: Int): FoundationResult<String> =
    runInterruptible(Dispatchers.IO) {
        try {
            val connection = URL(LOCAL_ROUTINE_RELAY_URL).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 4_000
                connection.readTimeout = if (token == "1") 5_000 else 40_000
                connection.doOutput = true
                connection.setRequestProperty(LOCAL_ROUTINE_RELAY_HEADER, token)
                connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                val body = prompt.encodeToByteArray()
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runInterruptible localRoutineRelayUnavailable(token)
                connection.inputStream.source().use { source ->
                    val buffer = Buffer()
                    val limit = maxBytes.toLong() + 1
                    while (buffer.size < limit && source.read(buffer, limit - buffer.size) != -1L) {
                        // Read at most one byte beyond the limit.
                    }
                    if (buffer.size > maxBytes) localRoutineRelayUnavailable(token)
                    else foundationSuccess(buffer.readByteArray().decodeToString(throwOnInvalidSequence = true))
                }
            } finally {
                connection.disconnect()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            localRoutineRelayUnavailable(token)
        }
    }
