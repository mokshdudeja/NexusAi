package com.nexusai.app

import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.provider.AnthropicWire
import com.nexusai.app.provider.GeminiWire
import com.nexusai.app.provider.OpenAiWire
import com.nexusai.app.provider.ProviderRequest
import com.nexusai.app.provider.SseEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderWiresTest {

    private val request = ProviderRequest(
        model = "test-model",
        baseUrl = "https://api.example.test/v1",
        apiKey = "secret",
        systemPrompt = "Be brief.",
        messages = listOf(
            ContextMessage("user", "Hi"),
            ContextMessage("assistant", "Hello"),
            ContextMessage("user", "Explain GGUF"),
        ),
        temperature = 0.4f,
        maxTokens = 256,
    )

    // ---- OpenAI wire ----

    @Test
    fun openAiRequest_hasModelStreamSystemAndMessages() {
        val json = Json.parseToJsonElement(OpenAiWire.buildRequest(request)).jsonObject
        assertEquals("test-model", json["model"]!!.jsonPrimitive.content)
        assertTrue(json["stream"]!!.jsonPrimitive.content.toBoolean())
        assertEquals("0.4", json["temperature"]!!.jsonPrimitive.content)
        assertEquals("256", json["max_tokens"]!!.jsonPrimitive.content)
        val messages = json["messages"]!!.jsonArray
        assertEquals(4, messages.size)
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("Hi", messages[1].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("Explain GGUF", messages[3].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test
    fun openAiRequest_withoutSystemPromptHasNoSystemMessage() {
        val json = Json.parseToJsonElement(OpenAiWire.buildRequest(request.copy(systemPrompt = " "))).jsonObject
        assertEquals(3, json["messages"]!!.jsonArray.size)
    }

    @Test
    fun openAiLine_readsDeltaContent() {
        val line = """data: {"choices":[{"delta":{"content":"Hel"}}]}"""
        assertEquals(SseEvent.Delta("Hel"), OpenAiWire.parseLine(line))
    }

    @Test
    fun openAiLine_doneMarker() {
        assertEquals(SseEvent.Done, OpenAiWire.parseLine("data: [DONE]"))
    }

    @Test
    fun openAiLine_ignoresCommentsBlankAndEventNames() {
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine(": keep-alive"))
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine(""))
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("event: message"))
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("data: "))
    }

    @Test
    fun openAiLine_readsErrorObject() {
        val event = OpenAiWire.parseLine("""data: {"error":{"message":"Invalid API key"}}""")
        assertEquals(SseEvent.Error("Invalid API key"), event)
    }

    @Test
    fun openAiLine_brokenJsonIsIgnored() {
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("data: {not json"))
    }

    @Test
    fun openAiLine_emptyOrNullDeltaIsIgnored() {
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("""data: {"choices":[{"delta":{"content":""}}]}"""))
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("""data: {"choices":[{"delta":{"role":"assistant"}}]}"""))
        assertEquals(SseEvent.Ignore, OpenAiWire.parseLine("""data: {"choices":[]}"""))
    }

    // ---- Anthropic wire ----

    @Test
    fun anthropicRequest_hasSystemMaxTokensAndMergedMessages() {
        val merged = request.copy(
            messages = listOf(
                ContextMessage("assistant", "Leading assistant should drop"),
                ContextMessage("user", "One"),
                ContextMessage("user", "Two"),
                ContextMessage("assistant", "Three"),
            )
        )
        val json = Json.parseToJsonElement(AnthropicWire.buildRequest(merged)).jsonObject
        assertEquals("test-model", json["model"]!!.jsonPrimitive.content)
        assertEquals("256", json["max_tokens"]!!.jsonPrimitive.content)
        assertEquals("Be brief.", json["system"]!!.jsonPrimitive.content)
        assertTrue(json["stream"]!!.jsonPrimitive.content.toBoolean())
        val messages = json["messages"]!!.jsonArray
        assertEquals(2, messages.size)
        assertEquals("user", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("One\n\nTwo", messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertEquals("assistant", messages[1].jsonObject["role"]!!.jsonPrimitive.content)
    }

    @Test
    fun anthropicRequest_omitsBlankSystem() {
        val json = Json.parseToJsonElement(AnthropicWire.buildRequest(request.copy(systemPrompt = ""))).jsonObject
        assertFalse(json.containsKey("system"))
    }

    @Test
    fun anthropicLine_deltaText() {
        val line = """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hi"}}"""
        assertEquals(SseEvent.Delta("Hi"), AnthropicWire.parseLine(line))
    }

    @Test
    fun anthropicLine_messageStopIsDone() {
        assertEquals(SseEvent.Done, AnthropicWire.parseLine("""data: {"type":"message_stop"}"""))
    }

    @Test
    fun anthropicLine_errorEvent() {
        val line = """data: {"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""
        assertEquals(SseEvent.Error("Overloaded"), AnthropicWire.parseLine(line))
    }

    @Test
    fun anthropicLine_pingAndEmptyDeltaAreIgnored() {
        assertEquals(SseEvent.Ignore, AnthropicWire.parseLine("""event: ping"""))
        assertEquals(SseEvent.Ignore, AnthropicWire.parseLine("""data: {"type":"ping"}"""))
        assertEquals(SseEvent.Ignore, AnthropicWire.parseLine("""data: {"type":"content_block_delta","delta":{"text":""}}"""))
    }

    // ---- Gemini wire ----

    @Test
    fun geminiRequest_mapsRolesAndConfig() {
        val json = Json.parseToJsonElement(GeminiWire.buildRequest(request)).jsonObject
        val system = json["system_instruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content
        assertEquals("Be brief.", system)
        val contents = json["contents"]!!.jsonArray
        assertEquals(3, contents.size)
        assertEquals("user", contents[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("model", contents[1].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Explain GGUF", contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val config = json["generationConfig"]!!.jsonObject
        assertEquals("256", config["maxOutputTokens"]!!.jsonPrimitive.content)
    }

    @Test
    fun geminiRequest_withoutSystemHasNoInstruction() {
        val json = Json.parseToJsonElement(GeminiWire.buildRequest(request.copy(systemPrompt = ""))).jsonObject
        assertFalse(json.containsKey("system_instruction"))
    }

    @Test
    fun geminiLine_joinsAllParts() {
        val line = """data: {"candidates":[{"content":{"parts":[{"text":"Hel"},{"text":"lo"}]}}]}"""
        assertEquals(SseEvent.Delta("Hello"), GeminiWire.parseLine(line))
    }

    @Test
    fun geminiLine_blockedPromptIsError() {
        val line = """data: {"promptFeedback":{"blockReason":"SAFETY"}}"""
        assertEquals(SseEvent.Error("Blocked by safety settings (SAFETY)."), GeminiWire.parseLine(line))
    }

    @Test
    fun geminiLine_safetyFinishWithoutTextIsError() {
        val line = """data: {"candidates":[{"finishReason":"SAFETY"}]}"""
        assertEquals(SseEvent.Error("Blocked by safety settings."), GeminiWire.parseLine(line))
    }

    @Test
    fun geminiLine_errorObjectAndEmptyChunk() {
        assertEquals(SseEvent.Error("Quota"), GeminiWire.parseLine("""data: {"error":{"message":"Quota"}}"""))
        assertEquals(SseEvent.Ignore, GeminiWire.parseLine("""data: {"candidates":[{"finishReason":"STOP"}]}"""))
        assertEquals(SseEvent.Ignore, GeminiWire.parseLine("data: [DONE]"))
    }
}
