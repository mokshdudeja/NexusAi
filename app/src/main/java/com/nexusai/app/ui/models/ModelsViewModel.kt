package com.nexusai.app.ui.models

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexusai.app.data.models.DownloadResult
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.data.models.ModelCatalog
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.settings.SettingsRepository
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

data class ModelsUiState(
    val items: List<ModelItemUi> = emptyList(),
    val storageUsedBytes: Long = 0L,
    val activeModelId: String? = null,
    val message: String? = null,
    val isLoading: Boolean = true,
)

class ModelsViewModel(
    private val downloadManager: ModelDownloadManager,
    private val modelStore: ModelStore,
    private val settingsRepository: SettingsRepository,
    private val catalog: List<LocalModel> = ModelCatalog.models,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _state = MutableStateFlow(ModelsUiState())
    val state: StateFlow<ModelsUiState> = _state.asStateFlow()

    private val jobs = mutableMapOf<String, Job>()
    private var activeModelId: String? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                activeModelId = settings.activeModelId
                refresh()
            }
        }
    }

    private fun statusFromDisk(model: LocalModel): ModelUiStatus = when {
        modelStore.isInstalled(model) -> ModelUiStatus.Installed(model.sizeBytes, model.id == activeModelId)
        modelStore.hasPartial(model) -> ModelUiStatus.Paused(modelStore.partialBytes(model), model.sizeBytes)
        else -> ModelUiStatus.NotDownloaded
    }

    /** Rebuilds the list, keeping live download states and re-reading storage from disk. */
    private fun refresh() {
        val storage = with(modelStore) { storageUsedBytes() }
        _state.update { current ->
            val previous = current.items.associateBy { it.model.id }
            val items = catalog.map { model ->
                val status = when (val old = previous[model.id]?.status) {
                    is ModelUiStatus.Downloading, ModelUiStatus.Verifying, is ModelUiStatus.Failed -> old
                    is ModelUiStatus.Installed -> old.copy(active = model.id == activeModelId)
                    else -> statusFromDisk(model)
                }
                ModelItemUi(model, status)
            }
            current.copy(
                items = items,
                storageUsedBytes = storage,
                activeModelId = activeModelId,
                isLoading = false,
            )
        }
    }

    private fun setStatus(modelId: String, status: ModelUiStatus) {
        _state.update { current ->
            current.copy(items = current.items.map { if (it.model.id == modelId) it.copy(status = status) else it })
        }
    }

    fun download(modelId: String) {
        val model = catalog.firstOrNull { it.id == modelId } ?: return
        if (jobs[modelId]?.isActive == true) return
        if (modelStore.isInstalled(model)) {
            refresh()
            return
        }
        val startBytes = modelStore.partialBytes(model)
        setStatus(modelId, ModelUiStatus.Downloading(startBytes, model.sizeBytes))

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
                    is DownloadResult.Success -> {
                        // The first ready model becomes active so chat works right after the download.
                        val becomesActive = activeModelId == null
                        if (becomesActive) {
                            settingsRepository.setActiveModel(modelId)
                            activeModelId = modelId
                        }
                        setStatus(modelId, ModelUiStatus.Installed(result.bytes, modelId == activeModelId))
                        _state.update {
                            it.copy(
                                message = if (becomesActive) {
                                    "${model.name} is ready and is now the active model."
                                } else {
                                    "${model.name} is ready. Tap Use this model to chat with it."
                                },
                            )
                        }
                    }
                    is DownloadResult.Failure -> {
                        setStatus(modelId, ModelUiStatus.Failed(result.message))
                    }
                }
                refresh()
            } catch (cancelled: CancellationException) {
                val partial = modelStore.partialBytes(model)
                val status = when {
                    modelStore.isInstalled(model) -> ModelUiStatus.Installed(model.sizeBytes, modelId == activeModelId)
                    partial > 0L -> ModelUiStatus.Paused(partial, model.sizeBytes)
                    else -> ModelUiStatus.NotDownloaded
                }
                setStatus(modelId, status)
                _state.update { it.copy(message = "Download paused. Resume to continue from where it stopped.") }
                refresh()
                throw cancelled
            } finally {
                jobs.remove(modelId)
            }
        }
        jobs[modelId] = job
    }

    fun pause(modelId: String) {
        jobs[modelId]?.cancel()
    }

    fun delete(modelId: String) {
        val model = catalog.firstOrNull { it.id == modelId } ?: return
        jobs.remove(modelId)?.cancel()
        viewModelScope.launch {
            withContext(ioDispatcher) { modelStore.delete(model) }
            if (activeModelId == modelId) {
                settingsRepository.setActiveModel(null)
                activeModelId = null
            }
            setStatus(modelId, ModelUiStatus.NotDownloaded)
            _state.update { it.copy(message = "${model.name} deleted.") }
            refresh()
        }
    }

    fun setActive(modelId: String) {
        val model = catalog.firstOrNull { it.id == modelId } ?: return
        if (!modelStore.isInstalled(model)) {
            _state.update { it.copy(message = "Download ${model.name} before you set it active.") }
            return
        }
        viewModelScope.launch {
            settingsRepository.setActiveModel(modelId)
            activeModelId = modelId
            _state.update { it.copy(message = "${model.name} is now the active model.") }
            refresh()
        }
    }

    fun clearMessage() {
        _state.update { it.copy(message = null) }
    }
}
