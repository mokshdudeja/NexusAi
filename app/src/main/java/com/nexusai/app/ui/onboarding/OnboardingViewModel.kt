package com.nexusai.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexusai.app.data.models.DownloadResult
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.data.models.ModelCatalog
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.data.settings.maskApiKey
import com.nexusai.app.ui.models.ModelUiStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class OnboardingUiState(
    val page: Int = 0,
    val provider: ProviderType = ProviderType.ON_DEVICE,
    val apiKey: String = "",
    val model: String = "",
    val baseUrl: String = "",
    val downloads: Map<String, ModelUiStatus> = emptyMap(),
    val storageUsedBytes: Long = 0L,
    val error: String? = null,
) {
    val apiKeyPreview: String get() = maskApiKey(apiKey)
}

class OnboardingViewModel(
    private val settingsRepository: SettingsRepository,
    private val downloadManager: ModelDownloadManager,
    private val modelStore: ModelStore,
    val catalog: List<LocalModel> = ModelCatalog.models.take(3),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    val pageCount: Int = 3

    private val jobs = mutableMapOf<String, Job>()

    init {
        _state.update { it.copy(downloads = catalog.associate { it.id to statusFromDisk(it) }) }
    }

    private fun statusFromDisk(model: LocalModel): ModelUiStatus = when {
        modelStore.isInstalled(model) -> ModelUiStatus.Installed(model.sizeBytes, active = false)
        modelStore.hasPartial(model) -> ModelUiStatus.Paused(modelStore.partialBytes(model), model.sizeBytes)
        else -> ModelUiStatus.NotDownloaded
    }

    fun onPageChanged(page: Int) {
        _state.update { it.copy(page = page.coerceIn(0, pageCount - 1), error = null) }
    }

    fun selectProvider(type: ProviderType) {
        _state.update { current ->
            if (current.provider == type) current else current.copy(provider = type, error = null)
        }
    }

    fun setApiKey(value: String) = _state.update { it.copy(apiKey = value, error = null) }

    fun setModel(value: String) = _state.update { it.copy(model = value, error = null) }

    fun setBaseUrl(value: String) = _state.update { it.copy(baseUrl = value, error = null) }

    /** Checks the provider page before moving to model download. */
    fun validateProviderStep(): Boolean {
        val s = _state.value
        if (s.provider.isLocal) return true
        if (s.provider == ProviderType.CUSTOM) {
            val base = s.baseUrl.trim()
            if (base.isEmpty() || (!base.startsWith("http://") && !base.startsWith("https://"))) {
                _state.update { it.copy(error = "Enter a base URL that starts with http:// or https://.") }
                return false
            }
        }
        if (s.apiKey.isBlank()) {
            _state.update { it.copy(error = "Add an API key, or choose On-device to keep everything on this phone.") }
            return false
        }
        return true
    }

    /** Writes the provider choice and closes onboarding. The root screen reacts to the flag. */
    fun finish() {
        val s = _state.value
        viewModelScope.launch {
            settingsRepository.update { current ->
                // A downloaded model becomes the active on-device model when none is chosen yet.
                val activeId = if (s.provider.isLocal && current.activeModelId == null) {
                    val installed = catalog.firstOrNull { modelStore.isInstalled(it) }
                        ?: ModelCatalog.models.firstOrNull { modelStore.isInstalled(it) }
                    installed?.id
                } else {
                    current.activeModelId
                }
                current.copy(
                    provider = s.provider,
                    apiKey = if (s.provider.isLocal) current.apiKey else s.apiKey.trim(),
                    baseUrl = if (s.provider.isLocal) current.baseUrl else s.baseUrl.trim(),
                    model = if (s.provider.isLocal) current.model else s.model.trim(),
                    activeModelId = activeId,
                    onboarded = true,
                )
            }
        }
    }

    fun skip() {
        viewModelScope.launch { settingsRepository.setOnboarded(true) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun download(modelId: String) {
        val model = catalog.firstOrNull { it.id == modelId } ?: return
        if (jobs[modelId]?.isActive == true) return
        if (modelStore.isInstalled(model)) {
            setStatus(modelId, ModelUiStatus.Installed(model.sizeBytes, active = false))
            return
        }
        setStatus(modelId, ModelUiStatus.Downloading(modelStore.partialBytes(model), model.sizeBytes))
        val job = viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) {
                    downloadManager.download(model) { progress ->
                        val status = if (progress.fraction >= 1f) {
                            ModelUiStatus.Verifying
                        } else {
                            ModelUiStatus.Downloading(progress.downloadedBytes, progress.totalBytes)
                        }
                        setStatus(modelId, status)
                    }
                }
                when (result) {
                    is DownloadResult.Success -> setStatus(modelId, ModelUiStatus.Installed(result.bytes, active = false))
                    is DownloadResult.Failure -> setStatus(modelId, ModelUiStatus.Failed(result.message))
                }
            } catch (cancelled: CancellationException) {
                val partial = modelStore.partialBytes(model)
                setStatus(
                    modelId,
                    if (partial > 0L) ModelUiStatus.Paused(partial, model.sizeBytes) else ModelUiStatus.NotDownloaded,
                )
                throw cancelled
            } finally {
                jobs.remove(modelId)
                _state.update { it.copy(storageUsedBytes = with(modelStore) { storageUsedBytes() }) }
            }
        }
        jobs[modelId] = job
    }

    fun pause(modelId: String) {
        jobs[modelId]?.cancel()
    }

    private fun setStatus(modelId: String, status: ModelUiStatus) {
        _state.update { current ->
            current.copy(downloads = current.downloads + (modelId to status))
        }
    }
}
