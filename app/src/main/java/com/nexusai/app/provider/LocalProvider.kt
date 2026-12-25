package com.nexusai.app.provider

import com.nexusai.app.llama.LocalEngine
import com.nexusai.app.llama.LocalStreamResult
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** On-device provider: runs the loaded llama.cpp model on a worker thread and streams tokens. */
class LocalProvider(
    private val engine: LocalEngine,
    private val executor: Executor,
) : AiProvider {

    override val displayName: String = "On-device"

    override fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle {
        val cancelled = AtomicBoolean(false)
        val session = StreamSession(listener)
        executor.execute {
            try {
                val result = engine.generate(
                    messages = request.messages,
                    temperature = request.temperature,
                    onDelta = { piece -> session.delta(piece) },
                    shouldStop = { cancelled.get() },
                )
                when (result) {
                    is LocalStreamResult.Completed -> session.complete()
                    is LocalStreamResult.Stopped -> session.complete()
                    is LocalStreamResult.Failure -> session.fail(result.message)
                }
            } catch (t: Throwable) {
                session.fail(t.message ?: "On-device generation failed.")
            }
        }
        return object : StreamHandle {
            override fun cancel() {
                cancelled.set(true)
                session.cancel()
                runCatching { engine.stop() }
            }
        }
    }
}
