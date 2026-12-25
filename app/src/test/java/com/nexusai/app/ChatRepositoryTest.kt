package com.nexusai.app

import com.nexusai.app.data.ChatRepository
import com.nexusai.app.data.ChatRole
import com.nexusai.app.data.db.ChatEntity
import com.nexusai.app.fakes.FakeChatDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRepositoryTest {

    private var clock = 1_000L
    private val dao = FakeChatDao()
    private val repo = ChatRepository(dao) { clock }

    @Test
    fun createChat_trimsTitleAndSetsTimestamps() = runTest {
        clock = 5_000L
        val id = repo.createChat("  Kyoto trip  ")
        val chat = dao.getChat(id)!!
        assertEquals("Kyoto trip", chat.title)
        assertEquals(5_000L, chat.createdAt)
        assertEquals(5_000L, chat.updatedAt)
    }

    @Test
    fun createChat_usesDefaultTitleWhenBlank() = runTest {
        val id = repo.createChat("   ")
        assertEquals("New chat", dao.getChat(id)!!.title)
    }

    @Test
    fun createChat_truncatesLongTitle() = runTest {
        val id = repo.createChat("x".repeat(120))
        assertEquals(44, dao.getChat(id)!!.title.length)
    }

    @Test
    fun addMessage_storesRoleContentAndTouchesChat() = runTest {
        val id = repo.createChat("Chat")
        clock = 2_000L
        val messageId = repo.addMessage(id, ChatRole.USER, "Hello", model = "gpt-4o-mini")
        clock = 3_000L
        repo.addMessage(id, ChatRole.ASSISTANT, "Hi there", model = null)

        val messages = repo.getMessages(id)
        assertEquals(listOf("user", "assistant"), messages.map { it.role })
        assertEquals(listOf("Hello", "Hi there"), messages.map { it.content })
        assertEquals("gpt-4o-mini", messages[0].model)
        assertNull(messages[1].model)
        assertEquals(3_000L, dao.getChat(id)!!.updatedAt)
        assertEquals(messageId, messages[0].id)
    }

    @Test
    fun addMessage_treatsBlankModelAsNull() = runTest {
        val id = repo.createChat("Chat")
        repo.addMessage(id, ChatRole.USER, "Hi", model = "  ")
        assertNull(repo.getMessages(id).single().model)
    }

    @Test
    fun updateMessage_changesContent() = runTest {
        val id = repo.createChat("Chat")
        val messageId = repo.addMessage(id, ChatRole.USER, "Old")
        repo.updateMessage(messageId, "New")
        assertEquals("New", repo.getMessages(id).single().content)
    }

    @Test
    fun renameChat_cleansWhitespaceAndIgnoresBlank() = runTest {
        val id = repo.createChat("Old title")
        repo.renameChat(id, "   A   new\n\ttitle   ")
        assertEquals("A new title", dao.getChat(id)!!.title)
        repo.renameChat(id, "   ")
        assertEquals("A new title", dao.getChat(id)!!.title)
        repo.renameChat(id, "y".repeat(100))
        assertEquals(44, dao.getChat(id)!!.title.length)
    }

    @Test
    fun deleteChat_removesChatAndItsMessagesOnly() = runTest {
        val first = repo.createChat("First")
        val second = repo.createChat("Second")
        repo.addMessage(first, ChatRole.USER, "One")
        repo.addMessage(first, ChatRole.ASSISTANT, "Two")
        repo.addMessage(second, ChatRole.USER, "Keep")

        repo.deleteChat(first)

        assertNull(dao.getChat(first))
        assertTrue(repo.getMessages(first).isEmpty())
        assertEquals(listOf("Keep"), repo.getMessages(second).map { it.content })
    }

    @Test
    fun observeChats_ordersByUpdatedAtAndCountsMessages() = runTest {
        val older = repo.createChat("Older")
        clock = 2_000L
        val newer = repo.createChat("Newer")
        clock = 3_000L
        repo.addMessage(older, ChatRole.USER, "Bump")
        clock = 4_000L
        repo.addMessage(older, ChatRole.ASSISTANT, "Latest reply")

        val chats = repo.observeChats().first()
        assertEquals(listOf(older, newer), chats.map { it.id })
        assertEquals(2, chats[0].messageCount)
        assertEquals("Latest reply", chats[0].lastMessage)
        assertEquals(0, chats[1].messageCount)
        assertNull(chats[1].lastMessage)
    }

    @Test
    fun observeChat_emitsRenamedTitle() = runTest {
        val id = repo.createChat("Before")
        repo.renameChat(id, "After")
        assertEquals("After", repo.observeChat(id).first()?.title)
    }

    @Test
    fun observeChat_missingChatIsNull() = runTest {
        repo.createChat(ChatEntity(23, "x", 1, 1).title)
        assertNull(repo.observeChat(999).first())
    }
}
