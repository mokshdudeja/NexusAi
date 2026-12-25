package com.nexusai.app

import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.fakes.FakeLocalEngine
import com.nexusai.app.llama.LocalStreamResult
import com.nexusai.app.provider.LocalProvider
import com.nexusai.app.provider.ProviderRequest
import com.nexusai.app.provider.StreamListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

private class CollectingListener : StreamListener {
    val deltas = mutableListOf<String>()
    var completed: String? = null
    var error: String? = null

    override fun onDelta(text: String) {
        deltas += text
    }

    override fun onComplete(fullText: String) {
        completed = fullText
    }

    override fun onError(message: String) {
        error = message
    }
}

class LocalProviderTest {

    private val engine = FakeLocalEngine()
    private val provider = LocalProvider(engine, Executor { it.run() })
    private val request = ProviderRequest(
        model = "",
        baseUrl = "",
        apiKey = "",
        systemPrompt = "",
        messages = listOf(ContextMessage("system", "Be brief."), ContextMessage("user", "Hi")),
        temperature = 0.5f,
    )

    @Test
    fun stream_emitsDeltasAndCompletesWithFullText() {
        val listener = CollectingListener()
        provider.stream(request, listener)
        assertEquals(listOf("Hello", " from", " the", " phone"), listener.deltas)
        assertEquals("Hello from the phone", listener.completed)
        assertEquals(null, listener.error)
    }

    @Test
    fun stream_passesMessagesAndTemperatureToEngine() {
        provider.stream(request.copy(temperature = 0.3f), CollectingListener())
        assertEquals(request.messages, engine.lastMessages)
        assertEquals(0.3f, engine.lastTemperature)
    }

    @Test
    fun stream_engineFailureBecomesOnError() {
        engine.failure = "Generation failed. The model may not fit in memory."
        val listener = CollectingListener()
        provider.stream(request, listener)
        assertEquals("Generation failed. The model may not fit in memory.", listener.error)
        assertEquals(null, listener.completed)
    }

    @Test
    fun cancel_stopsEngineAndSuppressesCompletion() {
        val listener = CollectingListener()
        val gated = FakeLocalEngine().apply { pauseAfterFirstToken = true }
        val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
        val handle = LocalProvider(gated, worker).stream(request, listener)
        val deadline = System.currentTimeMillis() + 3_000
        while (listener.deltas.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(2)
        assertEquals(listOf("Hello"), listener.deltas)

        handle.cancel()
        worker.shutdown()
        assertTrue(worker.awaitTermination(3, java.util.concurrent.TimeUnit.SECONDS))
        assertEquals(1, gated.stopCalls)
        assertEquals(null, listener.completed)
        assertEquals(null, listener.error)
        assertEquals(listOf("Hello"), listener.deltas)
    }

    @Test
    fun engineInterfaceDefaultContextIsTwoThousandTokens() {
        assertEquals(2048, com.nexusai.app.llama.LocalEngine.DEFAULT_CONTEXT_TOKENS)
        assertEquals(1024, com.nexusai.app.llama.LocalEngine.MAX_NEW_TOKENS)
    }
}
