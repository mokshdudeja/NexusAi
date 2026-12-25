package com.nexusai.app.provider

import com.nexusai.app.domain.PromptBuilder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun JsonElement?.asString(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    return if (primitive.isString) primitive.content else null
}

internal fun JsonElement?.asObject(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

internal fun parseJsonObject(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** Request building and SSE parsing for OpenAI-compatible chat completions (OpenAI, Groq, custom). */
object OpenAiWire {

    fun buildRequest(request: ProviderRequest): String {
        val body = buildJsonObject {
            put("model", request.model)
            put("stream", true)
            put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            putJsonArray("messages") {
                if (request.systemPrompt.isNotBlank()) {
                    add(buildJsonObject { put("role", "system"); put("content", request.systemPrompt) })
                }
                request.messages.forEach { message ->
                    add(buildJsonObject { put("role", message.role); put("content", message.content) })
                }
            }
        }
        return body.toString()
    }

    fun parseLine(line: String): SseEvent {
        val payload = SseLine.dataPayload(line) ?: return SseEvent.Ignore
        if (payload.isEmpty()) return SseEvent.Ignore
        if (payload == "[DONE]") return SseEvent.Done
        val root = parseJsonObject(payload) ?: return SseEvent.Ignore
        root["error"]?.let { error ->
            val message = error.asObject()?.get("message").asString() ?: error.asString()
            return SseEvent.Error(message?.takeIf { it.isNotBlank() } ?: "The provider returned an error.")
        }
        val choice = root["choices"].asArray()?.firstOrNull().asObject() ?: return SseEvent.Ignore
        val delta = choice["delta"].asObject()
        val text = delta?.get("content").asString() ?: choice["text"].asString()
        return if (text.isNullOrEmpty()) SseEvent.Ignore else SseEvent.Delta(text)
    }
}

/** Request building and SSE parsing for the Anthropic Messages API. */
object AnthropicWire {

    fun buildRequest(request: ProviderRequest): String {
        val conversation = PromptBuilder.mergeSameRole(PromptBuilder.dropLeadingAssistant(request.messages))
        val body = buildJsonObject {
            put("model", request.model)
            put("max_tokens", request.maxTokens)
            put("stream", true)
            put("temperature", request.temperature)
            if (request.systemPrompt.isNotBlank()) put("system", request.systemPrompt)
            putJsonArray("messages") {
                conversation.forEach { message ->
                    add(buildJsonObject { put("role", message.role); put("content", message.content) })
                }
            }
        }
        return body.toString()
    }

    fun parseLine(line: String): SseEvent {
        val payload = SseLine.dataPayload(line) ?: return SseEvent.Ignore
        if (payload.isEmpty() || payload == "[DONE]") return SseEvent.Ignore
        val root = parseJsonObject(payload) ?: return SseEvent.Ignore
        return when (root["type"].asString()) {
            "content_block_delta" -> {
                val text = root["delta"].asObject()?.get("text").asString()
                if (text.isNullOrEmpty()) SseEvent.Ignore else SseEvent.Delta(text)
            }
            "message_stop" -> SseEvent.Done
            "error" -> {
                val message = root["error"].asObject()?.get("message").asString()
                SseEvent.Error(message?.takeIf { it.isNotBlank() } ?: "The provider returned an error.")
            }
            else -> SseEvent.Ignore
        }
    }
}

/** Request building and SSE parsing for the Gemini `streamGenerateContent?alt=sse` endpoint. */
object GeminiWire {

    fun buildRequest(request: ProviderRequest): String {
        val conversation = PromptBuilder.mergeSameRole(PromptBuilder.dropLeadingAssistant(request.messages))
        val body = buildJsonObject {
            if (request.systemPrompt.isNotBlank()) {
                putJsonObject("system_instruction") {
                    putJsonArray("parts") { add(buildJsonObject { put("text", request.systemPrompt) }) }
                }
            }
            putJsonArray("contents") {
                conversation.forEach { message ->
                    add(
                        buildJsonObject {
                            put("role", if (message.role == "assistant") "model" else "user")
                            putJsonArray("parts") { add(buildJsonObject { put("text", message.content) }) }
                        }
                    )
                }
            }
            putJsonObject("generationConfig") {
                put("temperature", request.temperature)
                put("maxOutputTokens", request.maxTokens)
            }
        }
        return body.toString()
    }

    fun parseLine(line: String): SseEvent {
        val payload = SseLine.dataPayload(line) ?: return SseEvent.Ignore
        if (payload.isEmpty() || payload == "[DONE]") return SseEvent.Ignore
        val root = parseJsonObject(payload) ?: return SseEvent.Ignore
        root["error"]?.let { error ->
            val message = error.asObject()?.get("message").asString()
            return SseEvent.Error(message?.takeIf { it.isNotBlank() } ?: "Gemini returned an error.")
        }
        val candidate = root["candidates"].asArray()?.firstOrNull().asObject()
        if (candidate == null) {
            val blocked = root["promptFeedback"].asObject()?.get("blockReason").asString()
            return if (blocked != null) SseEvent.Error("Blocked by safety settings ($blocked).") else SseEvent.Ignore
        }
        val parts = candidate["content"].asObject()?.get("parts").asArray()
        val text = parts?.joinToString("") { it.asObject()?.get("text").asString().orEmpty() }.orEmpty()
        if (text.isNotEmpty()) return SseEvent.Delta(text)
        if (candidate["finishReason"].asString() == "SAFETY") return SseEvent.Error("Blocked by safety settings.")
        return SseEvent.Ignore
    }
}
