package com.nexusai.app.provider

import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.domain.PromptBuilder
import com.nexusai.app.llama.LocalEngine
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class ProviderFactory(
    transport: HttpTransport,
    private val localEngine: LocalEngine,
    private val ioExecutor: Executor = Executors.newCachedThreadPool(),
) : ProviderResolver {

    private val openAi = OpenAiCompatibleProvider("OpenAI", transport)
    private val groq = OpenAiCompatibleProvider("Groq", transport)
    private val custom = OpenAiCompatibleProvider("Custom", transport)
    private val anthropic = AnthropicProvider("Anthropic", transport)
    private val gemini = GeminiProvider("Google Gemini", transport)
    private val local = LocalProvider(localEngine, ioExecutor)

    override fun providerFor(type: ProviderType): AiProvider = when (type) {
        ProviderType.OPENAI -> openAi
        ProviderType.GROQ -> groq
        ProviderType.CUSTOM -> custom
        ProviderType.ANTHROPIC -> anthropic
        ProviderType.GEMINI -> gemini
        ProviderType.ON_DEVICE -> local
    }

    override fun createRequest(settings: AppSettings, history: List<ContextMessage>): ProviderRequest {
        val isLocal = settings.provider.isLocal
        val messages = if (isLocal) {
            PromptBuilder.forLocal(settings.systemPrompt, history, settings.contextLength)
        } else {
            PromptBuilder.forCloud(history, settings.contextLength)
        }
        return ProviderRequest(
            model = settings.effectiveModel,
            baseUrl = settings.effectiveBaseUrl,
            apiKey = settings.apiKey,
            systemPrompt = if (isLocal) "" else settings.systemPrompt.trim(),
            messages = messages,
            temperature = settings.temperature,
        )
    }
}
