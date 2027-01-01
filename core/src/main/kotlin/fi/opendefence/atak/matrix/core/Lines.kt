package fi.opendefence.atak.matrix.core

/**
 * One line of text from outside the plugin, or typed by the user, that goes into a link, a report draft or a message
 * to another plugin (docs/features.md, Map links). A character that could hide or reorder what the user reads is
 * never kept: control and format (bidi) characters, line and paragraph separators, and half of a surrogate pair.
 */
internal object Lines {
    /** Whether [codePoint] may not appear in a line of text. A paired surrogate arrives here as the character it makes. */
    fun refused(codePoint: Int): Boolean =
        codePoint in Character.MIN_SURROGATE.code..Character.MAX_SURROGATE.code ||
            when (Character.getType(codePoint)) {
                Character.CONTROL.toInt(),
                Character.FORMAT.toInt(),
                Character.LINE_SEPARATOR.toInt(),
                Character.PARAGRAPH_SEPARATOR.toInt(),
                -> true

                else -> false
            }

    /** [text] trimmed when it is 1 to [max] characters and every character may stay; else null. */
    fun clean(
        text: String,
        max: Int,
    ): String? {
        val line = text.trim()
        if (line.isEmpty() || line.length > max) return null
        var at = 0
        while (at < line.length) {
            val codePoint = line.codePointAt(at)
            if (refused(codePoint)) return null
            at += Character.charCount(codePoint)
        }
        return line
    }

    /**
     * [text] made into a line: each refused character becomes a space, then it is trimmed and cut to [max] characters
     * without splitting a pair. Empty when nothing is left.
     */
    fun scrub(
        text: String?,
        max: Int,
    ): String {
        val line = StringBuilder()
        var at = 0
        val raw = text.orEmpty()
        while (at < raw.length && line.length <= max) {
            val codePoint = raw.codePointAt(at)
            line.appendCodePoint(if (refused(codePoint)) ' '.code else codePoint)
            at += Character.charCount(codePoint)
        }
        val trimmed = line.toString().trim()
        if (trimmed.length <= max) return trimmed
        // A cut inside a pair would leave half of one.
        val end = if (Character.isLowSurrogate(trimmed[max]) && Character.isHighSurrogate(trimmed[max - 1])) max - 1 else max
        return trimmed.substring(0, end).trimEnd()
    }
}
