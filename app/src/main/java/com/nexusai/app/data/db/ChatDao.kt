package com.nexusai.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {

    @Query(
        """
        SELECT chats.id AS id,
               chats.title AS title,
               chats.createdAt AS createdAt,
               chats.updatedAt AS updatedAt,
               (SELECT COUNT(*) FROM messages WHERE messages.chatId = chats.id) AS messageCount,
               (SELECT content FROM messages WHERE messages.chatId = chats.id
                 ORDER BY messages.createdAt DESC, messages.id DESC LIMIT 1) AS lastMessage
        FROM chats
        ORDER BY chats.updatedAt DESC, chats.id DESC
        """
    )
    fun observeChats(): Flow<List<ChatSummary>>

    @Query("SELECT * FROM chats WHERE id = :id")
    suspend fun getChat(id: Long): ChatEntity?

    @Query("SELECT * FROM chats WHERE id = :id")
    fun observeChat(id: Long): Flow<ChatEntity?>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt ASC, id ASC")
    fun observeMessages(chatId: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY createdAt ASC, id ASC")
    suspend fun getMessages(chatId: Long): List<MessageEntity>

    @Insert
    suspend fun insertChat(chat: ChatEntity): Long

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE chats SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameChat(id: Long, title: String, updatedAt: Long)

    @Query("UPDATE chats SET updatedAt = :updatedAt WHERE id = :id")
    suspend fun touchChat(id: Long, updatedAt: Long)

    @Query("UPDATE messages SET content = :content WHERE id = :id")
    suspend fun updateMessage(id: Long, content: String)

    @Query("DELETE FROM chats WHERE id = :id")
    suspend fun deleteChat(id: Long)
}
