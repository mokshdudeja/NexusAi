package com.nexusai.app.domain

/** One message in a provider-neutral chat history. */
data class ContextMessage(val role: String, val content: String)

/** Chooses how much history goes into a request. */
object PromptBuilder {
    const val DEFAULT_CONTEXT_MESSAGES = 20

    /** Keeps the newest [limit] messages, in order. Blank messages are dropped. */
    fun lastMessages(history: List<ContextMessage>, limit: Int): List<ContextMessage> {
        val clean = history.filter { it.content.isNotBlank() }
        val take = limit.coerceAtLeast(1)
        return if (clean.size <= take) clean else clean.takeLast(take)
    }

    /** Conversation messages for a cloud request: the system prompt is sent separately. */
    fun forCloud(history: List<ContextMessage>, limit: Int): List<ContextMessage> =
        lastMessages(history, limit).map { it.copy(role = normalizeRole(it.role)) }

    /** Conversation messages for a local model: the system prompt becomes the first message. */
    fun forLocal(systemPrompt: String, history: List<ContextMessage>, limit: Int): List<ContextMessage> {
        val messages = ArrayList<ContextMessage>()
        if (systemPrompt.isNotBlank()) {
            messages.add(ContextMessage("system", systemPrompt.trim()))
        }
        messages.addAll(lastMessages(history, limit).map { it.copy(role = normalizeRole(it.role)) })
        return messages
    }

    /** Some providers need the history to start with a user turn. */
    fun dropLeadingAssistant(messages: List<ContextMessage>): List<ContextMessage> {
        val index = messages.indexOfFirst { it.role == "user" }
        return if (index <= 0) messages else messages.drop(index)
    }

    /** Joins consecutive messages with the same role, which Anthropic and Gemini expect. */
    fun mergeSameRole(messages: List<ContextMessage>): List<ContextMessage> {
        val result = ArrayList<ContextMessage>()
        for (message in messages) {
            val last = result.lastOrNull()
            if (last != null && last.role == message.role) {
                result[result.size - 1] = last.copy(content = last.content + "\n\n" + message.content)
            } else {
                result.add(message)
            }
        }
        return result
    }

    /** Fallback prompt for models without a usable chat template. */
    fun fallbackLocalPrompt(messages: List<ContextMessage>): String {
        val sb = StringBuilder()
        for (message in messages) {
            val label = when (message.role) {
                "system" -> "System"
                "assistant" -> "Assistant"
                else -> "User"
            }
            sb.append(label).append(": ").append(message.content.trim()).append("\n\n")
        }
        sb.append("Assistant: ")
        return sb.toString()
    }

    private fun normalizeRole(role: String): String = when (role.lowercase()) {
        "assistant", "model" -> "assistant"
        "system" -> "system"
        else -> "user"
    }
}
