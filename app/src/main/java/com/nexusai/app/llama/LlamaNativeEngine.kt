package com.nexusai.app.llama

import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.domain.PromptBuilder
import com.nexusai.app.domain.Utf8StreamDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * llama.cpp engine over JNI. Every native call is guarded so a bad path, a missing library or a
 * native failure comes back as a result object and never crashes the app.
 * Generation is synchronous and belongs on a background thread; [stop] is safe from any thread.
 */
class LlamaNativeEngine(
    private val maxNewTokens: Int = LocalEngine.MAX_NEW_TOKENS,
) : LocalEngine {

    private val lock = Any()
    private var modelHandle: Long = 0L
    private var ctxHandle: Long = 0L
    private var loadedPath: String? = null
    private var loadedContextLength: Int = 0

    @Volatile
    private var ctxHandleForCancel: Long = 0L

    @Volatile
    private var stopRequested: Boolean = false

    override val isAvailable: Boolean
        get() = LlamaBridge.isLoaded

    override fun isLoaded(): Boolean = synchronized(lock) { modelHandle != 0L && ctxHandle != 0L }

    override suspend fun load(modelPath: String, contextLength: Int): LocalLoadResult = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (!LlamaBridge.isLoaded) {
                return@withContext LocalLoadResult.Failure("On-device engine is not available on this device.")
            }
            val file = File(modelPath)
            if (!file.isFile || !file.canRead() || file.length() == 0L) {
                return@withContext LocalLoadResult.Failure("Model file not found. Download it again in Models.")
            }
            if (loadedPath == modelPath && modelHandle != 0L && ctxHandle != 0L && loadedContextLength == contextLength) {
                return@withContext LocalLoadResult.Success
            }
            releaseLocked()
            try {
                val model = LlamaBridge.nativeLoadModel(modelPath)
                if (model == 0L) {
                    val message = runCatching { LlamaBridge.nativeLastError() }.getOrDefault("")
                    return@withContext LocalLoadResult.Failure(message.ifBlank { "Could not load the model file." })
                }
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                val ctx = LlamaBridge.nativeCreateContext(model, contextLength, threads)
                if (ctx == 0L) {
                    val message = runCatching { LlamaBridge.nativeLastError() }.getOrDefault("")
                    runCatching { LlamaBridge.nativeFreeModel(model) }
                    return@withContext LocalLoadResult.Failure(message.ifBlank { "Not enough memory to start the model." })
                }
                modelHandle = model
                ctxHandle = ctx
                ctxHandleForCancel = ctx
                loadedPath = modelPath
                loadedContextLength = contextLength
                LocalLoadResult.Success
            } catch (t: Throwable) {
                releaseLocked()
                LocalLoadResult.Failure("Could not load the model: ${t.message ?: "native error"}")
            }
        }
    }

    override fun generate(
        messages: List<ContextMessage>,
        temperature: Float,
        onDelta: (String) -> Unit,
        shouldStop: () -> Boolean,
    ): LocalStreamResult {
        synchronized(lock) {
            if (!LlamaBridge.isLoaded) return LocalStreamResult.Failure("On-device engine is not available on this device.")
            if (modelHandle == 0L || ctxHandle == 0L) return LocalStreamResult.Failure("No on-device model is loaded.")
            stopRequested = false
            val text = StringBuilder()
            val decoder = Utf8StreamDecoder()
            try {
                val prompt = formatPrompt(messages)
                val tokens = LlamaBridge.nativeTokenize(modelHandle, prompt.toByteArray(Charsets.UTF_8), true)
                if (tokens.isEmpty()) return LocalStreamResult.Failure("Could not read the prompt.")
                if (!LlamaBridge.nativeSetPrompt(ctxHandle, tokens)) {
                    return LocalStreamResult.Failure("Could not start the prompt. It may be empty.")
                }

                var generated = 0
                val seed = (System.nanoTime() and 0x7FFFFFFFL).toInt()
                while (generated < maxNewTokens) {
                    if (stopRequested || shouldStop()) {
                        val tail = decoder.flush()
                        if (tail.isNotEmpty()) {
                            text.append(tail)
                            onDelta(tail)
                        }
                        return LocalStreamResult.Stopped(text.toString())
                    }
                    val token = LlamaBridge.nativeNextToken(ctxHandle, temperature, TOP_P, TOP_K, seed)
                    if (token == ERR_CONTEXT_FULL) break
                    if (token < 0) {
                        return if (stopRequested || shouldStop()) {
                            LocalStreamResult.Stopped(text.toString())
                        } else {
                            LocalStreamResult.Failure("Generation failed. The model may not fit in memory.", text.toString())
                        }
                    }
                    if (LlamaBridge.nativeIsEog(modelHandle, token)) break
                    val bytes = LlamaBridge.nativeTokenBytes(modelHandle, token)
                    if (bytes.isNotEmpty()) {
                        val piece = decoder.append(bytes)
                        if (piece.isNotEmpty()) {
                            text.append(piece)
                            onDelta(piece)
                        }
                    }
                    generated++
                }
                val tail = decoder.flush()
                if (tail.isNotEmpty()) {
                    text.append(tail)
                    onDelta(tail)
                }
                return if (stopRequested || shouldStop()) {
                    LocalStreamResult.Stopped(text.toString())
                } else {
                    LocalStreamResult.Completed(text.toString())
                }
            } catch (t: Throwable) {
                return LocalStreamResult.Failure("Generation stopped: ${t.message ?: "native error"}", text.toString())
            } finally {
                stopRequested = false
            }
        }
    }

    override fun stop() {
        stopRequested = true
        val handle = ctxHandleForCancel
        if (handle != 0L) {
            runCatching { LlamaBridge.nativeCancel(handle) }
        }
    }

    override fun release() {
        synchronized(lock) { releaseLocked() }
    }

    private fun releaseLocked() {
        val ctx = ctxHandle
        val model = modelHandle
        ctxHandle = 0L
        ctxHandleForCancel = 0L
        modelHandle = 0L
        loadedPath = null
        loadedContextLength = 0
        if (ctx != 0L) runCatching { LlamaBridge.nativeFreeContext(ctx) }
        if (model != 0L) runCatching { LlamaBridge.nativeFreeModel(model) }
    }

    /** Uses the model's own chat template; falls back to a plain transcript when there is none. */
    private fun formatPrompt(messages: List<ContextMessage>): String {
        val formatted = runCatching {
            val roles = Array(messages.size) { messages[it].role }
            val contents = Array(messages.size) { messages[it].content.toByteArray(Charsets.UTF_8) }
            LlamaBridge.nativeFormatChat(modelHandle, roles, contents)?.toString(Charsets.UTF_8)
        }.getOrNull()
        if (!formatted.isNullOrBlank()) return formatted
        return PromptBuilder.fallbackLocalPrompt(messages)
    }

    companion object {
        private const val ERR_CONTEXT_FULL = -1
        private const val TOP_P = 0.95f
        private const val TOP_K = 40
    }
}
