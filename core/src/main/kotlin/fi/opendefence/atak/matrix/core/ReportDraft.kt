package fi.opendefence.atak.matrix.core

/**
 * The text a chat opens with when a map item is linked in it (docs/features.md, Map links): who it is for, who writes,
 * and the item, with the cursor after it for the user's own words. Nothing is sent until the user sends it: a link
 * alone is no report.
 */
object ReportDraft {
    /** The most characters a recipient holds. */
    const val MAX_RECIPIENT = 24

    /** What the draft says to when the user has set no recipient. */
    private const val HEY = "Hey"
    private const val HEI = "Hei"

    // A callsign comes from ATAK, which lets a user write anything in it.
    private const val MAX_CALLSIGN = 32

    /** The recipient in [text] as stored: trimmed, 1 to [MAX_RECIPIENT] characters on one line; null when it is not one. */
    fun recipient(text: String): String? = Lines.clean(text, MAX_RECIPIENT)

    /**
     * `<recipient>, this is <callsign>, <link>, ` (Finnish `<recipient>, tässä <callsign>, <link>, `). A recipient
     * that is blank, or not one, is "Hey" ("Hei"). A blank [callsign] leaves out the "this is" part. [link] is
     * [MapLink.text].
     */
    fun text(
        recipient: String,
        callsign: String,
        link: String,
        finnish: Boolean,
    ): String {
        val to = recipient(recipient) ?: if (finnish) HEI else HEY
        val who = Lines.scrub(callsign, MAX_CALLSIGN)
        val from = if (who.isEmpty()) "" else "${if (finnish) "tässä" else "this is"} $who, "
        return "$to, $from$link, "
    }

    /**
     * What the user wrote in the composer's [text], without [draft], the report it began with if it still does: the
     * words after the draft, trimmed, or all of the text, trimmed. A new report puts its draft first and these after it
     * ([opening]). None left means the composer holds only the draft, so removing the link clears it.
     */
    fun written(
        text: String,
        draft: String?,
    ): String = text.removePrefix(draft.orEmpty()).trim()

    /** The composer's text for a new report: its [draft], then the [words] the user had written. */
    fun opening(
        draft: String,
        words: String,
    ): String = draft + words
}
