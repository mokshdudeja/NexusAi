package com.nexusai.app.data.models

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.RandomAccessFile

data class DownloadResponse(val status: Int, val contentLength: Long)

/** Small HTTP seam so download logic can be tested without a network. */
interface DownloadClient {
    /**
     * Starts a GET for [url]. [rangeStart] > 0 sends `Range: bytes=<rangeStart>-`.
     * [onStart] gets the status before any body byte reaches [onBytes].
     */
    suspend fun get(
        url: String,
        rangeStart: Long,
        onStart: (DownloadResponse) -> Unit,
        onBytes: (ByteArray, Int) -> Unit,
    )
}

data class DownloadProgress(val downloadedBytes: Long, val totalBytes: Long) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
}

sealed interface DownloadResult {
    data class Success(val file: File, val bytes: Long) : DownloadResult
    data class Failure(val message: String, val downloadedBytes: Long = 0L) : DownloadResult
}

/** Files for downloaded models. Final models are `<name>.gguf`, partial downloads are `<name>.gguf.part`. */
class ModelStore(private val dir: File) {
    fun modelFile(model: LocalModel): File = File(dir, model.fileName)
    fun partFile(model: LocalModel): File = File(dir, model.fileName + ".part")

    fun isInstalled(model: LocalModel): Boolean {
        val file = modelFile(model)
        return file.isFile && file.length() == model.sizeBytes
    }

    fun partialBytes(model: LocalModel): Long {
        val part = partFile(model)
        return if (part.isFile) part.length() else 0L
    }

    fun hasPartial(model: LocalModel): Boolean {
        val part = partFile(model)
        return part.isFile && part.length() > 0L && part.length() < model.sizeBytes
    }

    fun storageUsedBytes(): Long {
        val files = dir.listFiles() ?: return 0L
        return files.filter { it.isFile }.sumOf { it.length() }
    }

    fun delete(model: LocalModel) {
        modelFile(model).delete()
        partFile(model).delete()
    }

    fun path(model: LocalModel): String = modelFile(model).absolutePath

    fun ensureDir() {
        if (!dir.exists()) dir.mkdirs()
    }
}

/**
 * Downloads a model with resume support. A partial file is kept as `.part`; the next call sends a
 * Range header and appends. A server that ignores Range (HTTP 200) restarts the file from zero.
 * After the transfer the size is checked against the catalog before the file is renamed into place.
 */
class ModelDownloadManager(
    private val store: ModelStore,
    private val client: DownloadClient,
) {

    suspend fun download(model: LocalModel, onProgress: (DownloadProgress) -> Unit = {}): DownloadResult {
        store.ensureDir()
        val part = store.partFile(model)
        val target = store.modelFile(model)

        var existing = if (part.isFile) part.length() else 0L
        if (existing > model.sizeBytes) {
            part.delete()
            existing = 0L
        }
        if (existing == model.sizeBytes) {
            return finish(part, target, model)
        }
        if (existing > 0L) onProgress(DownloadProgress(existing, model.sizeBytes))

        var downloaded = existing
        var append = existing > 0L
        var httpError: String? = null
        val out = RandomAccessFile(part, "rw")
        try {
            if (!append) {
                out.setLength(0)
                out.seek(0)
            }
            client.get(
                url = model.url,
                rangeStart = existing,
                onStart = { response ->
                    when (response.status) {
                        206 -> {
                            append = true
                            out.seek(existing)
                        }
                        200 -> {
                            append = false
                            downloaded = 0L
                            out.setLength(0)
                            out.seek(0)
                        }
                        else -> httpError = "Server returned HTTP ${response.status}."
                    }
                },
                onBytes = { buffer, length ->
                    if (httpError == null && length > 0) {
                        out.write(buffer, 0, length)
                        downloaded += length
                        onProgress(DownloadProgress(minOf(downloaded, model.sizeBytes), model.sizeBytes))
                    }
                },
            )
        } finally {
            runCatching { out.close() }
        }

        val error = httpError
        if (error != null) {
            return DownloadResult.Failure(error, if (append) part.length() else existing)
        }

        val actual = part.length()
        if (actual != model.sizeBytes) {
            part.delete()
            return DownloadResult.Failure(
                "Size check failed. Got ${actual} bytes, expected ${model.sizeBytes}. The damaged file was removed.",
                0L,
            )
        }
        return finish(part, target, model)
    }

    private fun finish(part: File, target: File, model: LocalModel): DownloadResult {
        if (target.exists()) target.delete()
        return if (part.renameTo(target)) {
            DownloadResult.Success(target, target.length())
        } else {
            DownloadResult.Failure("Could not move the model into place.", part.length())
        }
    }
}

/** Reads the body of a GET into [onBytes], honouring coroutine cancellation. */
class OkHttpDownloadClient(
    private val client: okhttp3.OkHttpClient,
) : DownloadClient {
    override suspend fun get(
        url: String,
        rangeStart: Long,
        onStart: (DownloadResponse) -> Unit,
        onBytes: (ByteArray, Int) -> Unit,
    ) {
        val builder = okhttp3.Request.Builder()
            .url(url)
            .header("User-Agent", "NexusAI-Android/0.3.4")
            .get()
        if (rangeStart > 0L) builder.header("Range", "bytes=$rangeStart-")
        val call = client.newCall(builder.build())
        try {
            call.execute().use { response ->
                onStart(DownloadResponse(response.code, response.body.contentLength()))
                if (response.code != 200 && response.code != 206) return
                val source = response.body.source()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = source.read(buffer, 0, buffer.size)
                    if (read == -1) break
                    if (read > 0) onBytes(buffer, read)
                }
            }
        } finally {
            runCatching { call.cancel() }
        }
    }
}
