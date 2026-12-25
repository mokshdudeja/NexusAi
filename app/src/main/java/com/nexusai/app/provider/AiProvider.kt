package com.nexusai.app.provider

import com.nexusai.app.domain.ContextMessage

/** Everything a provider needs for one reply. */
data class ProviderRequest(
    val model: String,
    val baseUrl: String,
    val apiKey: String,
    val systemPrompt: String,
    val messages: List<ContextMessage>,
    val temperature: Float,
    val maxTokens: Int = 1024,
)

interface StreamListener {
    fun onDelta(text: String)
    fun onComplete(fullText: String)
    fun onError(message: String)
}

interface StreamHandle {
    fun cancel()
}

/** A chat backend with a streaming callback. */
interface AiProvider {
    val displayName: String
    fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle
}

/** Parsed result of one SSE line from any provider. */
sealed interface SseEvent {
    data class Delta(val text: String) : SseEvent
    data object Done : SseEvent
    data class Error(val message: String) : SseEvent
    data object Ignore : SseEvent
}

internal object SseLine {
    /** Returns the payload of a `data:` line, or null for comments and other fields. */
    fun dataPayload(line: String): String? {
        val trimmed = line.trim()
        if (!trimmed.startsWith("data:")) return null
        return trimmed.removePrefix("data:").trim()
    }
}

/**
 * Thread-safe stream state shared by all providers. Keeps the full text, makes sure the
 * listener sees exactly one terminal event, and drops every event after cancel().
 */
class StreamSession(private val listener: StreamListener) {
    private val lock = Any()
    private var cancelled = false
    private var finished = false
    private val full = StringBuilder()

    val isCancelled: Boolean
        get() = synchronized(lock) { cancelled }

    fun cancel() {
        synchronized(lock) { cancelled = true }
    }

    fun delta(text: String) {
        synchronized(lock) {
            if (cancelled || finished || text.isEmpty()) return
            full.append(text)
            listener.onDelta(text)
        }
    }

    fun complete() {
        val text = synchronized(lock) {
            if (cancelled || finished) return
            finished = true
            full.toString()
        }
        listener.onComplete(text)
    }

    fun fail(message: String) {
        synchronized(lock) {
            if (cancelled || finished) return
            finished = true
        }
        listener.onError(message)
    }
}
