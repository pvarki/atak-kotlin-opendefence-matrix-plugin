package fi.opendefence.atak.matrix.core

/**
 * A link to a map item (docs/features.md, Map links): a pointer and nothing else. It names the item by its uid and CoT
 * type, as ATAK knows it, with its name, and, after a feed send, the feed it went to. It carries no position and no
 * CoT: whoever has the item on their map can show it, and nobody else gets anything from it. Every field comes from
 * outside, so [of] checks each; the card that shows a link takes the item's own title from the map, and shows the
 * link's name, as plain text, only when the map does not have the item.
 */
class MapLink private constructor(
    val uid: String,
    val type: String,
    val name: String,
    /** The name of the feed the item was sent to, or null. */
    val feed: String?,
) {
    /** What the report draft says of the link: the name, and the feed when there is one. */
    fun text(finnish: Boolean): String = if (feed == null) name else "$name (${if (finnish) "syöte" else "feed"} $feed)"

    companion object {
        /** The most characters a link's type, name and feed hold. */
        const val MAX = 64

        private val uidGrammar = Regex("[A-Za-z0-9._:-]{1,$MAX}")
        private val typeGrammar = Regex("[a-z](-[A-Za-z0-9]+)*")

        /**
         * The link, or null unless every field is well formed: [uid] in CoT's grammar, [type] a CoT type, [name] 1 to
         * [MAX] characters on one line, [feed] null or 1 to [MAX] characters with no `|`, and no control, format or
         * broken surrogate character anywhere. [name] and [feed] are trimmed.
         */
        fun of(
            uid: String,
            type: String,
            name: String,
            feed: String?,
        ): MapLink? {
            // The type's pattern repeats a group: cap the length before matching it.
            if (uid.length > MAX || type.length > MAX || !uidGrammar.matches(uid) || !typeGrammar.matches(type)) return null
            val shown = Lines.clean(name, MAX) ?: return null
            val fed = if (feed == null) null else Lines.clean(feed, MAX)?.takeIf { '|' !in it } ?: return null
            return MapLink(uid, type, shown, fed)
        }

        /** An item's title as a link's name: one line, cut to [MAX] characters; empty when the title says nothing. */
        fun nameOf(title: String?): String = Lines.scrub(title, MAX)
    }
}
