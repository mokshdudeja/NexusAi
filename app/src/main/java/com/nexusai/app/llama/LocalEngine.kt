package com.nexusai.app.llama

import com.nexusai.app.domain.ContextMessage

sealed interface LocalLoadResult {
    data object Success : LocalLoadResult
    data class Failure(val message: String) : LocalLoadResult
}

sealed interface LocalStreamResult {
    data class Completed(val text: String) : LocalStreamResult
    data class Stopped(val text: String) : LocalStreamResult
    data class Failure(val message: String, val partialText: String = "") : LocalStreamResult
}

/**
 * The on-device inference seam. The real implementation is [LlamaNativeEngine] over JNI;
 * tests use a fake that follows the same contract.
 */
interface LocalEngine {
    val isAvailable: Boolean
    fun isLoaded(): Boolean
    suspend fun load(modelPath: String, contextLength: Int = DEFAULT_CONTEXT_TOKENS): LocalLoadResult
    fun generate(
        messages: List<ContextMessage>,
        temperature: Float,
        onDelta: (String) -> Unit,
        shouldStop: () -> Boolean,
    ): LocalStreamResult
    fun stop()
    fun release()

    companion object {
        const val DEFAULT_CONTEXT_TOKENS = 2048
        const val MAX_NEW_TOKENS = 1024
    }
}
