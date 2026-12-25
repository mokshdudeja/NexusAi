package com.nexusai.app

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.nexusai.app.data.settings.AppSettings
import com.nexusai.app.data.settings.ProviderType
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.data.settings.maskApiKey
import com.nexusai.app.fakes.FakeCipher
import com.nexusai.app.fakes.SettingsFixture
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val fixtures = mutableListOf<SettingsFixture>()

    private fun fixture(): SettingsFixture = SettingsFixture(temp.root).also { fixtures += it }

    @After
    fun tearDown() {
        fixtures.forEach { it.close() }
    }

    // ---- Pure settings logic ----

    @Test
    fun effectiveBaseUrl_usesProviderDefaultAndStripsTrailingSlash() {
        assertEquals("https://api.openai.com/v1", AppSettings(provider = ProviderType.OPENAI).effectiveBaseUrl)
        assertEquals("https://my.host/v1", AppSettings(provider = ProviderType.CUSTOM, baseUrl = " https://my.host/v1/ ").effectiveBaseUrl)
        assertEquals("https://api.anthropic.com/v1", AppSettings(provider = ProviderType.ANTHROPIC).effectiveBaseUrl)
    }

    @Test
    fun effectiveModel_usesProviderDefaultWhenBlank() {
        assertEquals("gemini-2.0-flash", AppSettings(provider = ProviderType.GEMINI).effectiveModel)
        assertEquals("my-model", AppSettings(provider = ProviderType.GEMINI, model = " my-model ").effectiveModel)
        assertEquals("", AppSettings(provider = ProviderType.ON_DEVICE).effectiveModel)
    }

    @Test
    fun maskApiKey_showsPrefixAndLastFourOnly() {
        assertEquals("Not set", maskApiKey(""))
        assertEquals("Not set", maskApiKey("   "))
        assertEquals("••••••••", maskApiKey("short"))
        assertEquals("••••••••", maskApiKey("12345678"))
        assertEquals("••••••••wxyz", maskApiKey("123456789wxyz"))
        assertEquals("sk-••••••••abcd", maskApiKey("sk-proj-1234567890abcd"))
        assertFalse(maskApiKey("sk-proj-1234567890abcd").contains("1234567890"))
    }

    @Test
    fun clampTemperature_andContextLength() {
        assertEquals(0f, AppSettings.clampTemperature(-1f))
        assertEquals(2f, AppSettings.clampTemperature(9f))
        assertEquals(0.7f, AppSettings.clampTemperature(Float.NaN))
        assertEquals(60, AppSettings.clampContextLength(500))
        assertEquals(2, AppSettings.clampContextLength(0))
        assertEquals(20, AppSettings.clampContextLength(20))
    }

    @Test
    fun providerType_fromIdFallsBackToOpenAiAndRoundTrips() {
        assertEquals(ProviderType.OPENAI, ProviderType.fromId("unknown"))
        assertEquals(ProviderType.OPENAI, ProviderType.fromId(null))
        ProviderType.entries.forEach { type ->
            assertEquals(type, ProviderType.fromId(type.id))
        }
    }

    @Test
    fun defaults_areSane() {
        val s = AppSettings()
        assertFalse(s.onboarded)
        assertEquals(20, s.contextLength)
        assertEquals(0.7f, s.temperature)
        assertTrue(s.systemPrompt.isNotBlank())
        assertNull(s.activeModelId)
    }

    // ---- Repository with DataStore ----

    @Test
    fun repository_emptyStoreGivesDefaults() = runTest {
        val settings = fixture().repository.settings.first()
        assertEquals(AppSettings(), settings)
    }

    @Test
    fun repository_updatePersistsAllPlainFields() = runTest {
        val repo = fixture().repository
        repo.update {
            it.copy(
                onboarded = true,
                provider = ProviderType.GROQ,
                baseUrl = "https://groq.test/v1",
                model = "llama-test",
                systemPrompt = "Be terse.",
                temperature = 0.3f,
                contextLength = 12,
            )
        }
        val loaded = repo.settings.first()
        assertTrue(loaded.onboarded)
        assertEquals(ProviderType.GROQ, loaded.provider)
        assertEquals("https://groq.test/v1", loaded.baseUrl)
        assertEquals("llama-test", loaded.model)
        assertEquals("Be terse.", loaded.systemPrompt)
        assertEquals(0.3f, loaded.temperature)
        assertEquals(12, loaded.contextLength)
    }

    @Test
    fun repository_apiKeyIsStoredEncryptedAndDecryptsBack() = runTest {
        val fx = fixture()
        fx.repository.update { it.copy(apiKey = "sk-secret-123456") }
        val raw = fx.rawString(SettingsRepository.Keys.API_KEY_ENC)
        assertNotNull(raw)
        assertNotEquals("sk-secret-123456", raw)
        assertFalse(raw!!.contains("sk-secret"))
        assertTrue(raw.startsWith("enc:"))
        assertEquals("sk-secret-123456", fx.repository.settings.first().apiKey)
    }

    @Test
    fun repository_decryptFailureGivesEmptyKeyInsteadOfCrash() = runTest {
        val fx = fixture()
        fx.repository.update { it.copy(apiKey = "sk-secret-123456") }
        fx.cipher.failDecrypt = true
        assertEquals("", fx.repository.settings.first().apiKey)
    }

    @Test
    fun repository_encryptFailureNeverWritesPlainKey() = runTest {
        val fx = fixture()
        fx.repository.update { it.copy(apiKey = "sk-secret-123456") }
        fx.cipher.failEncrypt = true
        fx.repository.update { it.copy(apiKey = "sk-new-secret") }
        val raw = fx.rawString(SettingsRepository.Keys.API_KEY_ENC)
        assertEquals("", raw)
    }

    @Test
    fun repository_blankKeyClearsStoredCipher() = runTest {
        val fx = fixture()
        fx.repository.update { it.copy(apiKey = "sk-secret-123456") }
        fx.repository.update { it.copy(apiKey = "") }
        assertEquals("", fx.rawString(SettingsRepository.Keys.API_KEY_ENC))
        assertEquals("", fx.repository.settings.first().apiKey)
    }

    @Test
    fun repository_clampsOutOfRangeValuesOnWrite() = runTest {
        val repo = fixture().repository
        repo.update { it.copy(temperature = 9f, contextLength = 500) }
        val loaded = repo.settings.first()
        assertEquals(2f, loaded.temperature)
        assertEquals(60, loaded.contextLength)
    }

    @Test
    fun repository_activeModelCanBeSetAndCleared() = runTest {
        val repo = fixture().repository
        repo.setActiveModel("qwen2.5-0.5b-instruct")
        assertEquals("qwen2.5-0.5b-instruct", repo.settings.first().activeModelId)
        repo.setActiveModel(null)
        assertNull(repo.settings.first().activeModelId)
    }

    @Test
    fun repository_setOnboarded() = runTest {
        val repo = fixture().repository
        repo.setOnboarded(true)
        assertTrue(repo.settings.first().onboarded)
        repo.setOnboarded(false)
        assertFalse(repo.settings.first().onboarded)
    }

    @Test
    fun repository_corruptPreferencesFileFallsBackToDefaults() = runTest {
        val file = java.io.File(temp.root, "settings-corrupt.preferences_pb")
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
        val store = PreferenceDataStoreFactory.create { file }
        val repo = SettingsRepository(store, FakeCipher())
        assertEquals(AppSettings(), repo.settings.first())
    }

    private fun assertNotNull(value: Any?) {
        org.junit.Assert.assertNotNull(value)
    }
}
