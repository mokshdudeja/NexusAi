package com.nexusai.app.domain

import java.io.ByteArrayOutputStream

/**
 * Token bytes from llama.cpp can stop in the middle of a UTF-8 character (an emoji spans several
 * tokens). This decoder emits only complete characters and keeps the incomplete tail for later.
 */
class Utf8StreamDecoder {
    private val pending = ByteArrayOutputStream()

    fun append(bytes: ByteArray): String {
        pending.write(bytes)
        val data = pending.toByteArray()
        val complete = completePrefixLength(data)
        if (complete <= 0) return ""
        val text = String(data, 0, complete, Charsets.UTF_8)
        pending.reset()
        if (complete < data.size) pending.write(data, complete, data.size - complete)
        return text
    }

    /** Emits anything left, replacing broken bytes. Used when generation ends. */
    fun flush(): String {
        val data = pending.toByteArray()
        pending.reset()
        if (data.isEmpty()) return ""
        return String(data, Charsets.UTF_8)
    }

    private fun completePrefixLength(data: ByteArray): Int {
        var i = 0
        while (i < data.size) {
            val b = data[i].toInt() and 0xFF
            val expected = when {
                b < 0x80 -> 1
                b in 0xC2..0xDF -> 2
                b in 0xE0..0xEF -> 3
                b in 0xF0..0xF4 -> 4
                else -> 0 // stray continuation or invalid lead byte: consume it alone
            }
            if (expected == 0) {
                i++
                continue
            }
            if (i + expected > data.size) return i // wait for the rest of the character
            var valid = true
            for (k in 1 until expected) {
                val next = data[i + k].toInt() and 0xFF
                if (next !in 0x80..0xBF) {
                    valid = false
                    break
                }
            }
            i += if (valid) expected else 1
        }
        return i
    }
}
