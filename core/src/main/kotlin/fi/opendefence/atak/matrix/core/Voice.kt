package fi.opendefence.atak.matrix.core

/**
 * The arithmetic of voice messages (docs/features.md, Voice messages): the waveform Element X draws, and lengths as a
 * clock shows them.
 */
object Voice {
    /**
     * Below this a press was a tap or a slip, not a message: it is dropped and the user told how to record. A 1 s
     * recording sent by mistake on a test (ATAK 5.9, December 2026) set it above that.
     */
    const val MIN_MS = 1500L

    /** The loudness samples taken while recording, as at most [count] bars: each bar the loudest of its share. */
    fun waveform(
        levels: List<Float>,
        count: Int,
    ): List<Float> {
        if (levels.isEmpty() || count <= 0) return emptyList()
        if (levels.size <= count) return levels.map(::clamp)
        return List(count) { bar ->
            val from = bar * levels.size / count
            val to = maxOf(from + 1, (bar + 1) * levels.size / count)
            clamp(levels.subList(from, to).max())
        }
    }

    /** A length as minutes and seconds, "0:07" or "12:30": whole seconds, as Element X shows them, and never 0:00. */
    fun clock(ms: Long): String {
        val seconds = if (ms <= 0) 0 else maxOf(ms / 1000, 1)
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    private fun clamp(level: Float) = if (level.isFinite()) level.coerceIn(0f, 1f) else 0f
}
