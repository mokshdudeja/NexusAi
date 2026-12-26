package com.nexusai.app.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.db.AppDatabase
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.data.models.OkHttpDownloadClient
import com.nexusai.app.data.settings.KeystoreCipher
import com.nexusai.app.data.settings.SettingsRepository
import com.nexusai.app.engine.device.AndroidDeviceChangeSource
import com.nexusai.app.engine.device.AndroidDeviceReaders
import com.nexusai.app.engine.device.DeviceIntelligence
import com.nexusai.app.engine.device.DeviceReaders
import com.nexusai.app.llama.LlamaNativeEngine
import com.nexusai.app.llama.LocalEngine
import com.nexusai.app.provider.OkHttpTransport
import com.nexusai.app.provider.ProviderFactory
import com.nexusai.app.provider.ProviderResolver
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

private val Context.nexusDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexus_settings")

/** Simple manual dependency graph. One instance lives in [com.nexusai.app.NexusApp]. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    private val chatHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val downloadHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    val database: AppDatabase by lazy { AppDatabase.create(appContext) }

    val chatRepository: ChatRepository by lazy { ChatRepository(database.chatDao()) }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(appContext.nexusDataStore, KeystoreCipher())
    }

    val modelStore: ModelStore by lazy { ModelStore(File(appContext.filesDir, "models")) }

    val downloadManager: ModelDownloadManager by lazy {
        ModelDownloadManager(modelStore, OkHttpDownloadClient(downloadHttpClient))
    }

    val localEngine: LocalEngine by lazy { LlamaNativeEngine() }

    /** Device capability profile, exposed as a StateFlow for NAIE modules and screens. */
    val deviceIntelligence: DeviceIntelligence by lazy {
        val readers: DeviceReaders = AndroidDeviceReaders(appContext)
        DeviceIntelligence(readers, AndroidDeviceChangeSource(appContext))
    }

    val providerResolver: ProviderResolver by lazy {
        ProviderFactory(OkHttpTransport(chatHttpClient), localEngine)
    }
}
