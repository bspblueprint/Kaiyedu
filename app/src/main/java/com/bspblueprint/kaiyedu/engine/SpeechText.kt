package com.bspblueprint.kaiyedu.engine

/** Prepares text for reading aloud. */
object SpeechText {

    /** Cuts text at line ends, sentence ends or spaces, never inside a word unless a single word is longer than [max]. */
    fun split(text: String, max: Int = 600): List<String> {
        val parts = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > max) {
            val window = rest.substring(0, max)
            val sentence = maxOf(window.lastIndexOf('\n'), window.lastIndexOfAny(charArrayOf('.', '!', '?', '।', '。')))
            var cut = when {
                sentence > max / 3 -> sentence + 1
                window.lastIndexOf(' ') > 0 -> window.lastIndexOf(' ') + 1
                else -> max
            }
            if (Character.isHighSurrogate(rest[cut - 1])) cut--
            rest.substring(0, cut).trim().takeIf { it.isNotEmpty() }?.let(parts::add)
            rest = rest.substring(cut).trimStart()
        }
        if (rest.isNotBlank()) parts.add(rest.trim())
        return parts
    }

    /** The language a script belongs to, or null for Latin text, whose language can't be told from its letters. */
    fun languageOf(text: String): String? {
        val counts = HashMap<String, Int>()
        for (c in text) {
            val tag = when (c) {
                in '\u0B80'..'\u0BFF' -> "ta"
                in '\u0900'..'\u097F' -> "hi"
                in '\u0600'..'\u06FF' -> "ar"
                in '\u0400'..'\u04FF' -> "ru"
                in '\u3040'..'\u30FF' -> "ja"
                in '\uAC00'..'\uD7AF' -> "ko"
                in '\u4E00'..'\u9FFF' -> "zh"
                else -> if (c.isLetter()) "" else continue
            }
            counts[tag] = (counts[tag] ?: 0) + 1
        }
        // Japanese mixes its own letters with Chinese characters
        if ((counts["ja"] ?: 0) > 0) counts["ja"] = counts["ja"]!! + (counts.remove("zh") ?: 0)
        return counts.maxByOrNull { it.value }?.key?.takeIf { it.isNotEmpty() }
    }
}
