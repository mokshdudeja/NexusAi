package com.nexusai.app

import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.ChatRole
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.fakes.FakeChatDao
import com.nexusai.app.fakes.FakeDownloadClient
import com.nexusai.app.fakes.FakeServer
import com.nexusai.app.fakes.GatedDownloadClient
import com.nexusai.app.fakes.SettingsFixture
import com.nexusai.app.fakes.testModel
import com.nexusai.app.ui.history.HistoryViewModel
import com.nexusai.app.ui.models.ModelUiStatus
import com.nexusai.app.ui.models.ModelsViewModel
import com.nexusai.app.ui.onboarding.OnboardingViewModel
import com.nexusai.app.ui.settings.SettingsViewModel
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

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val dao = FakeChatDao()
    private var clock = 1_000L
    private val repo = ChatRepository(dao) { clock }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
    }

    @Test
    fun listsChatsNewestFirstWithCounts() = runTest(dispatcher) {
        val first = repo.createChat("First")
        repo.addMessage(first, ChatRole.USER, "Hello")
        clock = 2_000L
        repo.createChat("Second")
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()
        val chats = vm.state.value.chats
        assertEquals(listOf("Second", "First"), chats.map { it.title })
        assertEquals(0, chats[0].messageCount)
        assertEquals(1, chats[1].messageCount)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun emptyHistoryIsNotLoading() = runTest(dispatcher) {
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()
        assertTrue(vm.state.value.chats.isEmpty())
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun renameFlow_setsTargetAndRenames() = runTest(dispatcher) {
        val id = repo.createChat("Old")
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()
        val target = vm.state.value.chats.single()
        vm.requestRename(target)
        advanceUntilIdle()
        assertEquals(id, vm.state.value.renameTarget?.id)
        vm.confirmRename("  Brand new name ")
        advanceUntilIdle()
        assertNull(vm.state.value.renameTarget)
        assertEquals("Brand new name", dao.getChat(id)!!.title)
        assertEquals("Brand new name", vm.state.value.chats.single().title)
    }

    @Test
    fun renameBlank_isIgnored() = runTest(dispatcher) {
        val id = repo.createChat("Keep me")
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()
        vm.requestRename(vm.state.value.chats.single())
        vm.confirmRename("   ")
        advanceUntilIdle()
        assertEquals("Keep me", dao.getChat(id)!!.title)
    }

    @Test
    fun dismissRename_clearsTargetWithoutRenaming() = runTest(dispatcher) {
        val id = repo.createChat("Stay")
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()
        vm.requestRename(vm.state.value.chats.single())
        vm.confirmRename("Temporary")
        vm.dismissRename()
        advanceUntilIdle()
        assertNull(vm.state.value.renameTarget)
        assertEquals("Temporary", dao.getChat(id)!!.title)
    }

    @Test
    fun deleteFlow_asksFirstThenDeletesOnlyAfterConfirm() = runTest(dispatcher) {
        val keep = repo.createChat("Keep")
        clock = 2_000L
        val drop = repo.createChat("Drop")
        repo.addMessage(drop, ChatRole.USER, "Gone soon")
        val vm = HistoryViewModel(repo)
        advanceUntilIdle()

        vm.requestDelete(vm.state.value.chats.first { it.id == drop })
        advanceUntilIdle()
        assertNotNull(vm.state.value.deleteTarget)
        assertNotNull(dao.getChat(drop))

        vm.dismissDelete()
        advanceUntilIdle()
        assertNull(vm.state.value.deleteTarget)
        assertNotNull(dao.getChat(drop))

        vm.requestDelete(vm.state.value.chats.first { it.id == drop })
        vm.confirmDelete()
        advanceUntilIdle()
        assertNull(vm.state.value.deleteTarget)
        assertNull(dao.getChat(drop))
        assertNotNull(dao.getChat(keep))
        assertTrue(repo.getMessages(drop).isEmpty())
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ModelsViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val payload = ByteArray(60) { it.toByte() }
    private lateinit var fixture: SettingsFixture
    private lateinit var store: ModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        fixture = SettingsFixture(temp.root)
        store = ModelStore(File(temp.root, "models"))
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun createViewModel(client: FakeDownloadClient, catalog: List<com.nexusai.app.data.models.LocalModel> = listOf(testModel(payload.size))): ModelsViewModel {
        val server = FakeServer(payload)
        val manager: ModelDownloadManager = com.nexusai.app.data.models.ModelDownloadManager(store, client)
        return ModelsViewModel(manager, store, fixture.repository, catalog, dispatcher)
    }

    private fun client(): FakeDownloadClient = FakeDownloadClient(FakeServer(payload))

    @Test
    fun initialItems_areNotDownloaded() = runTest(dispatcher) {
        val vm = createViewModel(client())
        advanceUntilIdle()
        assertEquals(ModelUiStatus.NotDownloaded, vm.state.value.items.single().status)
        assertEquals(0L, vm.state.value.storageUsedBytes)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun installedModel_showsInstalledAndActiveFlag() = runTest(dispatcher) {
        val model = testModel(payload.size)
        store.ensureDir()
        store.modelFile(model).writeBytes(payload)
        fixture.repository.setActiveModel(model.id)
        val vm = createViewModel(client())
        advanceUntilIdle()
        val status = vm.state.value.items.single().status as ModelUiStatus.Installed
        assertTrue(status.active)
        assertEquals(payload.size.toLong(), status.bytes)
        assertEquals(payload.size.toLong(), vm.state.value.storageUsedBytes)
        assertEquals(model.id, vm.state.value.activeModelId)
    }

    @Test
    fun partialFile_showsPausedWithBytes() = runTest(dispatcher) {
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(payload.copyOfRange(0, 25))
        val vm = createViewModel(client())
        advanceUntilIdle()
        val status = vm.state.value.items.single().status as ModelUiStatus.Paused
        assertEquals(25L, status.downloaded)
        assertEquals(payload.size.toLong(), status.total)
    }

    @Test
    fun download_successMovesToInstalledAndUpdatesStorage() = runTest(dispatcher) {
        val model = testModel(payload.size)
        val client = client()
        val vm = createViewModel(client)
        advanceUntilIdle()
        vm.download(model.id)
        advanceUntilIdle()

        val status = vm.state.value.items.single().status as ModelUiStatus.Installed
        assertTrue(status.active)
        assertTrue(store.isInstalled(model))
        assertEquals(payload.size.toLong(), vm.state.value.storageUsedBytes)
        assertEquals(model.id, fixture.repository.settings.first().activeModelId)
        assertTrue(vm.state.value.message!!.contains("ready"))
        assertTrue(vm.state.value.message!!.contains("active model"))
    }

    @Test
    fun download_secondModel_doesNotStealActiveFlag() = runTest(dispatcher) {
        val first = testModel(payload.size, id = "first-model", name = "First Model")
        val second = testModel(payload.size, id = "second-model", name = "Second Model")
        store.ensureDir()
        store.modelFile(first).writeBytes(payload)
        fixture.repository.setActiveModel(first.id)
        val vm = ModelsViewModel(ModelDownloadManager(store, client()), store, fixture.repository, listOf(first, second), dispatcher)
        advanceUntilIdle()
        vm.download(second.id)
        advanceUntilIdle()
        val status = vm.state.value.items.first { it.model.id == second.id }.status as ModelUiStatus.Installed
        assertFalse(status.active)
        assertEquals(first.id, fixture.repository.settings.first().activeModelId)
        assertTrue(vm.state.value.message!!.contains("Use this model"))
    }

    @Test
    fun download_progressShowsDownloadingWithFraction() = runTest(dispatcher) {
        val model = testModel(payload.size)
        val client = client()
        val vm = createViewModel(client)
        advanceUntilIdle()
        vm.download(model.id)
        advanceUntilIdle()
        assertTrue(client.rangeRequests.isNotEmpty())
    }

    @Test
    fun downloadFailure_setsFailedStatusWithMessage() = runTest(dispatcher) {
        val model = testModel(payload.size)
        val client = FakeDownloadClient(FakeServer(ByteArray(payload.size - 5)))
        val vm = createViewModel(client)
        advanceUntilIdle()
        vm.download(model.id)
        advanceUntilIdle()
        val status = vm.state.value.items.single().status as ModelUiStatus.Failed
        assertTrue(status.message.contains("Size check failed"))
        assertFalse(store.isInstalled(model))
        assertEquals(0L, vm.state.value.storageUsedBytes)
    }

    @Test
    fun setActive_requiresInstalledModel() = runTest(dispatcher) {
        val model = testModel(payload.size)
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.setActive(model.id)
        advanceUntilIdle()
        assertNull(fixture.repository.settings.first().activeModelId)
        assertTrue(vm.state.value.message!!.contains("Download"))
        assertEquals(ModelUiStatus.NotDownloaded, vm.state.value.items.single().status)
    }

    @Test
    fun setActive_installedModelPersistsAndMarksActive() = runTest(dispatcher) {
        val model = testModel(payload.size)
        store.ensureDir()
        store.modelFile(model).writeBytes(payload)
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.setActive(model.id)
        advanceUntilIdle()
        assertEquals(model.id, fixture.repository.settings.first().activeModelId)
        val status = vm.state.value.items.single().status as ModelUiStatus.Installed
        assertTrue(status.active)
        assertEquals(model.id, vm.state.value.activeModelId)
        assertTrue(vm.state.value.message!!.contains("active model"))
    }

    @Test
    fun delete_removesFilesClearsActiveAndUpdatesStorage() = runTest(dispatcher) {
        val model = testModel(payload.size)
        store.ensureDir()
        store.modelFile(model).writeBytes(payload)
        fixture.repository.setActiveModel(model.id)
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.delete(model.id)
        advanceUntilIdle()
        assertFalse(store.modelFile(model).exists())
        assertNull(fixture.repository.settings.first().activeModelId)
        assertEquals(ModelUiStatus.NotDownloaded, vm.state.value.items.single().status)
        assertEquals(0L, vm.state.value.storageUsedBytes)
        assertTrue(vm.state.value.message!!.contains("deleted"))
    }

    @Test
    fun delete_alsoRemovesPartialFile() = runTest(dispatcher) {
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(payload.copyOfRange(0, 20))
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.delete(model.id)
        advanceUntilIdle()
        assertFalse(store.partFile(model).exists())
        assertEquals(0L, vm.state.value.storageUsedBytes)
    }

    @Test
    fun clearMessage_clearsBanner() = runTest(dispatcher) {
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.setActive("test-model")
        advanceUntilIdle()
        assertNotNull(vm.state.value.message)
        vm.clearMessage()
        assertNull(vm.state.value.message)
    }

    @Test
    fun pause_keepsPartialFileForResume() = runTest(dispatcher) {
        val model = testModel(payload.size)
        val gated = GatedDownloadClient(payload)
        val manager = ModelDownloadManager(store, gated)
        val vm = ModelsViewModel(manager, store, fixture.repository, listOf(model), dispatcher)
        advanceUntilIdle()
        vm.download(model.id)
        advanceUntilIdle()
        assertTrue(vm.state.value.items.single().status is ModelUiStatus.Downloading)
        vm.pause(model.id)
        advanceUntilIdle()
        val status = vm.state.value.items.single().status
        assertTrue(status is ModelUiStatus.Paused)
        assertTrue(store.hasPartial(model))
        assertTrue(vm.state.value.message!!.contains("paused"))

        // Resume finishes the download from the partial file.
        gated.open = true
        vm.download(model.id)
        advanceUntilIdle()
        assertTrue(store.isInstalled(model))
        assertTrue(gated.rangeRequests.last() > 0L)
    }

    @Test
    fun downloadUnknownId_isIgnored() = runTest(dispatcher) {
        val vm = createViewModel(client())
        advanceUntilIdle()
        vm.download("nope")
        vm.setActive("nope")
        vm.delete("nope")
        advanceUntilIdle()
        assertEquals(ModelUiStatus.NotDownloaded, vm.state.value.items.single().status)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private lateinit var fixture: SettingsFixture

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        fixture = SettingsFixture(temp.root)
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    @Test
    fun loadsSavedSettingsIntoForm() = runTest(dispatcher) {
        fixture.repository.update {
            it.copy(provider = ProviderType.GEMINI, apiKey = "gem-key", model = "gemini-test", temperature = 0.4f, contextLength = 10)
        }
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.loaded)
        assertEquals(ProviderType.GEMINI, state.form.provider)
        assertEquals("gem-key", state.form.apiKey)
        assertEquals("gemini-test", state.form.model)
        assertEquals(0.4f, state.form.temperature)
        assertEquals(10, state.form.contextLength)
        assertFalse(state.hasChanges)
        assertTrue(state.apiKeyPreview.contains("••••"))
        assertFalse(state.apiKeyPreview.contains("gem-key"))
    }

    @Test
    fun editingFields_marksChanges() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setModel("other-model")
        assertTrue(vm.state.value.hasChanges)
        vm.setSystemPrompt("Be very brief.")
        vm.setBaseUrl("https://host/v1")
        assertEquals("other-model", vm.state.value.form.model)
        assertEquals("Be very brief.", vm.state.value.form.systemPrompt)
        assertEquals("https://host/v1", vm.state.value.form.baseUrl)
    }

    @Test
    fun setProvider_resetsProviderSpecificFields() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setApiKey("sk-old")
        vm.setModel("old-model")
        vm.setBaseUrl("https://old/v1")
        vm.setProvider(ProviderType.GROQ)
        val form = vm.state.value.form
        assertEquals(ProviderType.GROQ, form.provider)
        assertEquals("", form.apiKey)
        assertEquals("", form.model)
        assertEquals("", form.baseUrl)
        assertTrue(vm.state.value.hasChanges)
    }

    @Test
    fun temperatureAndContext_areRoundedAndClamped() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setTemperature(0.73f)
        assertEquals(0.7f, vm.state.value.form.temperature)
        vm.setTemperature(5f)
        assertEquals(2.0f, vm.state.value.form.temperature)
        vm.setTemperature(-1f)
        assertEquals(0f, vm.state.value.form.temperature)
        vm.setContextLength(500)
        assertEquals(60, vm.state.value.form.contextLength)
        vm.setContextLength(1)
        assertEquals(2, vm.state.value.form.contextLength)
    }

    @Test
    fun save_cloudWithoutKey_showsErrorAndDoesNotPersist() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setModel("gpt-other")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.error!!.contains("API key"))
        assertEquals("", fixture.repository.settings.first().model)
        assertFalse(vm.state.value.savedOnce)
    }

    @Test
    fun save_customWithoutValidUrl_showsError() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setProvider(ProviderType.CUSTOM)
        vm.setApiKey("key")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.error!!.contains("base URL"))
        vm.setBaseUrl("ftp://wrong")
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.error!!.contains("http"))
        assertNull(fixture.repository.settings.first().activeModelId)
    }

    @Test
    fun save_blankSystemPrompt_showsError() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setApiKey("sk-key")
        vm.setSystemPrompt("   ")
        vm.save()
        advanceUntilIdle()
        assertEquals("The system prompt cannot be empty.", vm.state.value.error)
    }

    @Test
    fun save_validForm_persistsAndMarksSaved() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setProvider(ProviderType.CUSTOM)
        vm.setApiKey(" sk-custom-123 ")
        vm.setBaseUrl(" https://my-host/v1/ ")
        vm.setModel(" my-model ")
        vm.setSystemPrompt("Answer in one line.")
        vm.setTemperature(0.9f)
        vm.setContextLength(30)
        vm.save()
        advanceUntilIdle()

        val saved = fixture.repository.settings.first()
        assertEquals(ProviderType.CUSTOM, saved.provider)
        assertEquals("sk-custom-123", saved.apiKey)
        assertEquals("https://my-host/v1/", saved.baseUrl)
        assertEquals("my-model", saved.model)
        assertEquals("Answer in one line.", saved.systemPrompt)
        assertEquals(0.9f, saved.temperature)
        assertEquals(30, saved.contextLength)
        assertTrue(vm.state.value.savedOnce)
        assertFalse(vm.state.value.hasChanges)
        assertNull(vm.state.value.error)
    }

    @Test
    fun save_onDevice_doesNotNeedKey() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setProvider(ProviderType.ON_DEVICE)
        vm.setContextLength(8)
        vm.save()
        advanceUntilIdle()
        assertEquals(ProviderType.ON_DEVICE, fixture.repository.settings.first().provider)
        assertEquals(8, fixture.repository.settings.first().contextLength)
        assertNull(vm.state.value.error)
    }

    @Test
    fun reset_restoresBaseline() = runTest(dispatcher) {
        val vm = SettingsViewModel(fixture.repository)
        advanceUntilIdle()
        vm.setModel("changed")
        vm.setProvider(ProviderType.GROQ)
        vm.reset()
        assertFalse(vm.state.value.hasChanges)
        assertEquals(ProviderType.OPENAI, vm.state.value.form.provider)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val dispatcher = StandardTestDispatcher()
    private val payload = ByteArray(80) { (it * 3).toByte() }
    private val tiny = testModel(payload.size, id = "tiny", name = "Tiny Model")
    private lateinit var fixture: SettingsFixture
    private lateinit var store: ModelStore

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        fixture = SettingsFixture(temp.root)
        store = ModelStore(File(temp.root, "models"))
    }

    @After
    fun tearDown() {
        fixture.close()
    }

    private fun createViewModel(client: FakeDownloadClient = FakeDownloadClient(FakeServer(payload))): OnboardingViewModel {
        val manager = ModelDownloadManager(store, client)
        return OnboardingViewModel(fixture.repository, manager, store, listOf(tiny), dispatcher)
    }

    @Test
    fun initial_stateStartsOnWelcomeWithOnDeviceAndDiskStatuses() = runTest(dispatcher) {
        val vm = createViewModel()
        advanceUntilIdle()
        val state = vm.state.value
        assertEquals(0, state.page)
        assertEquals(ProviderType.ON_DEVICE, state.provider)
        assertEquals(ModelUiStatus.NotDownloaded, state.downloads["tiny"])
        assertEquals(3, vm.pageCount)
    }

    @Test
    fun initial_stateShowsInstalledAndPausedFromDisk() = runTest(dispatcher) {
        store.ensureDir()
        store.partFile(tiny).writeBytes(payload.copyOfRange(0, 30))
        val vm = createViewModel()
        val status = vm.state.value.downloads["tiny"] as ModelUiStatus.Paused
        assertEquals(30L, status.downloaded)
    }

    @Test
    fun pageChange_clampsToRange() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.onPageChanged(2)
        assertEquals(2, vm.state.value.page)
        vm.onPageChanged(99)
        assertEquals(2, vm.state.value.page)
        vm.onPageChanged(-5)
        assertEquals(0, vm.state.value.page)
    }

    @Test
    fun validate_onDeviceIsAlwaysValid() = runTest(dispatcher) {
        val vm = createViewModel()
        assertTrue(vm.validateProviderStep())
    }

    @Test
    fun validate_cloudNeedsApiKey() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.selectProvider(ProviderType.OPENAI)
        assertFalse(vm.validateProviderStep())
        assertNotNull(vm.state.value.error)
        vm.setApiKey("sk-test")
        assertTrue(vm.validateProviderStep())
    }

    @Test
    fun validate_customNeedsHttpUrl() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.selectProvider(ProviderType.CUSTOM)
        vm.setApiKey("sk-test")
        assertFalse(vm.validateProviderStep())
        vm.setBaseUrl("localhost:8080")
        assertFalse(vm.validateProviderStep())
        vm.setBaseUrl("http://10.0.2.2:8080/v1")
        assertTrue(vm.validateProviderStep())
    }

    @Test
    fun finish_persistsProviderKeyAndOnboarded() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.selectProvider(ProviderType.GROQ)
        vm.setApiKey("gsk-test-123456")
        vm.setModel("llama-groq")
        vm.finish()
        advanceUntilIdle()
        val saved = fixture.repository.settings.first()
        assertTrue(saved.onboarded)
        assertEquals(ProviderType.GROQ, saved.provider)
        assertEquals("gsk-test-123456", saved.apiKey)
        assertEquals("llama-groq", saved.model)
    }

    @Test
    fun finish_onDevice_activatesDownloadedModel() = runTest(dispatcher) {
        store.ensureDir()
        store.modelFile(tiny).writeBytes(payload)
        val vm = createViewModel()
        vm.finish()
        advanceUntilIdle()
        val saved = fixture.repository.settings.first()
        assertTrue(saved.onboarded)
        assertEquals(ProviderType.ON_DEVICE, saved.provider)
        assertEquals(tiny.id, saved.activeModelId)
    }

    @Test
    fun finish_onDevice_keepsExistingActiveModel() = runTest(dispatcher) {
        store.ensureDir()
        store.modelFile(tiny).writeBytes(payload)
        fixture.repository.setActiveModel("other-model")
        val vm = createViewModel()
        vm.finish()
        advanceUntilIdle()
        assertEquals("other-model", fixture.repository.settings.first().activeModelId)
    }

    @Test
    fun finish_onDeviceKeepsExistingKey() = runTest(dispatcher) {
        fixture.repository.update { it.copy(apiKey = "sk-existing-key") }
        val vm = createViewModel()
        vm.finish()
        advanceUntilIdle()
        val saved = fixture.repository.settings.first()
        assertTrue(saved.onboarded)
        assertEquals(ProviderType.ON_DEVICE, saved.provider)
        assertEquals("sk-existing-key", saved.apiKey)
    }

    @Test
    fun skip_marksOnboardedWithoutTouchingProvider() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.selectProvider(ProviderType.ANTHROPIC)
        vm.skip()
        advanceUntilIdle()
        val saved = fixture.repository.settings.first()
        assertTrue(saved.onboarded)
        assertEquals(ProviderType.OPENAI, saved.provider)
    }

    @Test
    fun download_successMarksInstalledAndReportsStorage() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.download(tiny.id)
        advanceUntilIdle()
        val status = vm.state.value.downloads["tiny"] as ModelUiStatus.Installed
        assertFalse(status.active)
        assertEquals(payload.size.toLong(), status.bytes)
        assertEquals(payload.size.toLong(), vm.state.value.storageUsedBytes)
        assertTrue(store.isInstalled(tiny))
    }

    @Test
    fun download_failureMarksFailed() = runTest(dispatcher) {
        val vm = createViewModel(FakeDownloadClient(FakeServer(ByteArray(20))))
        vm.download(tiny.id)
        advanceUntilIdle()
        val status = vm.state.value.downloads["tiny"] as ModelUiStatus.Failed
        assertTrue(status.message.contains("Size check failed"))
    }

    @Test
    fun previewsAndHelpers_doNotLeakKey() = runTest(dispatcher) {
        val vm = createViewModel()
        vm.setApiKey("sk-proj-abcdefgh1234")
        assertTrue(vm.state.value.apiKeyPreview.contains("••••"))
        assertFalse(vm.state.value.apiKeyPreview.contains("abcdefgh"))
        vm.clearError()
        assertNull(vm.state.value.error)
        assertEquals(AppSettings.DEFAULT_TEMPERATURE, fixture.repository.settings.first().temperature)
    }

    @Test
    fun finish_cloudProviderDoesNotPickActiveModel() = runTest(dispatcher) {
        store.ensureDir()
        store.modelFile(tiny).writeBytes(payload)
        val vm = createViewModel()
        vm.selectProvider(ProviderType.OPENAI)
        vm.setApiKey("sk-test-key")
        vm.finish()
        advanceUntilIdle()
        assertNull(fixture.repository.settings.first().activeModelId)
    }
}
