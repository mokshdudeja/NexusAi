package com.nexusai.app.data

import com.nexusai.app.data.db.ChatDao
import com.nexusai.app.data.db.ChatEntity
import com.nexusai.app.data.db.ChatSummary
import com.nexusai.app.data.db.MessageEntity
import com.nexusai.app.domain.ChatTitle
import kotlinx.coroutines.flow.Flow

enum class ChatRole(val id: String) {
    USER("user"),
    ASSISTANT("assistant");

    companion object {
        fun fromId(id: String): ChatRole = entries.firstOrNull { it.id == id } ?: ASSISTANT
    }
}

/** Chat history on top of Room. All writes go through here so timestamps stay consistent. */
class ChatRepository(
    private val dao: ChatDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun observeChats(): Flow<List<ChatSummary>> = dao.observeChats()

    fun observeChat(chatId: Long): Flow<ChatEntity?> = dao.observeChat(chatId)

    fun observeMessages(chatId: Long): Flow<List<MessageEntity>> = dao.observeMessages(chatId)

    suspend fun getChat(id: Long): ChatEntity? = dao.getChat(id)

    suspend fun getMessages(chatId: Long): List<MessageEntity> = dao.getMessages(chatId)

    suspend fun createChat(title: String): Long {
        val time = now()
        val cleanTitle = title.trim().ifEmpty { ChatTitle.DEFAULT_TITLE }.take(ChatTitle.MAX_LENGTH)
        return dao.insertChat(ChatEntity(title = cleanTitle, createdAt = time, updatedAt = time))
    }

    suspend fun addMessage(chatId: Long, role: ChatRole, content: String, model: String? = null): Long {
        val id = dao.insertMessage(
            MessageEntity(
                chatId = chatId,
                role = role.id,
                content = content,
                createdAt = now(),
                model = model?.takeIf { it.isNotBlank() },
            )
        )
        dao.touchChat(chatId, now())
        return id
    }

    suspend fun updateMessage(messageId: Long, content: String) = dao.updateMessage(messageId, content)

    suspend fun renameChat(chatId: Long, title: String) {
        val clean = title.trim().replace(Regex("\\s+"), " ").take(ChatTitle.MAX_LENGTH)
        if (clean.isEmpty()) return
        dao.renameChat(chatId, clean, now())
    }

    suspend fun deleteChat(chatId: Long) = dao.deleteChat(chatId)
}
