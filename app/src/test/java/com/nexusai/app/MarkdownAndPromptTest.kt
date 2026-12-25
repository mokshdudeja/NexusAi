package com.nexusai.app

import com.nexusai.app.domain.ChatTitle
import com.nexusai.app.domain.ContextMessage
import com.nexusai.app.domain.MarkdownParser
import com.nexusai.app.domain.MdBlock
import com.nexusai.app.domain.MdInline
import com.nexusai.app.domain.PromptBuilder
import com.nexusai.app.domain.Utf8StreamDecoder
import com.nexusai.app.domain.formatBytes
import com.nexusai.app.domain.formatPercent
import com.nexusai.app.domain.formatRelativeTime
import com.nexusai.app.domain.formatTemperature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MarkdownAndPromptTest {

    // ---- Markdown blocks ----

    @Test
    fun markdown_paragraphJoinsLinesAndSplitsOnBlankLine() {
        val blocks = MarkdownParser.parse("First line\nsecond line\n\nNext paragraph")
        assertEquals(
            listOf(MdBlock.Paragraph("First line\nsecond line"), MdBlock.Paragraph("Next paragraph")),
            blocks,
        )
    }

    @Test
    fun markdown_headingsCarryLevel() {
        val blocks = MarkdownParser.parse("# Title\n### Small")
        assertEquals(
            listOf(MdBlock.Heading(1, "Title"), MdBlock.Heading(3, "Small")),
            blocks,
        )
    }

    @Test
    fun markdown_bulletsAndOrderedItems() {
        val blocks = MarkdownParser.parse("- One\n* Two\n1. First\n12. Twelfth")
        assertEquals(
            listOf(
                MdBlock.ListItem("One", ordered = false, marker = "•"),
                MdBlock.ListItem("Two", ordered = false, marker = "•"),
                MdBlock.ListItem("First", ordered = true, marker = "1."),
                MdBlock.ListItem("Twelfth", ordered = true, marker = "12."),
            ),
            blocks,
        )
    }

    @Test
    fun markdown_fencedCodeKeepsLanguageAndLines() {
        val md = "Before\n```kotlin\nfun main() {\n    println(\"hi\")\n}\n```\nAfter"
        val blocks = MarkdownParser.parse(md)
        assertEquals(3, blocks.size)
        assertEquals(MdBlock.Paragraph("Before"), blocks[0])
        assertEquals(MdBlock.Code("kotlin", "fun main() {\n    println(\"hi\")\n}"), blocks[1])
        assertEquals(MdBlock.Paragraph("After"), blocks[2])
    }

    @Test
    fun markdown_unterminatedFenceRunsToEnd() {
        val blocks = MarkdownParser.parse("```python\nprint(1)\nprint(2)")
        assertEquals(listOf(MdBlock.Code("python", "print(1)\nprint(2)")), blocks)
    }

    @Test
    fun markdown_fenceWithoutLanguageHasBlankLanguage() {
        val blocks = MarkdownParser.parse("```\nplain\n```")
        assertEquals(listOf(MdBlock.Code("", "plain")), blocks)
    }

    @Test
    fun markdown_openCodeFenceDetection() {
        assertTrue(MarkdownParser.hasOpenCodeFence("text\n```kotlin\nval a = 1"))
        assertFalse(MarkdownParser.hasOpenCodeFence("text\n```kotlin\nval a = 1\n```"))
        assertFalse(MarkdownParser.hasOpenCodeFence("no code here"))
    }

    @Test
    fun markdown_emptyInputHasNoBlocks() {
        assertTrue(MarkdownParser.parse("").isEmpty())
    }

    // ---- Markdown inline ----

    @Test
    fun inline_boldCodeAndItalic() {
        val parts = MarkdownParser.parseInline("Use **bold** and `code` and *soft* text")
        assertEquals(
            listOf(
                MdInline.Text("Use "),
                MdInline.Bold("bold"),
                MdInline.Text(" and "),
                MdInline.Code("code"),
                MdInline.Text(" and "),
                MdInline.Italic("soft"),
                MdInline.Text(" text"),
            ),
            parts,
        )
    }

    @Test
    fun inline_unmatchedMarkersStayLiteral() {
        val parts = MarkdownParser.parseInline("2 * 3 and **open and `tick")
        assertEquals(listOf(MdInline.Text("2 * 3 and **open and `tick")), parts)
    }

    @Test
    fun inline_codeWinsOverBoldInsideFenceText() {
        val parts = MarkdownParser.parseInline("**a `b` c**")
        assertEquals(listOf(MdInline.Bold("a `b` c")), parts)
    }

    // ---- Prompt builder ----

    @Test
    fun prompt_lastMessagesKeepsNewestAndDropsBlanks() {
        val history = (1..5).map { ContextMessage("user", "m$it") } + ContextMessage("assistant", " ")
        val last = PromptBuilder.lastMessages(history, 2)
        assertEquals(listOf("m4", "m5"), last.map { it.content })
    }

    @Test
    fun prompt_limitBelowOneStillSendsOneMessage() {
        val history = listOf(ContextMessage("user", "a"), ContextMessage("user", "b"))
        assertEquals(listOf("b"), PromptBuilder.lastMessages(history, 0).map { it.content })
    }

    @Test
    fun prompt_forCloudNormalizesRoles() {
        val history = listOf(ContextMessage("model", "old reply"), ContextMessage("USER", "new question"))
        val cloud = PromptBuilder.forCloud(history, 10)
        assertEquals(listOf("assistant", "user"), cloud.map { it.role })
    }

    @Test
    fun prompt_forLocalPutsSystemPromptFirst() {
        val history = listOf(ContextMessage("user", "Hi"))
        val local = PromptBuilder.forLocal("Be kind.", history, 10)
        assertEquals(listOf("system", "user"), local.map { it.role })
        assertEquals("Be kind.", local.first().content)
    }

    @Test
    fun prompt_forLocalSkipsBlankSystemPrompt() {
        val local = PromptBuilder.forLocal("  ", listOf(ContextMessage("user", "Hi")), 10)
        assertEquals(listOf("user"), local.map { it.role })
    }

    @Test
    fun prompt_dropLeadingAssistantAndMergeSameRole() {
        val messages = listOf(
            ContextMessage("assistant", "skip me"),
            ContextMessage("user", "a"),
            ContextMessage("user", "b"),
            ContextMessage("assistant", "c"),
        )
        val cleaned = PromptBuilder.mergeSameRole(PromptBuilder.dropLeadingAssistant(messages))
        assertEquals(listOf("user", "assistant"), cleaned.map { it.role })
        assertEquals("a\n\nb", cleaned.first().content)
    }

    @Test
    fun prompt_dropLeadingAssistantKeepsListWithoutUser() {
        val messages = listOf(ContextMessage("assistant", "only"))
        assertEquals(messages, PromptBuilder.dropLeadingAssistant(messages))
    }

    @Test
    fun prompt_fallbackLocalPromptLabelsRoles() {
        val text = PromptBuilder.fallbackLocalPrompt(
            listOf(
                ContextMessage("system", "Rules"),
                ContextMessage("user", "Hi"),
                ContextMessage("assistant", "Hello"),
                ContextMessage("user", "Again"),
            )
        )
        assertEquals("System: Rules\n\nUser: Hi\n\nAssistant: Hello\n\nUser: Again\n\nAssistant: ", text)
    }

    // ---- Chat title ----

    @Test
    fun chatTitle_shortMessageIsKeptWithoutTrailingPunctuation() {
        assertEquals("Plan a trip to Kyoto", ChatTitle.fromFirstMessage("Plan a trip to Kyoto?"))
    }

    @Test
    fun chatTitle_longMessageIsCutAtWordBoundary() {
        val title = ChatTitle.fromFirstMessage("Explain how on-device AI keeps my chats private and fast on a phone")
        assertTrue(title.endsWith("…"))
        assertTrue(title.length <= ChatTitle.MAX_LENGTH + 1)
        assertFalse(title.contains("  "))
    }

    @Test
    fun chatTitle_collapsesWhitespaceAndHandlesEmpty() {
        assertEquals("Hello world", ChatTitle.fromFirstMessage("  Hello \n  world  "))
        assertEquals(ChatTitle.DEFAULT_TITLE, ChatTitle.fromFirstMessage("   "))
    }

    // ---- Formatters ----

    @Test
    fun formatBytes_coversAllUnits() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1 KB", formatBytes(1024))
        // Sizes are shown in binary units: 491,400,032 bytes = 468.6 MiB.
        assertEquals("469 MB", formatBytes(491_400_032))
        assertEquals("1.0 GB", formatBytes(1_117_320_736))
        assertEquals("258 MB", formatBytes(270_590_880))
    }

    @Test
    fun formatRelativeTime_todayYesterdayAndDates() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 12, 25, 18, 0, 0, 0, zone).toInstant().toEpochMilli()
        val today = ZonedDateTime.of(2026, 12, 25, 9, 5, 0, 0, zone).toInstant().toEpochMilli()
        val yesterday = ZonedDateTime.of(2026, 12, 24, 21, 30, 0, 0, zone).toInstant().toEpochMilli()
        val older = ZonedDateTime.of(2026, 3, 2, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        val lastYear = ZonedDateTime.of(2025, 11, 30, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals("Today 09:05", formatRelativeTime(today, now, zone))
        assertEquals("Yesterday 21:30", formatRelativeTime(yesterday, now, zone))
        assertEquals("2 Mar", formatRelativeTime(older, now, zone))
        assertEquals("30 Nov 2025", formatRelativeTime(lastYear, now, zone))
    }

    @Test
    fun formatTemperatureAndPercent() {
        assertEquals("0.7", formatTemperature(0.7f))
        assertEquals("1.3", formatTemperature(1.25f))
        assertEquals("42%", formatPercent(0.42f))
        assertEquals("100%", formatPercent(1.4f))
        assertEquals("0%", formatPercent(-0.2f))
    }

    // ---- UTF-8 stream decoder ----

    @Test
    fun utf8_plainAsciiPassesThrough() {
        val decoder = Utf8StreamDecoder()
        assertEquals("Hel", decoder.append("Hel".toByteArray()))
        assertEquals("lo", decoder.append("lo".toByteArray()))
        assertEquals("", decoder.flush())
    }

    @Test
    fun utf8_splitEmojiIsHeldUntilComplete() {
        val decoder = Utf8StreamDecoder()
        val bytes = "a😀b".toByteArray(Charsets.UTF_8)
        assertEquals("a", decoder.append(bytes.copyOfRange(0, 3)))
        assertEquals("", decoder.append(bytes.copyOfRange(3, 4)))
        assertEquals("😀", decoder.append(bytes.copyOfRange(4, 5)))
        assertEquals("b", decoder.append(bytes.copyOfRange(5, 6)))
        assertEquals("", decoder.flush())
    }

    @Test
    fun utf8_splitThreeByteCharacter() {
        val decoder = Utf8StreamDecoder()
        val bytes = "€".toByteArray(Charsets.UTF_8)
        assertEquals("", decoder.append(bytes.copyOfRange(0, 1)))
        assertEquals("", decoder.append(bytes.copyOfRange(1, 2)))
        assertEquals("€", decoder.append(bytes.copyOfRange(2, 3)))
    }

    @Test
    fun utf8_invalidByteIsReplacedNotStuck() {
        val decoder = Utf8StreamDecoder()
        assertEquals("\uFFFD", decoder.append(byteArrayOf(0x80.toByte())))
        assertEquals("ok", decoder.append("ok".toByteArray()))
    }

    @Test
    fun utf8_flushEmitsIncompleteTail() {
        val decoder = Utf8StreamDecoder()
        assertEquals("", decoder.append(byteArrayOf(0xF0.toByte(), 0x9F.toByte())))
        assertTrue(decoder.flush().isNotEmpty())
        assertEquals("", decoder.flush())
    }
}
