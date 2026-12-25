package com.nexusai.app.domain

/** Builds a short chat title from the first user message. */
object ChatTitle {
    const val DEFAULT_TITLE = "New chat"
    const val MAX_LENGTH = 44

    fun fromFirstMessage(text: String): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return DEFAULT_TITLE
        if (clean.length <= MAX_LENGTH) return clean.trimEnd('.', '?', '!', ',', ';', ':')
        var cut = clean.take(MAX_LENGTH)
        val lastSpace = cut.lastIndexOf(' ')
        if (lastSpace >= MAX_LENGTH / 2) cut = cut.substring(0, lastSpace)
        return cut.trimEnd('.', '?', '!', ',', ';', ':', ' ') + "…"
    }
}
