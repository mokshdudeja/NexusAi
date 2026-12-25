package com.nexusai.app

import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.ChatRole
import com.nexusai.app.data.models.ModelCatalog
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.fakes.FakeAiProvider
import com.nexusai.app.fakes.FakeChatDao
import com.nexusai.app.fakes.FakeHttpTransport
import com.nexusai.app.fakes.FakeLocalEngine
import com.nexusai.app.fakes.FakeProviderResolver
import com.nexusai.app.fakes.SettingsFixture
import com.nexusai.app.llama.LocalLoadResult
import com.nexusai.app.provider.ProviderFactory
import com.nexusai.app.provider.StreamListener
import com.nexusai.app.ui.chat.ChatViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executor

// Main is set in @Before and never reset: viewModelScope collectors from earlier tests stay
// parked on their own idle test scheduler instead of dispatching to a missing Main.
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()

    private lateinit var fixture: SettingsFixture
    private val dao = FakeChatDao()
    private val repo = ChatRepository(dao)
    private val provider = FakeAiProvider()
    private val resolver = FakeProviderResolver(provider)
    private val localEngine = FakeLocalEngine()
    private lateinit var modelStore: ModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        fixture = SettingsFixture(temp.root)
        modelStore = ModelStore(File(temp.root, "models"))
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun createViewModel(chatId: Long? = null): ChatViewModel = ChatViewModel(
        chatRepository = repo,
        settingsRepository = fixture.repository,
        providerResolver = resolver,
        localEngine = localEngine,
        modelStore = modelStore,
        initialChatId = chatId,
        ioDispatcher = dispatcher,
    )

    private suspend fun setCloudSettings(key: String = "sk-test-key", contextLength: Int = 20) {
        fixture.repository.update {
            it.copy(provider = ProviderType.OPENAI, apiKey = key, model = "gpt-test", contextLength = contextLength)
        }
    }

    @Test
    fun newChat_startsEmptyWithModelLabelFromSettings() = runTest(dispatcher) {
        setCloudSettings()
        val vm = createViewModel()
        advanceUntilIdle()
        val state = vm.state.value
        assertNull(state.chatId)
        assertTrue(state.messages.isEmpty())
        assertFalse(state.isLoading)
        assertEquals("gpt-test", state.modelLabel)
        assertFalse(state.isLocalProvider)
        assertFalse(state.isStreaming)
    }

    @Test
    fun blankInput_doesNotSendOrCreateChat() = runTest(dispatcher) {
        setCloudSettings()
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("   ")
        vm.send()
        advanceUntilIdle()
        assertTrue(provider.requests.isEmpty())
        assertTrue(repo.observeChats().first().isEmpty())
    }

    @Test
    fun inputChange_updatesStateAndClearsAfterSend() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onDelta("Hi")
            l.onComplete("Hi")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hello Nexus")
        assertEquals("Hello Nexus", vm.state.value.input)
        vm.send()
        advanceUntilIdle()
        assertEquals("", vm.state.value.input)
        assertFalse(vm.state.value.isStreaming)
        assertNull(vm.state.value.streamingReply)
    }

    @Test
    fun send_savesUserAndAssistantAndCreatesTitledChat() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onDelta("Hello")
            l.onDelta(" there")
            l.onComplete("Hello there")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Explain GGUF files")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertNotNull(state.chatId)
        assertEquals("Explain GGUF files", state.title)
        assertEquals(listOf(ChatRole.USER, ChatRole.ASSISTANT), state.messages.map { it.role })
        assertEquals(listOf("Explain GGUF files", "Hello there"), state.messages.map { it.content })
        assertNull(state.error)

        val chat = dao.getChat(state.chatId!!)!!
        assertEquals("Explain GGUF files", chat.title)
        assertEquals(2, repo.getMessages(chat.id).size)
        assertEquals("gpt-test", provider.requests.single().model)
        assertEquals("sk-test-key", provider.requests.single().apiKey)
    }

    @Test
    fun send_streamsDeltasThroughStreamingReply() = runTest(dispatcher) {
        setCloudSettings()
        var captured: StreamListener? = null
        provider.behavior = { _, l ->
            captured = l
            l.onDelta("Par")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()

        val streaming = vm.state.value
        assertTrue(streaming.isStreaming)
        assertEquals("Par", streaming.streamingReply)

        captured!!.onDelta("tial")
        advanceUntilIdle()
        assertEquals("Partial", vm.state.value.streamingReply)

        captured!!.onComplete("Partial")
        advanceUntilIdle()
        assertFalse(vm.state.value.isStreaming)
        assertNull(vm.state.value.streamingReply)
        assertEquals("Partial", vm.state.value.messages.last().content)
    }

    @Test
    fun stop_savesPartialReplyAndEndsStreaming() = runTest(dispatcher) {
        setCloudSettings()
        var captured: StreamListener? = null
        provider.behavior = { _, l ->
            captured = l
            l.onDelta("First part")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Tell me a story")
        vm.send()
        advanceUntilIdle()
        assertTrue(vm.state.value.isStreaming)

        vm.stop()
        advanceUntilIdle()

        assertFalse(vm.state.value.isStreaming)
        assertNull(vm.state.value.streamingReply)
        assertEquals(1, provider.cancelCount)
        assertEquals("First part", vm.state.value.messages.last().content)
        assertEquals(ChatRole.ASSISTANT, vm.state.value.messages.last().role)

        // Late events after stop are ignored.
        captured!!.onDelta(" late")
        captured!!.onComplete("First part late")
        advanceUntilIdle()
        assertEquals("First part", vm.state.value.messages.last().content)
        assertNull(vm.state.value.streamingReply)
    }

    @Test
    fun stop_withoutActiveStream_doesNothing() = runTest(dispatcher) {
        setCloudSettings()
        val vm = createViewModel()
        advanceUntilIdle()
        vm.stop()
        advanceUntilIdle()
        assertEquals(0, provider.cancelCount)
        assertFalse(vm.state.value.isStreaming)
    }

    @Test
    fun providerError_showsErrorAndKeepsOnlyUserMessage() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onError("The API key was rejected (401). Check it in Settings.")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals("The API key was rejected (401). Check it in Settings.", state.error)
        assertFalse(state.isStreaming)
        assertNull(state.streamingReply)
        assertEquals(1, state.messages.size)
        assertEquals(ChatRole.USER, state.messages.single().role)
    }

    @Test
    fun errorAfterPartial_savesPartialAndAnnotatesError() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onDelta("Half an answer")
            l.onError("Connection lost")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals("Reply cut short: Connection lost", state.error)
        assertEquals("Half an answer", state.messages.last().content)
        assertEquals(ChatRole.ASSISTANT, state.messages.last().role)
    }

    @Test
    fun emptyReply_setsError() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onComplete("")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()
        assertEquals("The model returned an empty reply.", vm.state.value.error)
        assertEquals(1, vm.state.value.messages.size)
    }

    @Test
    fun send_sendsOnlyLastNAndDropsOldMessages() = runTest(dispatcher) {
        setCloudSettings(contextLength = 2)
        val chatId = repo.createChat("Existing")
        repo.addMessage(chatId, ChatRole.USER, "old one")
        repo.addMessage(chatId, ChatRole.ASSISTANT, "old reply")
        repo.addMessage(chatId, ChatRole.USER, "recent question")
        provider.behavior = { _, l ->
            l.onComplete("answer")
            provider.handle()
        }
        val vm = createViewModel(chatId)
        advanceUntilIdle()
        vm.onInputChange("newest question")
        vm.send()
        advanceUntilIdle()

        val sent = provider.requests.single().messages.map { it.content }
        assertEquals(listOf("recent question", "newest question"), sent)
    }

    @Test
    fun openExistingChat_loadsTitleAndMessages() = runTest(dispatcher) {
        setCloudSettings()
        val chatId = repo.createChat("Saved chat")
        repo.addMessage(chatId, ChatRole.USER, "Question")
        repo.addMessage(chatId, ChatRole.ASSISTANT, "Answer")
        val vm = createViewModel(chatId)
        advanceUntilIdle()
        val state = vm.state.value
        assertEquals(chatId, state.chatId)
        assertEquals("Saved chat", state.title)
        assertEquals(listOf("Question", "Answer"), state.messages.map { it.content })
        assertFalse(state.isLoading)
    }

    @Test
    fun followUpInExistingChat_keepsSameChatAndTitle() = runTest(dispatcher) {
        setCloudSettings()
        val chatId = repo.createChat("Kept title")
        repo.addMessage(chatId, ChatRole.USER, "First")
        repo.addMessage(chatId, ChatRole.ASSISTANT, "Reply")
        provider.behavior = { _, l ->
            l.onComplete("Second reply")
            provider.handle()
        }
        val vm = createViewModel(chatId)
        advanceUntilIdle()
        vm.onInputChange("Follow up")
        vm.send()
        advanceUntilIdle()

        assertEquals(chatId, vm.state.value.chatId)
        assertEquals("Kept title", vm.state.value.title)
        assertEquals(4, repo.getMessages(chatId).size)
        assertEquals(listOf("First", "Reply", "Follow up"), provider.requests.single().messages.map { it.content })
    }

    @Test
    fun sendSample_fillsInputAndSends() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onComplete("Sample answer")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.sendSample("Give me a tip")
        advanceUntilIdle()
        assertEquals("Give me a tip", provider.requests.single().messages.single().content)
        assertEquals("Sample answer", vm.state.value.messages.last().content)
    }

    @Test
    fun samplePrompts_areProvided() {
        assertTrue(ChatViewModel.SAMPLE_PROMPTS.size >= 4)
        assertTrue(ChatViewModel.SAMPLE_PROMPTS.all { it.isNotBlank() })
    }

    @Test
    fun sendWhileStreaming_isIgnored() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onDelta("Working")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("First")
        vm.send()
        advanceUntilIdle()
        vm.onInputChange("Second")
        vm.send()
        advanceUntilIdle()
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun clearError_removesError() = runTest(dispatcher) {
        setCloudSettings()
        provider.behavior = { _, l ->
            l.onError("Nope")
            provider.handle()
        }
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()
        assertEquals("Nope", vm.state.value.error)
        vm.clearError()
        assertNull(vm.state.value.error)
    }

    @Test
    fun localWithoutActiveModel_showsErrorAndDoesNotCallProvider() = runTest(dispatcher) {
        fixture.repository.update { it.copy(provider = ProviderType.ON_DEVICE, activeModelId = null) }
        val vm = createViewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.isLocalProvider)
        assertFalse(vm.state.value.hasActiveLocalModel)
        assertEquals("No model", vm.state.value.modelLabel)
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()
        assertTrue(provider.requests.isEmpty())
        assertNotNull(vm.state.value.error)
        assertTrue(vm.state.value.error!!.contains("No on-device model is selected"))
        assertEquals(0, localEngine.loadCalls)
    }

    @Test
    fun localWithoutActiveModel_usesInstalledModelAndActivatesIt() = runTest(dispatcher) {
        val model = ModelCatalog.models.first()
        modelStore.ensureDir()
        java.io.RandomAccessFile(modelStore.modelFile(model), "rw").use { it.setLength(model.sizeBytes) }
        fixture.repository.update { it.copy(provider = ProviderType.ON_DEVICE, activeModelId = null) }
        val factory = ProviderFactory(FakeHttpTransport(), localEngine, Executor { it.run() })
        val vm = ChatViewModel(repo, fixture.repository, factory, localEngine, modelStore, null, dispatcher)
        advanceUntilIdle()
        vm.onInputChange("Hello phone")
        vm.send()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(1, localEngine.loadCalls)
        assertTrue(localEngine.loadedPath!!.endsWith(model.fileName))
        assertEquals("Hello from the phone", vm.state.value.messages.last().content)
        assertEquals(model.id, fixture.repository.settings.first().activeModelId)
        assertEquals("0.5B · on-device", vm.state.value.modelLabel)
    }

    @Test
    fun localModel_notInstalled_reportsLoadFailureWithoutCrashing() = runTest(dispatcher) {
        val model = ModelCatalog.models.first()
        fixture.repository.update { it.copy(provider = ProviderType.ON_DEVICE, activeModelId = model.id) }
        localEngine.loadResult = LocalLoadResult.Failure("Model file not found. Download it again in Models.")
        val vm = createViewModel()
        advanceUntilIdle()
        assertTrue(vm.state.value.hasActiveLocalModel)
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()
        assertEquals(1, localEngine.loadCalls)
        assertTrue(localEngine.loadedPath!!.endsWith(model.fileName))
        assertTrue(vm.state.value.error!!.contains("Could not load ${model.name}"))
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun localWithActiveModel_streamsThroughRealProviderFactory() = runTest(dispatcher) {
        val model = ModelCatalog.models.first()
        fixture.repository.update {
            it.copy(provider = ProviderType.ON_DEVICE, activeModelId = model.id, temperature = 0.2f)
        }
        val factory = ProviderFactory(FakeHttpTransport(), localEngine, Executor { it.run() })
        val vm = ChatViewModel(repo, fixture.repository, factory, localEngine, modelStore, null, dispatcher)
        advanceUntilIdle()
        vm.onInputChange("Hello phone")
        vm.send()
        advanceUntilIdle()

        val state = vm.state.value
        assertNull(state.error)
        assertEquals(1, localEngine.generated)
        assertEquals(0.2f, localEngine.lastTemperature)
        assertEquals(listOf("system", "user"), localEngine.lastMessages.map { it.role })
        assertEquals("Hello phone", localEngine.lastMessages.last().content)
        assertEquals("Hello from the phone", state.messages.last().content)
        assertEquals("0.5B · on-device", state.modelLabel)
    }

    @Test
    fun localProviderFailure_showsError() = runTest(dispatcher) {
        val model = ModelCatalog.models.first()
        fixture.repository.update { it.copy(provider = ProviderType.ON_DEVICE, activeModelId = model.id) }
        localEngine.failure = "Generation failed. The model may not fit in memory."
        val factory = ProviderFactory(FakeHttpTransport(), localEngine, Executor { it.run() })
        val vm = ChatViewModel(repo, fixture.repository, factory, localEngine, modelStore, null, dispatcher)
        advanceUntilIdle()
        vm.onInputChange("Hi")
        vm.send()
        advanceUntilIdle()
        assertEquals("Generation failed. The model may not fit in memory.", vm.state.value.error)
        assertEquals(1, vm.state.value.messages.size)
    }
}
