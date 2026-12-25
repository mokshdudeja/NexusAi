package com.nexusai.app.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.ChatRole
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.data.models.ModelCatalog
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.domain.ChatTitle
import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.llama.LocalEngine
import com.nexusai.app.llama.LocalLoadResult
import com.nexusai.app.provider.ProviderResolver
import com.nexusai.app.provider.StreamHandle
import com.nexusai.app.provider.StreamListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiMessage(
    val id: Long,
    val role: ChatRole,
    val content: String,
)

data class ChatUiState(
    val chatId: Long? = null,
    val title: String = ChatTitle.DEFAULT_TITLE,
    val modelLabel: String = "",
    val isLocalProvider: Boolean = false,
    val hasActiveLocalModel: Boolean = false,
    val messages: List<UiMessage> = emptyList(),
    /** Non-null while a reply streams in; it may be empty (cursor only). */
    val streamingReply: String? = null,
    val input: String = "",
    val isStreaming: Boolean = false,
    val isLoading: Boolean = true,
    val error: String? = null,
)

private data class StreamOutcome(val text: String, val error: String?, val stopped: Boolean, val emptyReply: Boolean = false)

private class ActiveStream(val streamed: StringBuilder, val done: CompletableDeferred<StreamOutcome>) {
    var handle: StreamHandle? = null

    @Volatile
    var active: Boolean = true
}

class ChatViewModel(
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val providerResolver: ProviderResolver,
    private val localEngine: LocalEngine,
    private val modelStore: ModelStore,
    private val initialChatId: Long? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var messagesJob: Job? = null
    private var streamJob: Job? = null
    private var activeStream: ActiveStream? = null

    init {
        if (initialChatId != null && initialChatId > 0L) {
            _state.update { it.copy(chatId = initialChatId) }
            observeChat(initialChatId)
        } else {
            _state.update { it.copy(isLoading = false) }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update {
                    it.copy(
                        modelLabel = modelLabelFor(settings),
                        isLocalProvider = settings.provider.isLocal,
                        hasActiveLocalModel = settings.provider.isLocal && ModelCatalog.byId(settings.activeModelId) != null,
                    )
                }
            }
        }
    }

    fun onInputChange(value: String) {
        _state.update { it.copy(input = value) }
    }

    fun sendSample(prompt: String) {
        if (_state.value.isStreaming) return
        _state.update { it.copy(input = prompt) }
        send()
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun send() {
        val text = _state.value.input.trim()
        if (text.isEmpty() || _state.value.isStreaming) return
        _state.update { it.copy(input = "", isStreaming = true, streamingReply = "", error = null) }

        streamJob = viewModelScope.launch {
            try {
                val settings = settingsRepository.settings.first()
                val chatId = ensureChat(text)
                // Fall back to any installed model when the active one is not set.
                val localModel: LocalModel? = if (settings.provider.isLocal) {
                    ModelCatalog.byId(settings.activeModelId)
                        ?: ModelCatalog.models.firstOrNull { modelStore.isInstalled(it) }
                } else {
                    null
                }
                val modelName: String? = if (settings.provider.isLocal) localModel?.name else settings.effectiveModel
                chatRepository.addMessage(chatId, ChatRole.USER, text, modelName)

                if (settings.provider.isLocal) {
                    val model = localModel
                    if (model == null) {
                        fail("No on-device model is selected. Open Models, download one and tap Use this model.")
                        return@launch
                    }
                    if (model.id != settings.activeModelId) {
                        runCatching { settingsRepository.setActiveModel(model.id) }
                    }
                    val loaded = withContext(ioDispatcher) {
                        localEngine.load(modelStore.path(model), LocalEngine.DEFAULT_CONTEXT_TOKENS)
                    }
                    if (loaded is LocalLoadResult.Failure) {
                        fail("Could not load ${model.name}: ${loaded.message}")
                        return@launch
                    }
                }

                val history = chatRepository.getMessages(chatId)
                    .map { ContextMessage(ChatRole.fromId(it.role).id, it.content) }
                val provider = providerResolver.providerFor(settings.provider)
                val request = providerResolver.createRequest(settings, history)

                val streamed = StringBuilder()
                val done = CompletableDeferred<StreamOutcome>()
                val active = ActiveStream(streamed, done)
                activeStream = active

                val handle = provider.stream(request, object : StreamListener {
                    override fun onDelta(text: String) {
                        if (!active.active) return
                        streamed.append(text)
                        _state.update { it.copy(streamingReply = streamed.toString()) }
                    }

                    override fun onComplete(fullText: String) {
                        if (!done.isCompleted) {
                            done.complete(StreamOutcome(fullText.ifEmpty { streamed.toString() }, null, stopped = false))
                        }
                    }

                    override fun onError(message: String) {
                        if (!done.isCompleted) {
                            done.complete(StreamOutcome(streamed.toString(), message, stopped = false))
                        }
                    }
                })
                active.handle = handle

                val outcome = done.await()
                active.active = false
                if (activeStream === active) activeStream = null

                val reply = outcome.text.trim()
                if (reply.isNotEmpty()) {
                    chatRepository.addMessage(chatId, ChatRole.ASSISTANT, reply, modelName)
                }
                when {
                    outcome.error != null && reply.isNotEmpty() ->
                        _state.update { it.copy(error = "Reply cut short: ${outcome.error}") }
                    outcome.error != null ->
                        _state.update { it.copy(error = outcome.error) }
                    reply.isEmpty() && !outcome.stopped ->
                        _state.update { it.copy(error = "The model returned an empty reply.") }
                    else -> Unit
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                fail(t.message?.takeIf { it.isNotBlank() } ?: "Something went wrong while sending the message.")
            } finally {
                activeStream?.let { it.active = false }
                activeStream = null
                _state.update { it.copy(isStreaming = false, streamingReply = null) }
            }
        }
    }

    /** Stops the current reply. Text that already arrived is saved as the assistant message. */
    fun stop() {
        val active = activeStream ?: return
        active.active = false
        runCatching { active.handle?.cancel() }
        if (!active.done.isCompleted) {
            active.done.complete(StreamOutcome(active.streamed.toString(), null, stopped = true))
        }
    }

    private fun fail(message: String) {
        _state.update { it.copy(error = message) }
    }

    private suspend fun ensureChat(firstMessage: String): Long {
        _state.value.chatId?.let { return it }
        val title = ChatTitle.fromFirstMessage(firstMessage)
        val id = chatRepository.createChat(title)
        _state.update { it.copy(chatId = id, title = title, isLoading = false) }
        observeChat(id)
        return id
    }

    private fun observeChat(chatId: Long) {
        messagesJob?.cancel()
        messagesJob = viewModelScope.launch {
            combine(chatRepository.observeChat(chatId), chatRepository.observeMessages(chatId)) { chat, messages ->
                chat to messages
            }.collect { (chat, messages) ->
                _state.update {
                    it.copy(
                        title = chat?.title ?: ChatTitle.DEFAULT_TITLE,
                        messages = messages.map { message ->
                            UiMessage(message.id, ChatRole.fromId(message.role), message.content)
                        },
                        isLoading = false,
                    )
                }
            }
        }
    }

    private fun modelLabelFor(settings: AppSettings): String {
        if (!settings.provider.isLocal) return settings.effectiveModel
        val model: LocalModel? = ModelCatalog.byId(settings.activeModelId)
        return model?.let { "${it.params} · on-device" } ?: "No model"
    }

    companion object {
        val SAMPLE_PROMPTS = listOf(
            "Explain how on-device AI keeps my chats private.",
            "Draft a short, friendly email to reschedule a meeting.",
            "Give me a 20-minute home workout with no equipment.",
            "Write a Kotlin function that reverses a string.",
        )
    }
}
