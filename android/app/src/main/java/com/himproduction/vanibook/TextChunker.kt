package com.himproduction.vanibook

enum class ScriptLang {
    HINDI, ENGLISH
}

object TextChunker {

    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[।॥.?!])\\s+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val BLANK_LINE_REGEX = Regex("\\n{2,}")

    fun containsDevanagari(text: String): Boolean {
        for (ch in text) {
            if (ch in '\u0900'..'\u097F') return true
        }
        return false
    }

    fun detectLanguage(text: String): ScriptLang {
        var devCount = 0
        var latinCount = 0
        for (ch in text) {
            when {
                ch in '\u0900'..'\u097F' -> devCount++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
            }
        }
        return if (devCount > 0 && devCount * 2 >= latinCount) {
            ScriptLang.HINDI
        } else {
            ScriptLang.ENGLISH
        }
    }

    /**
     * Splits any arbitrarily long paragraph into TTS-safe chunks (~340 chars max)
     * respecting Hindi poorna viram (।), double danda (॥), and English punctuation.
     * Guarantees Android TTS never hits its 4,000-char utterance ceiling.
     */
    fun splitIntoSpeechChunks(paragraph: String, maxChars: Int = 340): List<String> {
        val clean = paragraph.replace(MULTI_SPACE_REGEX, " ").trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.length <= maxChars) return listOf(clean)

        val sentences = clean.split(SENTENCE_SPLIT_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val result = ArrayList<String>()
        val current = StringBuilder()

        for (sentence in sentences) {
            if (sentence.length > maxChars) {
                if (current.isNotEmpty()) {
                    result.add(current.toString().trim())
                    current.setLength(0)
                }
                splitLongSentence(sentence, maxChars, result)
            } else if (current.isEmpty()) {
                current.append(sentence)
            } else if (current.length + 1 + sentence.length <= maxChars) {
                current.append(' ').append(sentence)
            } else {
                result.add(current.toString().trim())
                current.setLength(0)
                current.append(sentence)
            }
        }
        if (current.isNotEmpty()) {
            result.add(current.toString().trim())
        }
        return result
    }

    private fun splitLongSentence(sentence: String, maxChars: Int, out: MutableList<String>) {
        var start = 0
        val len = sentence.length
        while (start < len) {
            val end = (start + maxChars).coerceAtMost(len)
            if (end == len) {
                out.add(sentence.substring(start).trim())
                break
            }
            var cut = sentence.lastIndexOf(',', end)
            if (cut <= start + maxChars / 3) {
                cut = sentence.lastIndexOf(' ', end)
            }
            if (cut <= start) {
                cut = end
            }
            val piece = sentence.substring(start, cut).trim()
            if (piece.isNotEmpty()) out.add(piece)
            start = cut
            while (start < len && (sentence[start] == ' ' || sentence[start] == ',')) {
                start++
            }
        }
    }

    fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        var count = 0
        var inWord = false
        for (ch in trimmed) {
            if (ch.isWhitespace()) {
                inWord = false
            } else if (!inWord) {
                inWord = true
                count++
            }
        }
        return count
    }

    /**
     * Breaks raw text into comfortable book paragraphs (~750 chars soft cap)
     * so huge unbroken blocks still highlight & scroll smoothly line-by-line.
     */
    fun normalizeToParagraphs(rawText: String, softCapChars: Int = 750): List<String> {
        val out = ArrayList<String>()
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n')
        val blocks = normalized.split(BLANK_LINE_REGEX)
        for (block in blocks) {
            val singleLines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (singleLines.isEmpty()) continue
            val joined = singleLines.joinToString(" ").replace(MULTI_SPACE_REGEX, " ").trim()
            if (joined.length <= softCapChars) {
                out.add(joined)
            } else {
                val chunks = splitIntoSpeechChunks(joined, maxChars = softCapChars)
                out.addAll(chunks)
            }
        }
        return out
    }
}
