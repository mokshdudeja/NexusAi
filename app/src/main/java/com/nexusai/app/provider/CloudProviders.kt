package com.nexusai.app.provider

import com.nexusai.app.data.settings.AppSettings

/** OpenAI-compatible /chat/completions streaming. Also serves Groq and custom endpoints. */
class OpenAiCompatibleProvider(
    override val displayName: String,
    private val transport: HttpTransport,
) : AiProvider {

    override fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle {
        val url = "${request.baseUrl.trimEnd('/')}/chat/completions"
        val headers = buildMap {
            put("Accept", "text/event-stream")
            if (request.apiKey.isNotBlank()) put("Authorization", "Bearer ${request.apiKey.trim()}")
        }
        val session = StreamSession(listener)
        val call = transport.postStream(
            url = url,
            headers = headers,
            body = OpenAiWire.buildRequest(request),
            onLine = { line ->
                when (val event = OpenAiWire.parseLine(line)) {
                    is SseEvent.Delta -> session.delta(event.text)
                    SseEvent.Done -> session.complete()
                    is SseEvent.Error -> session.fail(event.message)
                    SseEvent.Ignore -> Unit
                }
            },
            onClosed = { error -> if (error != null) session.fail(error) else session.complete() },
        )
        return object : StreamHandle {
            override fun cancel() {
                session.cancel()
                call.cancel()
            }
        }
    }
}

class AnthropicProvider(
    override val displayName: String,
    private val transport: HttpTransport,
) : AiProvider {

    override fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle {
        val url = "${request.baseUrl.trimEnd('/')}/messages"
        val headers = mapOf(
            "Accept" to "text/event-stream",
            "x-api-key" to request.apiKey.trim(),
            "anthropic-version" to ANTHROPIC_VERSION,
        )
        val session = StreamSession(listener)
        val call = transport.postStream(
            url = url,
            headers = headers,
            body = AnthropicWire.buildRequest(request),
            onLine = { line ->
                when (val event = AnthropicWire.parseLine(line)) {
                    is SseEvent.Delta -> session.delta(event.text)
                    SseEvent.Done -> session.complete()
                    is SseEvent.Error -> session.fail(event.message)
                    SseEvent.Ignore -> Unit
                }
            },
            onClosed = { error -> if (error != null) session.fail(error) else session.complete() },
        )
        return object : StreamHandle {
            override fun cancel() {
                session.cancel()
                call.cancel()
            }
        }
    }

    companion object {
        const val ANTHROPIC_VERSION = "2023-06-01"
    }
}

class GeminiProvider(
    override val displayName: String,
    private val transport: HttpTransport,
) : AiProvider {

    override fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle {
        val model = request.model.trim().removePrefix("models/")
        val url = "${request.baseUrl.trimEnd('/')}/models/$model:streamGenerateContent?alt=sse"
        val headers = mapOf(
            "Accept" to "text/event-stream",
            "x-goog-api-key" to request.apiKey.trim(),
        )
        val session = StreamSession(listener)
        val call = transport.postStream(
            url = url,
            headers = headers,
            body = GeminiWire.buildRequest(request),
            onLine = { line ->
                when (val event = GeminiWire.parseLine(line)) {
                    is SseEvent.Delta -> session.delta(event.text)
                    SseEvent.Done -> session.complete()
                    is SseEvent.Error -> session.fail(event.message)
                    SseEvent.Ignore -> Unit
                }
            },
            onClosed = { error -> if (error != null) session.fail(error) else session.complete() },
        )
        return object : StreamHandle {
            override fun cancel() {
                session.cancel()
                call.cancel()
            }
        }
    }
}

/** Builds requests and picks the provider for the current settings. */
interface ProviderResolver {
    fun providerFor(type: com.nexusai.app.data.settings.ProviderType): AiProvider
    fun createRequest(settings: AppSettings, history: List<com.nexusai.app.domain.ContextMessage>): ProviderRequest
}
