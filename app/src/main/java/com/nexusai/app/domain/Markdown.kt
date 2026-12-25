package com.nexusai.app.domain

/** Tiny markdown subset for assistant replies: paragraphs, headings, lists, fenced code, bold, italic, inline code. */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class ListItem(val text: String, val ordered: Boolean, val marker: String) : MdBlock
    data class Code(val language: String, val code: String) : MdBlock
}

sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Bold(val text: String) : MdInline
    data class Italic(val text: String) : MdInline
    data class Code(val text: String) : MdInline
}

object MarkdownParser {

    fun parse(markdown: String): List<MdBlock> {
        val blocks = ArrayList<MdBlock>()
        val paragraph = ArrayList<String>()
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n")
        var i = 0

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks.add(MdBlock.Paragraph(paragraph.joinToString("\n").trim()))
                paragraph.clear()
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()

            if (trimmed.startsWith("```")) {
                flushParagraph()
                val language = trimmed.removePrefix("```").trim().substringBefore(' ')
                val code = ArrayList<String>()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    code.add(lines[i])
                    i++
                }
                // Skip the closing fence when present.
                if (i < lines.size) i++
                blocks.add(MdBlock.Code(language, code.joinToString("\n")))
                continue
            }

            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            val heading = HEADING.find(trimmed)
            if (heading != null) {
                flushParagraph()
                blocks.add(MdBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
                i++
                continue
            }

            val bullet = BULLET.find(trimmed)
            if (bullet != null) {
                flushParagraph()
                blocks.add(MdBlock.ListItem(bullet.groupValues[2].trim(), ordered = false, marker = "•"))
                i++
                continue
            }

            val ordered = ORDERED.find(trimmed)
            if (ordered != null) {
                flushParagraph()
                blocks.add(MdBlock.ListItem(ordered.groupValues[2].trim(), ordered = true, marker = ordered.groupValues[1] + "."))
                i++
                continue
            }

            paragraph.add(line)
            i++
        }
        flushParagraph()
        return blocks
    }

    /** True when a code fence is still open, which happens while a reply is streaming. */
    fun hasOpenCodeFence(markdown: String): Boolean {
        val fences = markdown.replace("\r\n", "\n").split("\n").count { it.trimStart().startsWith("```") }
        return fences % 2 == 1
    }

    fun parseInline(text: String): List<MdInline> {
        val result = ArrayList<MdInline>()
        val plain = StringBuilder()
        var i = 0

        fun flush() {
            if (plain.isNotEmpty()) {
                result.add(MdInline.Text(plain.toString()))
                plain.clear()
            }
        }

        fun emit(delimiter: String, make: (String) -> MdInline): Boolean {
            val start = i + delimiter.length
            val end = text.indexOf(delimiter, start)
            if (end <= start) return false
            val inner = text.substring(start, end)
            if (inner.isBlank()) return false
            flush()
            result.add(make(inner))
            i = end + delimiter.length
            return true
        }

        while (i < text.length) {
            val c = text[i]
            when {
                c == '`' && emit("`", { MdInline.Code(it) }) -> Unit
                text.startsWith("**", i) && emit("**", { MdInline.Bold(it) }) -> Unit
                c == '*' && i + 1 < text.length && text[i + 1] != ' ' && emit("*", { MdInline.Italic(it) }) -> Unit
                else -> {
                    plain.append(c)
                    i++
                }
            }
        }
        flush()
        return result
    }

    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val BULLET = Regex("^([-*•])\\s+(.*)$")
    private val ORDERED = Regex("^(\\d{1,2})\\.\\s+(.*)$")
}
