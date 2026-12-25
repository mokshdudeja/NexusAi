package com.nexusai.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexusai.app.data.models.ModelCatalog
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.data.settings.maskApiKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class SettingsForm(
    val provider: ProviderType = ProviderType.OPENAI,
    val apiKey: String = "",
    val baseUrl: String = "",
    val model: String = "",
    val systemPrompt: String = AppSettings.DEFAULT_SYSTEM_PROMPT,
    val temperature: Float = AppSettings.DEFAULT_TEMPERATURE,
    val contextLength: Int = AppSettings.DEFAULT_CONTEXT_LENGTH,
)

data class SettingsUiState(
    val form: SettingsForm = SettingsForm(),
    val baseline: SettingsForm = SettingsForm(),
    val loaded: Boolean = false,
    val savedOnce: Boolean = false,
    val error: String? = null,
    val activeModelId: String? = null,
) {
    val hasChanges: Boolean get() = loaded && form != baseline
    val apiKeyPreview: String get() = maskApiKey(form.apiKey)
    val activeModelName: String get() = ModelCatalog.byId(activeModelId)?.name ?: "None selected"
}

private fun AppSettings.toForm() = SettingsForm(
    provider = provider,
    apiKey = apiKey,
    baseUrl = baseUrl,
    model = model,
    systemPrompt = systemPrompt,
    temperature = temperature,
    contextLength = contextLength,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val settings = settingsRepository.settings.first()
            val form = settings.toForm()
            _state.value = SettingsUiState(
                form = form,
                baseline = form,
                loaded = true,
                activeModelId = settings.activeModelId,
            )
        }
    }

    private fun edit(block: (SettingsForm) -> SettingsForm) {
        _state.update { it.copy(form = block(it.form), error = null) }
    }

    fun setProvider(type: ProviderType) {
        _state.update { current ->
            if (current.form.provider == type) return@update current
            current.copy(
                form = current.form.copy(provider = type, apiKey = "", baseUrl = "", model = ""),
                savedOnce = false,
                error = null,
            )
        }
    }

    fun setApiKey(value: String) = edit { it.copy(apiKey = value) }

    fun setBaseUrl(value: String) = edit { it.copy(baseUrl = value) }

    fun setModel(value: String) = edit { it.copy(model = value) }

    fun setSystemPrompt(value: String) = edit { it.copy(systemPrompt = value) }

    fun setTemperature(value: Float) = edit {
        it.copy(temperature = AppSettings.clampTemperature((value * 10f).roundToInt() / 10f))
    }

    fun setContextLength(value: Int) = edit {
        it.copy(contextLength = AppSettings.clampContextLength(value))
    }

    fun reset() {
        _state.update { it.copy(form = it.baseline, savedOnce = false, error = null) }
    }

    fun save() {
        val form = _state.value.form
        val base = form.baseUrl.trim()
        if (form.provider == ProviderType.CUSTOM) {
            if (base.isEmpty()) {
                _state.update { it.copy(error = "Enter the base URL of your OpenAI-compatible server.") }
                return
            }
            if (!base.startsWith("http://") && !base.startsWith("https://")) {
                _state.update { it.copy(error = "The base URL must start with http:// or https://.") }
                return
            }
        }
        if (!form.provider.isLocal && form.apiKey.isBlank()) {
            _state.update { it.copy(error = "Add an API key for ${form.provider.label}, or switch to On-device.") }
            return
        }
        if (form.systemPrompt.isBlank()) {
            _state.update { it.copy(error = "The system prompt cannot be empty.") }
            return
        }

        val clean = form.copy(
            apiKey = form.apiKey.trim(),
            baseUrl = base,
            model = form.model.trim(),
            temperature = AppSettings.clampTemperature(form.temperature),
            contextLength = AppSettings.clampContextLength(form.contextLength),
        )
        viewModelScope.launch {
            try {
                settingsRepository.update {
                    it.copy(
                        provider = clean.provider,
                        apiKey = clean.apiKey,
                        baseUrl = clean.baseUrl,
                        model = clean.model,
                        systemPrompt = clean.systemPrompt,
                        temperature = clean.temperature,
                        contextLength = clean.contextLength,
                    )
                }
                _state.update { it.copy(form = clean, baseline = clean, savedOnce = true, error = null) }
            } catch (t: Throwable) {
                _state.update { it.copy(error = "Could not save settings: ${t.message ?: "unknown error"}") }
            }
        }
    }
}
