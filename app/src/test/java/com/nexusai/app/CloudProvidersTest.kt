package com.nexusai.app

import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.fakes.FakeHttpTransport
import com.nexusai.app.fakes.FakeLocalEngine
import com.nexusai.app.provider.AnthropicProvider
import com.nexusai.app.provider.GeminiProvider
import com.nexusai.app.provider.OkHttpTransport
import com.nexusai.app.provider.OpenAiCompatibleProvider
import com.nexusai.app.provider.ProviderFactory
import com.nexusai.app.provider.ProviderRequest
import com.nexusai.app.provider.StreamHandle
import com.nexusai.app.provider.StreamListener
import com.nexusai.app.provider.StreamSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

private class RecordingListener : StreamListener {
    val deltas = mutableListOf<String>()
    val completed = mutableListOf<String>()
    val errors = mutableListOf<String>()
    val events = mutableListOf<String>()

    override fun onDelta(text: String) {
        deltas += text
        events += "delta:$text"
    }

    override fun onComplete(fullText: String) {
        completed += fullText
        events += "complete:$fullText"
    }

    override fun onError(message: String) {
        errors += message
        events += "error:$message"
    }
}

class CloudProvidersTest {

    private val transport = FakeHttpTransport()
    private val listener = RecordingListener()
    private val request = ProviderRequest(
        model = "gpt-test",
        baseUrl = "https://api.example.test/v1/",
        apiKey = "sk-test-key",
        systemPrompt = "Be brief.",
        messages = listOf(ContextMessage("user", "Hello")),
        temperature = 0.5f,
    )

    @Test
    fun openAiProvider_postsToChatCompletionsWithBearerToken() {
        OpenAiCompatibleProvider("OpenAI", transport).stream(request, listener)
        assertEquals("https://api.example.test/v1/chat/completions", transport.last.url)
        assertEquals("Bearer sk-test-key", transport.last.headers["Authorization"])
        assertEquals("text/event-stream", transport.last.headers["Accept"])
        assertTrue(transport.last.body.contains("\"stream\":true"))
        assertTrue(transport.last.body.contains("\"model\":\"gpt-test\""))
    }

    @Test
    fun openAiProvider_streamsDeltasAndCompletesOnDone() {
        val handle = OpenAiCompatibleProvider("OpenAI", transport).stream(request, listener)
        val call = transport.last
        call.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}")
        call.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}")
        call.onLine("data: [DONE]")
        call.onClosed(null)
        assertEquals(listOf("Hel", "lo"), listener.deltas)
        assertEquals(listOf("Hello"), listener.completed)
        assertTrue(listener.errors.isEmpty())
        handle.cancel()
    }

    @Test
    fun openAiProvider_reportsErrorEvent() {
        OpenAiCompatibleProvider("OpenAI", transport).stream(request, listener)
        val call = transport.last
        call.onLine("data: {\"error\":{\"message\":\"Bad model\"}}")
        call.onClosed(null)
        assertEquals(listOf("Bad model"), listener.errors)
        assertTrue(listener.completed.isEmpty())
    }

    @Test
    fun openAiProvider_connectionErrorAfterDeltasCallsOnErrorOnce() {
        OpenAiCompatibleProvider("Groq", transport).stream(request, listener)
        val call = transport.last
        call.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"Par\"}}]}")
        call.onClosed("The request timed out. Try again.")
        call.onClosed("second close")
        assertEquals(listOf("The request timed out. Try again."), listener.errors)
        assertTrue(listener.completed.isEmpty())
    }

    @Test
    fun openAiProvider_noAuthHeaderWhenKeyBlank() {
        OpenAiCompatibleProvider("Custom", transport).stream(request.copy(apiKey = ""), listener)
        assertFalse(transport.last.headers.containsKey("Authorization"))
    }

    @Test
    fun anthropicProvider_sendsKeyAndVersionHeadersToMessages() {
        AnthropicProvider("Anthropic", transport).stream(request, listener)
        assertEquals("https://api.example.test/v1/messages", transport.last.url)
        assertEquals("sk-test-key", transport.last.headers["x-api-key"])
        assertEquals("2023-06-01", transport.last.headers["anthropic-version"])
        assertFalse(transport.last.headers.containsKey("Authorization"))
        transport.last.onLine("data: {\"type\":\"content_block_delta\",\"delta\":{\"type\":\"text_delta\",\"text\":\"Yo\"}}")
        transport.last.onLine("data: {\"type\":\"message_stop\"}")
        assertEquals(listOf("Yo"), listener.deltas)
        assertEquals(listOf("Yo"), listener.completed)
    }

    @Test
    fun geminiProvider_buildsStreamUrlAndSendsKeyHeader() {
        val gemini = request.copy(model = "models/gemini-2.0-flash", baseUrl = "https://generativelanguage.googleapis.com/v1beta")
        GeminiProvider("Google Gemini", transport).stream(gemini, listener)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:streamGenerateContent?alt=sse", transport.last.url)
        assertEquals("sk-test-key", transport.last.headers["x-goog-api-key"])
        transport.last.onLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hi \"}]}}]}")
        transport.last.onLine("data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"there\"}]}}]}")
        transport.last.onClosed(null)
        assertEquals(listOf("Hi ", "there"), listener.deltas)
        assertEquals(listOf("Hi there"), listener.completed)
    }

    @Test
    fun cancel_stopsCallbacksAndCancelsTransportCall() {
        val handle = OpenAiCompatibleProvider("OpenAI", transport).stream(request, listener)
        val call = transport.last
        call.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"A\"}}]}")
        handle.cancel()
        call.onLine("data: {\"choices\":[{\"delta\":{\"content\":\"B\"}}]}")
        call.onClosed("late error")
        assertEquals(1, transport.cancelCount)
        assertEquals(listOf("A"), listener.deltas)
        assertTrue(listener.completed.isEmpty())
        assertTrue(listener.errors.isEmpty())
    }

    @Test
    fun streamSession_emitsExactlyOneTerminalEvent() {
        val session = StreamSession(listener)
        session.delta("a")
        session.complete()
        session.complete()
        session.fail("late")
        session.delta("b")
        assertEquals(listOf("delta:a", "complete:a"), listener.events)
    }

    @Test
    fun streamSession_failSuppressesLaterEvents() {
        val session = StreamSession(listener)
        session.delta("x")
        session.fail("boom")
        session.complete()
        assertEquals(listOf("delta:x", "error:boom"), listener.events)
    }

    @Test
    fun streamSession_cancelSuppressesEverything() {
        val session = StreamSession(listener)
        session.cancel()
        session.delta("x")
        session.complete()
        session.fail("boom")
        assertTrue(listener.events.isEmpty())
        assertTrue(session.isCancelled)
    }

    @Test
    fun providerFactory_picksBaseUrlAndModelForEachProvider() {
        val factory = ProviderFactory(transport, FakeLocalEngine(), Executor { it.run() })
        val history = listOf(ContextMessage("user", "Hi"))

        val openAi = factory.createRequest(AppSettings(provider = ProviderType.OPENAI, apiKey = "k"), history)
        assertEquals("https://api.openai.com/v1", openAi.baseUrl)
        assertEquals("gpt-4o-mini", openAi.model)
        assertEquals(AppSettings.DEFAULT_SYSTEM_PROMPT, openAi.systemPrompt)

        val groq = factory.createRequest(AppSettings(provider = ProviderType.GROQ, apiKey = "k"), history)
        assertEquals("https://api.groq.com/openai/v1", groq.baseUrl)

        val gemini = factory.createRequest(AppSettings(provider = ProviderType.GEMINI, apiKey = "k"), history)
        assertEquals("https://generativelanguage.googleapis.com/v1beta", gemini.baseUrl)

        val custom = factory.createRequest(
            AppSettings(provider = ProviderType.CUSTOM, apiKey = "k", baseUrl = "http://10.0.2.2:8080/v1/", model = "my-model"),
            history,
        )
        assertEquals("http://10.0.2.2:8080/v1", custom.baseUrl)
        assertEquals("my-model", custom.model)

        val local = factory.createRequest(AppSettings(provider = ProviderType.ON_DEVICE), history)
        assertEquals("", local.baseUrl)
        assertEquals("", local.systemPrompt)
        assertEquals(listOf("system", "user"), local.messages.map { it.role })
    }

    @Test
    fun providerFactory_returnsMatchingProviderPerType() {
        val factory = ProviderFactory(transport, FakeLocalEngine(), Executor { it.run() })
        assertEquals("OpenAI", factory.providerFor(ProviderType.OPENAI).displayName)
        assertEquals("Groq", factory.providerFor(ProviderType.GROQ).displayName)
        assertEquals("Custom", factory.providerFor(ProviderType.CUSTOM).displayName)
        assertEquals("Anthropic", factory.providerFor(ProviderType.ANTHROPIC).displayName)
        assertEquals("Google Gemini", factory.providerFor(ProviderType.GEMINI).displayName)
        assertEquals("On-device", factory.providerFor(ProviderType.ON_DEVICE).displayName)
    }

    @Test
    fun httpErrorMessages_sayWhatHappened() {
        assertTrue(OkHttpTransport.httpErrorMessage(401, "").contains("API key was rejected"))
        assertTrue(OkHttpTransport.httpErrorMessage(403, "").contains("403"))
        assertTrue(OkHttpTransport.httpErrorMessage(429, "").contains("Rate limit"))
        assertTrue(OkHttpTransport.httpErrorMessage(404, "").contains("not found"))
        assertTrue(OkHttpTransport.httpErrorMessage(500, "").contains("server error"))
        assertTrue(OkHttpTransport.httpErrorMessage(418, "teapot").contains("teapot"))
        assertTrue(OkHttpTransport.friendlyNetworkError(RuntimeException("Unable to resolve host \"api\"")).contains("No connection"))
        assertTrue(OkHttpTransport.friendlyNetworkError(RuntimeException("timeout")).contains("timed out"))
        assertEquals("Network error.", OkHttpTransport.friendlyNetworkError(RuntimeException()))
    }

    @Test
    fun unusedHandleTypeIsReachable() {
        val handle: StreamHandle? = null
        assertNull(handle)
    }
}
