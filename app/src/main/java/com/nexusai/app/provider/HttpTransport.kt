package com.nexusai.app.provider

import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

interface HttpCallHandle {
    fun cancel()
}

/** One streaming POST. Lines are delivered in order; [onClosed] fires once with null or an error text. */
interface HttpTransport {
    fun postStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        onLine: (String) -> Unit,
        onClosed: (error: String?) -> Unit,
    ): HttpCallHandle
}

class OkHttpTransport(private val client: OkHttpClient) : HttpTransport {

    override fun postStream(
        url: String,
        headers: Map<String, String>,
        body: String,
        onLine: (String) -> Unit,
        onClosed: (error: String?) -> Unit,
    ): HttpCallHandle {
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("User-Agent", "NexusAI-Android/0.3.0")
            .post(body.toRequestBody(JSON))
        headers.forEach { (name, value) -> requestBuilder.header(name, value) }

        val call = client.newCall(requestBuilder.build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                onClosed(if (call.isCanceled()) null else friendlyNetworkError(e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val detail = runCatching { resp.body.string() }.getOrDefault("")
                        onClosed(httpErrorMessage(resp.code, detail))
                        return
                    }
                    try {
                        val source = resp.body.source()
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            onLine(line)
                        }
                        onClosed(null)
                    } catch (t: Throwable) {
                        onClosed(if (call.isCanceled()) null else friendlyNetworkError(t))
                    }
                }
            }
        })
        return object : HttpCallHandle {
            override fun cancel() {
                runCatching { call.cancel() }
            }
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        fun friendlyNetworkError(error: Throwable): String {
            val text = error.message.orEmpty()
            return when {
                text.contains("Unable to resolve host", ignoreCase = true) || text.contains("UnknownHost", ignoreCase = true) ->
                    "No connection. Check your internet connection and the base URL."
                text.contains("timeout", ignoreCase = true) -> "The request timed out. Try again."
                text.contains("Failed to connect", ignoreCase = true) || text.contains("refused", ignoreCase = true) ->
                    "Could not reach the server. Check the base URL."
                text.isBlank() -> "Network error."
                else -> "Network error: $text"
            }
        }

        fun httpErrorMessage(code: Int, body: String): String {
            val detail = extractProviderMessage(body)
            return when (code) {
                400 -> "The provider rejected the request (400)." + if (detail != null) " $detail" else " Check the model name and settings."
                401, 403 -> "The API key was rejected ($code). Check it in Settings."
                404 -> "Model or endpoint not found (404). Check the model name and base URL."
                429 -> "Rate limit or quota reached (429). Wait a moment and try again."
                in 500..599 -> "The provider had a server error ($code). Try again."
                else -> "Provider error ($code)." + if (detail != null) " $detail" else ""
            }
        }

        private fun extractProviderMessage(body: String): String? {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return null
            return trimmed.take(160).replace(Regex("\\s+"), " ")
        }
    }
}
