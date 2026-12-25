package com.nexusai.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * All app settings live in one Preferences DataStore.
 * The API key is stored encrypted (see [StringCipher]); everything else is plain.
 */
class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val cipher: StringCipher,
) {

    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> prefs.toAppSettings() }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val current = prefs.toAppSettings()
            val next = transform(current)
            prefs.writeAppSettings(next)
        }
    }

    suspend fun setOnboarded(value: Boolean) = update { it.copy(onboarded = value) }

    suspend fun setActiveModel(modelId: String?) = update { it.copy(activeModelId = modelId) }

    private fun Preferences.toAppSettings(): AppSettings {
        val encryptedKey = this[Keys.API_KEY_ENC].orEmpty()
        val apiKey = if (encryptedKey.isEmpty()) "" else runCatching { cipher.decrypt(encryptedKey) }.getOrDefault("")
        return AppSettings(
            onboarded = this[Keys.ONBOARDED] ?: false,
            provider = ProviderType.fromId(this[Keys.PROVIDER]),
            apiKey = apiKey,
            baseUrl = this[Keys.BASE_URL].orEmpty(),
            model = this[Keys.MODEL].orEmpty(),
            systemPrompt = this[Keys.SYSTEM_PROMPT] ?: AppSettings.DEFAULT_SYSTEM_PROMPT,
            temperature = AppSettings.clampTemperature(this[Keys.TEMPERATURE] ?: AppSettings.DEFAULT_TEMPERATURE),
            contextLength = AppSettings.clampContextLength(this[Keys.CONTEXT_LENGTH] ?: AppSettings.DEFAULT_CONTEXT_LENGTH),
            activeModelId = this[Keys.ACTIVE_MODEL_ID]?.takeIf { it.isNotBlank() },
        )
    }

    private fun MutablePreferences.writeAppSettings(settings: AppSettings) {
        this[Keys.ONBOARDED] = settings.onboarded
        this[Keys.PROVIDER] = settings.provider.id
        val encrypted = if (settings.apiKey.isBlank()) "" else cipher.encrypt(settings.apiKey)
        if (encrypted.isBlank() && settings.apiKey.isNotBlank()) {
            // Encryption failed: never write a plain key. Keep the room clean.
            this[Keys.API_KEY_ENC] = ""
        } else {
            this[Keys.API_KEY_ENC] = encrypted
        }
        this[Keys.BASE_URL] = settings.baseUrl.trim()
        this[Keys.MODEL] = settings.model.trim()
        this[Keys.SYSTEM_PROMPT] = settings.systemPrompt
        this[Keys.TEMPERATURE] = AppSettings.clampTemperature(settings.temperature)
        this[Keys.CONTEXT_LENGTH] = AppSettings.clampContextLength(settings.contextLength)
        if (settings.activeModelId.isNullOrBlank()) {
            this.remove(Keys.ACTIVE_MODEL_ID)
        } else {
            this[Keys.ACTIVE_MODEL_ID] = settings.activeModelId
        }
    }

    object Keys {
        val ONBOARDED = booleanPreferencesKey("onboarded")
        val PROVIDER = stringPreferencesKey("provider")
        val API_KEY_ENC = stringPreferencesKey("api_key_enc")
        val BASE_URL = stringPreferencesKey("base_url")
        val MODEL = stringPreferencesKey("model")
        val SYSTEM_PROMPT = stringPreferencesKey("system_prompt")
        val TEMPERATURE = floatPreferencesKey("temperature")
        val CONTEXT_LENGTH = intPreferencesKey("context_length")
        val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
    }
}
