package fi.opendefence.atak.matrix.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Where a message was sent from (PLAN.md R6): degrees, and the fix's accuracy in metres. */
data class Position(
    val lat: Double,
    val lon: Double,
    val accuracy: Double,
) {
    /** The `geo` URI the message carries (RFC 5870), with the accuracy as `u`. */
    fun geoUri(): String = "geo:${round(lat)},${round(lon)};u=${accuracy.coerceIn(0.0, MAX_ACCURACY).toLong()}"

    fun metresTo(other: Position): Double {
        val dLat = Math.toRadians(other.lat - lat)
        val dLon = Math.toRadians(other.lon - lon)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_M * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    companion object {
        /** The marker that starts the text line Element X users see; ODMatrix shows a chip instead. */
        const val LINE_MARK = "📍 "
        private const val EARTH_M = 6_371_000.0
        private const val MAX_ACCURACY = 100_000.0
        private const val MAX_URI = 100
        private val geo = Regex("geo:(-?\\d{1,3}(?:\\.\\d{1,10})?),(-?\\d{1,3}(?:\\.\\d{1,10})?)(?:;u=(\\d{1,6}(?:\\.\\d+)?))?")

        // Six decimals: about 0.1 m, more than any phone's fix.
        private fun round(degrees: Double) = "%.6f".format(java.util.Locale.ROOT, degrees).trimEnd('0').trimEnd('.')

        /** A valid position, or null for anything else: another user's message is untrusted input. */
        fun of(
            lat: Double,
            lon: Double,
            accuracy: Double,
        ): Position? {
            if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            if (lat == 0.0 && lon == 0.0) return null // ATAK's "no fix"
            return Position(lat, lon, if (accuracy.isFinite() && accuracy >= 0) accuracy else 0.0)
        }

        fun parse(geoUri: String): Position? {
            if (geoUri.length > MAX_URI) return null
            val (lat, lon, u) = geo.matchEntire(geoUri.trim())?.destructured ?: return null
            return of(lat.toDouble(), lon.toDouble(), u.toDoubleOrNull() ?: 0.0)
        }

        /**
         * Whether a message gets the text line for Element X users: the first in a room, or after the sender has
         * moved more than [MOVED_M] or [STALE_MS] has passed since the last line there.
         */
        fun lineDue(
            last: Position?,
            lastAt: Long,
            now: Position,
            at: Long,
        ): Boolean = last == null || last.metresTo(now) > MOVED_M || at - lastAt > STALE_MS

        /** [body] without a trailing location line: ODMatrix shows the position as a chip. */
        fun withoutLine(body: String): String {
            val cut = lineAt(body)
            return if (cut >= 0) body.substring(0, cut).trimEnd() else body
        }

        /** [edited] with the location line [original] ended with, so Element X users keep seeing it after an edit. */
        fun keepLine(
            original: String,
            edited: String,
        ): String {
            val cut = lineAt(original)
            return if (cut >= 0) edited.trimEnd() + "\n\n" + original.substring(cut + 1) else edited
        }

        // Where a trailing location line starts (its newline), or -1.
        private fun lineAt(body: String): Int {
            val cut = body.lastIndexOf("\n$LINE_MARK")
            return if (cut >= 0 && body.indexOf('\n', cut + 1) < 0) cut else -1
        }

        const val MOVED_M = 100.0
        const val STALE_MS = 10 * 60_000L
    }
}
