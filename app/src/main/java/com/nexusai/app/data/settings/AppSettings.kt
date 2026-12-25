package com.nexusai.app.data.settings

/** The chat backends Nexus AI can talk to. */
enum class ProviderType(
    val id: String,
    val label: String,
    val shortLabel: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val needsKey: Boolean,
    val isLocal: Boolean,
) {
    OPENAI(
        id = "openai",
        label = "OpenAI",
        shortLabel = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        needsKey = true,
        isLocal = false,
    ),
    GEMINI(
        id = "gemini",
        label = "Google Gemini",
        shortLabel = "Gemini",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        defaultModel = "gemini-2.0-flash",
        needsKey = true,
        isLocal = false,
    ),
    ANTHROPIC(
        id = "anthropic",
        label = "Anthropic",
        shortLabel = "Anthropic",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-5-haiku-latest",
        needsKey = true,
        isLocal = false,
    ),
    GROQ(
        id = "groq",
        label = "Groq",
        shortLabel = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        needsKey = true,
        isLocal = false,
    ),
    CUSTOM(
        id = "custom",
        label = "Custom (OpenAI-compatible)",
        shortLabel = "Custom",
        defaultBaseUrl = "",
        defaultModel = "local-model",
        needsKey = true,
        isLocal = false,
    ),
    ON_DEVICE(
        id = "on_device",
        label = "On-device (llama.cpp)",
        shortLabel = "On-device",
        defaultBaseUrl = "",
        defaultModel = "",
        needsKey = false,
        isLocal = true,
    );

    companion object {
        fun fromId(id: String?): ProviderType = entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

data class AppSettings(
    val onboarded: Boolean = false,
    val provider: ProviderType = ProviderType.OPENAI,
    val apiKey: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = DEFAULT_TEMPERATURE,
    val contextLength: Int = DEFAULT_CONTEXT_LENGTH,
    val activeModelId: String? = null,
) {
    /** Base URL with the provider default filled in and no trailing slash. */
    val effectiveBaseUrl: String
        get() = baseUrl.trim().ifEmpty { provider.defaultBaseUrl }.trimEnd('/')

    /** Model name with the provider default filled in. */
    val effectiveModel: String
        get() = model.trim().ifEmpty { provider.defaultModel }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT = "You are Nexus, a concise and helpful assistant."
        const val DEFAULT_TEMPERATURE = 0.7f
        const val DEFAULT_CONTEXT_LENGTH = 20
        const val MIN_CONTEXT_LENGTH = 2
        const val MAX_CONTEXT_LENGTH = 60
        const val MAX_TEMPERATURE = 2.0f

        fun clampTemperature(value: Float): Float {
            if (value.isNaN()) return DEFAULT_TEMPERATURE
            return value.coerceIn(0f, MAX_TEMPERATURE)
        }

        fun clampContextLength(value: Int): Int = value.coerceIn(MIN_CONTEXT_LENGTH, MAX_CONTEXT_LENGTH)
    }
}

/** Shows only a short hint of the key: prefix, dots, last four characters. */
fun maskApiKey(key: String): String {
    val clean = key.trim()
    if (clean.isEmpty()) return "Not set"
    if (clean.length <= 8) return "••••••••"
    val suffix = clean.takeLast(4)
    val prefix = if (clean.length > 16 && clean.contains('-')) clean.substringBefore('-') + "-" else ""
    return "$prefix••••••••$suffix"
}
