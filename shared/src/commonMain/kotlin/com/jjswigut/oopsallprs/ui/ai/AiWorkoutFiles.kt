package com.jjswigut.oopsallprs.ui.ai

interface AiWorkoutFiles {
    suspend fun share(markdown: String)
    suspend fun pick(): String?

    companion object {
        const val MAX_BYTES = 128 * 1024
    }
}
