package com.nexusai.app.fakes

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.db.ChatDao
import com.nexusai.app.data.db.ChatEntity
import com.nexusai.app.data.db.ChatSummary
import com.nexusai.app.data.db.MessageEntity
import com.nexusai.app.data.models.DownloadResponse
import com.nexusai.app.data.models.DownloadClient
import com.nexusai.app.data.models.LocalModel
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.models.OkHttpDownloadClient
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.data.settings.StringCipher
import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.domain.PromptBuilder
import com.nexusai.app.llama.LocalEngine
import com.nexusai.app.llama.LocalLoadResult
import com.nexusai.app.llama.LocalStreamResult
import com.nexusai.app.provider.AiProvider
import com.nexusai.app.provider.HttpCallHandle
import com.nexusai.app.provider.HttpTransport
import com.nexusai.app.provider.ProviderRequest
import com.nexusai.app.provider.ProviderResolver
import com.nexusai.app.provider.StreamHandle
import com.nexusai.app.provider.StreamListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.datastore.preferences.core.emptyPreferences
import java.io.File
import java.util.Base64

class FakeCipher : StringCipher {
    var failDecrypt = false
    var failEncrypt = false

    override fun encrypt(plain: String): String {
        if (failEncrypt) throw IllegalStateException("encrypt failed")
        return "enc:" + Base64.getEncoder().encodeToString(plain.reversed().toByteArray(Charsets.UTF_8))
    }

    override fun decrypt(cipher: String): String {
        if (failDecrypt) throw IllegalStateException("decrypt failed")
        if (!cipher.startsWith("enc:")) return ""
        return runCatching {
            String(Base64.getDecoder().decode(cipher.removePrefix("enc:")), Charsets.UTF_8).reversed()
        }.getOrDefault("")
    }
}

/** A small in-memory DataStore. The JVM file store in DataStore 1.1 uses a rename that fails on Windows for a second write. */
class InMemoryPreferencesStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
    private val state = MutableStateFlow(initial)
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences = mutex.withLock {
        val updated = transform(state.value)
        state.value = updated
        updated
    }
}

/** In-memory settings store with a fake cipher, so tests stay deterministic and fast. */
class SettingsFixture(@Suppress("UNUSED_PARAMETER") tmp: File) {
    val dataStore: DataStore<Preferences> = InMemoryPreferencesStore()
    val cipher = FakeCipher()
    val repository = SettingsRepository(dataStore, cipher)

    suspend fun rawString(key: Preferences.Key<String>): String? = dataStore.data.first()[key]

    fun close() = Unit
}

class FakeChatDao : ChatDao {
    private val chats = MutableStateFlow<List<ChatEntity>>(emptyList())
    private val messages = MutableStateFlow<List<MessageEntity>>(emptyList())
    private var nextChatId = 1L
    private var nextMessageId = 1L

    override fun observeChats(): Flow<List<ChatSummary>> = combine(chats, messages) { chatList, messageList ->
        chatList
            .sortedWith(compareByDescending<ChatEntity> { it.updatedAt }.thenByDescending { it.id })
            .map { chat ->
                val own = messageList.filter { it.chatId == chat.id }
                ChatSummary(
                    id = chat.id,
                    title = chat.title,
                    createdAt = chat.createdAt,
                    updatedAt = chat.updatedAt,
                    messageCount = own.size,
                    lastMessage = own.maxWithOrNull(compareBy<MessageEntity> { it.createdAt }.thenBy { it.id })?.content,
                )
            }
    }

    override suspend fun getChat(id: Long): ChatEntity? = chats.value.firstOrNull { it.id == id }

    override fun observeChat(id: Long): Flow<ChatEntity?> = chats.map { list -> list.firstOrNull { it.id == id } }

    override fun observeMessages(chatId: Long): Flow<List<MessageEntity>> = messages.map { list ->
        list.filter { it.chatId == chatId }.sortedWith(compareBy<MessageEntity> { it.createdAt }.thenBy { it.id })
    }

    override suspend fun getMessages(chatId: Long): List<MessageEntity> = observeMessages(chatId).first()

    override suspend fun insertChat(chat: ChatEntity): Long {
        val id = if (chat.id != 0L) chat.id else nextChatId++
        chats.value = chats.value + chat.copy(id = id)
        return id
    }

    override suspend fun insertMessage(message: MessageEntity): Long {
        val id = nextMessageId++
        messages.value = messages.value + message.copy(id = id)
        return id
    }

    override suspend fun renameChat(id: Long, title: String, updatedAt: Long) {
        chats.value = chats.value.map { if (it.id == id) it.copy(title = title, updatedAt = updatedAt) else it }
    }

    override suspend fun touchChat(id: Long, updatedAt: Long) {
        chats.value = chats.value.map { if (it.id == id) it.copy(updatedAt = updatedAt) else it }
    }

    override suspend fun updateMessage(id: Long, content: String) {
        messages.value = messages.value.map { if (it.id == id) it.copy(content = content) else it }
    }

    override suspend fun deleteChat(id: Long) {
        chats.value = chats.value.filterNot { it.id == id }
        messages.value = messages.value.filterNot { it.chatId == id }
    }
}

fun testModel(size: Int, id: String = "test-model", name: String = "Test Model"): LocalModel = LocalModel(
    id = id,
    name = name,
    sizeBytes = size.toLong(),
    params = "1B",
    quant = "Q4_K_M",
    description = "A model for tests.",
    url = "https://example.test/$id.gguf",
    fileName = "$id.gguf",
)

class FakeDownloadClient(private val server: FakeServer) : DownloadClient {
    val rangeRequests = mutableListOf<Long>()
    val urls = mutableListOf<String>()

    override suspend fun get(
        url: String,
        rangeStart: Long,
        onStart: (DownloadResponse) -> Unit,
        onBytes: (ByteArray, Int) -> Unit,
    ) {
        urls += url
        rangeRequests += rangeStart
        server.respond(rangeStart, onStart, onBytes)
    }
}

class FakeServer(
    val content: ByteArray,
    private val ignoreRange: Boolean = false,
    private val statusOverride: Int? = null,
    private val chunkSize: Int = 7,
) {
    var requests = 0

    fun respond(rangeStart: Long, onStart: (DownloadResponse) -> Unit, onBytes: (ByteArray, Int) -> Unit) {
        requests++
        val status = statusOverride ?: if (rangeStart > 0 && !ignoreRange) 206 else 200
        onStart(DownloadResponse(status, if (status == 206) content.size - rangeStart else content.size.toLong()))
        if (status != 200 && status != 206) return
        var position = if (status == 206) rangeStart.toInt() else 0
        while (position < content.size) {
            val length = minOf(chunkSize, content.size - position)
            onBytes(content.copyOfRange(position, position + length), length)
            position += length
        }
    }
}

/** Sends the first chunk, then waits until [open] is set or the caller is cancelled. */
class GatedDownloadClient(private val content: ByteArray, val openOnFirstCall: Boolean = false) : DownloadClient {
    @Volatile
    var open: Boolean = openOnFirstCall
    val rangeRequests = mutableListOf<Long>()
    private val gate = kotlinx.coroutines.CompletableDeferred<Unit>()

    override suspend fun get(
        url: String,
        rangeStart: Long,
        onStart: (DownloadResponse) -> Unit,
        onBytes: (ByteArray, Int) -> Unit,
    ) {
        rangeRequests += rangeStart
        val status = if (rangeStart > 0) 206 else 200
        onStart(DownloadResponse(status, if (status == 206) content.size - rangeStart else content.size.toLong()))
        val start = if (status == 206) rangeStart.toInt() else 0
        val firstEnd = minOf(content.size, start + 20)
        if (firstEnd > start) {
            val chunk = content.copyOfRange(start, firstEnd)
            onBytes(chunk, chunk.size)
        }
        if (!open) gate.await()
        var position = firstEnd
        while (position < content.size) {
            val length = minOf(10, content.size - position)
            onBytes(content.copyOfRange(position, position + length), length)
            position += length
        }
    }
}

class TransferEnvironment(tmp: File, private val client: DownloadClient, catalog: List<LocalModel>) {
    val store = ModelStore(File(tmp, "models"))
    val manager = ModelDownloadManager(store, client)
    val catalog = catalog
}

class FakeHttpTransport : HttpTransport {
    data class Call(
        val url: String,
        val headers: Map<String, String>,
        val body: String,
        val onLine: (String) -> Unit,
        val onClosed: (String?) -> Unit,
    )

    val calls = mutableListOf<Call>()
    var cancelCount = 0
        private set

    val last: Call get() = calls.last()

    override fun postStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        onLine: (String) -> Unit,
        onClosed: (String?) -> Unit,
    ): HttpCallHandle {
        calls += Call(url, headers, body, onLine, onClosed)
        return object : HttpCallHandle {
            override fun cancel() {
                cancelCount++
            }
        }
    }
}

fun noopHandle(): StreamHandle = object : StreamHandle {
    override fun cancel() = Unit
}

class FakeAiProvider(override val displayName: String = "Fake") : AiProvider {
    val requests = mutableListOf<ProviderRequest>()
    var cancelCount = 0
        private set
    var behavior: (ProviderRequest, StreamListener) -> StreamHandle = { _, listener ->
        listener.onComplete("")
        noopHandle()
    }

    override fun stream(request: ProviderRequest, listener: StreamListener): StreamHandle {
        requests += request
        return behavior(request, listener)
    }

    fun handle(): StreamHandle = object : StreamHandle {
        override fun cancel() {
            cancelCount++
        }
    }
}

class FakeProviderResolver(val provider: AiProvider = FakeAiProvider()) : ProviderResolver {
    val histories = mutableListOf<List<ContextMessage>>()
    val providerTypes = mutableListOf<ProviderType>()

    override fun providerFor(type: ProviderType): AiProvider {
        providerTypes += type
        return provider
    }

    override fun createRequest(settings: AppSettings, history: List<ContextMessage>): ProviderRequest {
        histories += history
        val messages = if (settings.provider.isLocal) {
            PromptBuilder.forLocal(settings.systemPrompt, history, settings.contextLength)
        } else {
            PromptBuilder.forCloud(history, settings.contextLength)
        }
        return ProviderRequest(
            model = settings.effectiveModel,
            baseUrl = settings.effectiveBaseUrl,
            apiKey = settings.apiKey,
            systemPrompt = if (settings.provider.isLocal) "" else settings.systemPrompt,
            messages = messages,
            temperature = settings.temperature,
        )
    }
}

class FakeLocalEngine : LocalEngine {
    var available = true
    var loadResult: LocalLoadResult = LocalLoadResult.Success
    var tokens: List<String> = listOf("Hello", " from", " the", " phone")
    var failure: String? = null
    var generated = 0
        private set
    var loadCalls = 0
        private set
    var releases = 0
        private set
    var stopCalls = 0
        private set
    /** When true, generation waits after the first token until [stop] is called. */
    @Volatile
    var pauseAfterFirstToken: Boolean = false
    var loadedPath: String? = null
        private set
    var lastMessages: List<ContextMessage> = emptyList()
        private set
    var lastTemperature: Float = -1f
        private set
    private var loaded = false

    override val isAvailable: Boolean get() = available

    override fun isLoaded(): Boolean = loaded

    override suspend fun load(modelPath: String, contextLength: Int): LocalLoadResult {
        loadCalls++
        loadedPath = modelPath
        val result = loadResult
        if (result is LocalLoadResult.Success) loaded = true
        return result
    }

    override fun generate(
        messages: List<ContextMessage>,
        temperature: Float,
        onDelta: (String) -> Unit,
        shouldStop: () -> Boolean,
    ): LocalStreamResult {
        generated++
        lastMessages = messages
        lastTemperature = temperature
        failure?.let { return LocalStreamResult.Failure(it) }
        val text = StringBuilder()
        for (token in tokens) {
            if (shouldStop()) return LocalStreamResult.Stopped(text.toString())
            text.append(token)
            onDelta(token)
            if (pauseAfterFirstToken) {
                val deadline = System.currentTimeMillis() + 3_000
                while (!shouldStop() && System.currentTimeMillis() < deadline) Thread.sleep(2)
                if (shouldStop()) return LocalStreamResult.Stopped(text.toString())
            }
        }
        return LocalStreamResult.Completed(text.toString())
    }

    override fun stop() {
        stopCalls++
    }

    override fun release() {
        releases++
        loaded = false
    }
}

fun chatRepositoryWith(dao: FakeChatDao = FakeChatDao(), clock: () -> Long = System::currentTimeMillis): ChatRepository =
    ChatRepository(dao, clock)

/** Test helper for the real manager, used by the ViewModel tests. */
fun downloadManagerFor(tmp: File, client: DownloadClient): ModelDownloadManager =
    ModelDownloadManager(ModelStore(File(tmp, "models")), client)

@Suppress("unused")
private val unusedImportGuard = OkHttpDownloadClient::class
