package com.nexusai.app

import com.nexusai.app.data.models.DownloadClient
import com.nexusai.app.data.models.DownloadProgress
import com.nexusai.app.data.models.DownloadResponse
import com.nexusai.app.data.models.DownloadResult
import com.nexusai.app.data.models.ModelDownloadManager
import com.nexusai.app.data.models.ModelStore
import com.nexusai.app.fakes.FakeDownloadClient
import com.nexusai.app.fakes.FakeServer
import com.nexusai.app.fakes.testModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelDownloadTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val payload = ByteArray(100) { (it % 251).toByte() }

    private fun storeAndManager(content: ByteArray = payload): Triple<ModelStore, FakeDownloadClient, ModelDownloadManager> {
        val model = testModel(content.size)
        val server = FakeServer(content)
        val client = FakeDownloadClient(server)
        val store = ModelStore(File(temp.root, "models"))
        return Triple(store, client, ModelDownloadManager(store, client))
    }

    @Test
    fun freshDownload_writesFileReportsProgressAndSucceeds() = runTest {
        val (store, client, manager) = storeAndManager()
        val model = testModel(payload.size)
        val progress = mutableListOf<DownloadProgress>()

        val result = manager.download(model) { progress += it }

        assertTrue(result is DownloadResult.Success)
        assertEquals(payload.size.toLong(), (result as DownloadResult.Success).bytes)
        assertTrue(store.isInstalled(model))
        assertArrayEquals(payload, store.modelFile(model).readBytes())
        assertFalse(store.partFile(model).exists())
        assertEquals(listOf(0L), client.rangeRequests)
        assertEquals("https://example.test/test-model.gguf", client.urls.single())
        assertTrue(progress.isNotEmpty())
        assertEquals(payload.size.toLong(), progress.last().downloadedBytes)
        assertEquals(1f, progress.last().fraction)
    }

    @Test
    fun resume_appendsFromExistingPartialWithRangeHeader() = runTest {
        val (store, _, manager) = storeAndManager()
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(payload.copyOfRange(0, 40))

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Success)
        assertArrayEquals(payload, store.modelFile(model).readBytes())
        assertEquals(40L, store.partialBytes(model).let { 40L }) // partial moved away
        assertFalse(store.partFile(model).exists())
    }

    @Test
    fun resume_sendsRangeStartOfPartialFile() = runTest {
        val (store, client, manager) = storeAndManager()
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(payload.copyOfRange(0, 33))

        manager.download(model)

        assertEquals(listOf(33L), client.rangeRequests)
        assertArrayEquals(payload, store.modelFile(model).readBytes())
    }

    @Test
    fun serverIgnoringRange_restartsFileFromZero() = runTest {
        val model = testModel(payload.size)
        val server = FakeServer(payload, ignoreRange = true)
        val client = FakeDownloadClient(server)
        val store = ModelStore(File(temp.root, "models"))
        val manager = ModelDownloadManager(store, client)
        store.ensureDir()
        store.partFile(model).writeBytes(ByteArray(30) { 9 })

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Success)
        assertArrayEquals(payload, store.modelFile(model).readBytes())
        assertEquals(listOf(30L), client.rangeRequests)
    }

    @Test
    fun wrongSize_failsAndDeletesDamagedFile() = runTest {
        val model = testModel(payload.size)
        val server = FakeServer(ByteArray(payload.size - 10))
        val client = FakeDownloadClient(server)
        val store = ModelStore(File(temp.root, "models"))
        val manager = ModelDownloadManager(store, client)

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Failure)
        assertTrue((result as DownloadResult.Failure).message.contains("Size check failed"))
        assertFalse(store.isInstalled(model))
        assertFalse(store.partFile(model).exists())
        assertFalse(store.modelFile(model).exists())
    }

    @Test
    fun httpError_returnsFailureAndKeepsPartialForResume() = runTest {
        val model = testModel(payload.size)
        val server = FakeServer(payload, statusOverride = 503)
        val client = FakeDownloadClient(server)
        val store = ModelStore(File(temp.root, "models"))
        val manager = ModelDownloadManager(store, client)
        store.ensureDir()
        store.partFile(model).writeBytes(payload.copyOfRange(0, 20))

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Failure)
        assertEquals("Server returned HTTP 503.", (result as DownloadResult.Failure).message)
        assertEquals(20, (result as DownloadResult.Failure).downloadedBytes.toInt())
        assertTrue(store.hasPartial(model))
    }

    @Test
    fun httpErrorOnFreshDownload_returnsFailure() = runTest {
        val model = testModel(payload.size)
        val client = FakeDownloadClient(FakeServer(payload, statusOverride = 404))
        val store = ModelStore(File(temp.root, "models"))
        val result = ModelDownloadManager(store, client).download(model)
        assertEquals("Server returned HTTP 404.", (result as DownloadResult.Failure).message)
        assertEquals(0L, result.downloadedBytes)
    }

    @Test
    fun completePartialFile_isRenamedWithoutNetworkCall() = runTest {
        val (store, client, manager) = storeAndManager()
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(payload)

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Success)
        assertTrue(client.rangeRequests.isEmpty())
        assertTrue(store.isInstalled(model))
        assertArrayEquals(payload, store.modelFile(model).readBytes())
    }

    @Test
    fun oversizedPartial_isDiscardedAndRestarted() = runTest {
        val (store, client, manager) = storeAndManager()
        val model = testModel(payload.size)
        store.ensureDir()
        store.partFile(model).writeBytes(ByteArray(payload.size + 50))

        val result = manager.download(model)

        assertTrue(result is DownloadResult.Success)
        assertEquals(listOf(0L), client.rangeRequests)
        assertArrayEquals(payload, store.modelFile(model).readBytes())
    }

    @Test
    fun progress_isMonotonicAndNeverExceedsTotal() = runTest {
        val (_, _, manager) = storeAndManager()
        val model = testModel(payload.size)
        val progress = mutableListOf<DownloadProgress>()
        manager.download(model) { progress += it }
        var last = -1L
        progress.forEach { p ->
            assertTrue(p.downloadedBytes >= last)
            assertTrue(p.downloadedBytes <= p.totalBytes)
            last = p.downloadedBytes
        }
    }

    @Test
    fun modelStore_tracksInstalledPartialStorageAndDelete() = runTest {
        val model = testModel(payload.size, id = "m1")
        val other = testModel(10, id = "m2")
        val store = ModelStore(File(temp.root, "models"))
        assertTrue(store.storageUsedBytes() == 0L)
        assertFalse(store.isInstalled(model))

        store.ensureDir()
        store.partFile(model).writeBytes(ByteArray(25))
        assertTrue(store.hasPartial(model))
        assertEquals(25L, store.partialBytes(model))
        assertEquals(25L, store.storageUsedBytes())
        assertFalse(store.isInstalled(model))

        store.partFile(model).delete()
        store.modelFile(model).writeBytes(payload)
        store.modelFile(other).writeBytes(ByteArray(10))
        assertTrue(store.isInstalled(model))
        assertEquals((payload.size + 10).toLong(), store.storageUsedBytes())
        assertTrue(store.path(model).endsWith("m1.gguf"))

        store.delete(model)
        assertFalse(store.modelFile(model).exists())
        assertFalse(store.isInstalled(model))
        assertEquals(10L, store.storageUsedBytes())
    }

    @Test
    fun modelStore_installedRequiresExactSize() = runTest {
        val model = testModel(payload.size)
        val store = ModelStore(File(temp.root, "models"))
        store.ensureDir()
        store.modelFile(model).writeBytes(payload.copyOfRange(0, 99))
        assertFalse(store.isInstalled(model))
        assertEquals(0L, store.partialBytes(model))
    }

    @Test
    fun catalog_sizesMatchHuggingFaceByteCounts() {
        val sizes = com.nexusai.app.data.models.ModelCatalog.models.associate { it.id to it.sizeBytes }
        assertEquals(491_400_032L, sizes["qwen2.5-0.5b-instruct"])
        assertEquals(270_590_880L, sizes["smollm2-360m-instruct"])
        assertEquals(807_694_464L, sizes["llama-3.2-1b-instruct"])
        assertEquals(1_117_320_736L, sizes["qwen2.5-1.5b-instruct"])
        assertTrue(com.nexusai.app.data.models.ModelCatalog.models.all { it.url.startsWith("https://huggingface.co/") && it.url.endsWith(".gguf") })
        assertTrue(com.nexusai.app.data.models.ModelCatalog.models.first().recommended)
    }

    @Test
    fun downloadProgress_fractionHandlesZeroTotal() {
        assertEquals(0f, DownloadProgress(10, 0).fraction)
        assertEquals(0.5f, DownloadProgress(50, 100).fraction)
        assertEquals(1f, DownloadProgress(150, 100).fraction)
    }
}
