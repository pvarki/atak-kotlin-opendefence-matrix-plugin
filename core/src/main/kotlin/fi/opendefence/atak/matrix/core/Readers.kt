package fi.opendefence.atak.matrix.core

/**
 * Who has read a message, for Message info (docs/features.md, Read receipts). A reader's receipt sits only on the newest
 * event they read, and sending a message reads all before it, so whoever has a receipt on a later message, or sent one,
 * read this one too.
 */
object Readers {
    /** A message after the one asked about, oldest first: its [sender], its [time], and its receipts, reader to time. */
    data class Later(
        val sender: String,
        val time: Long,
        val receipts: Map<String, Long>,
    )

    /**
     * The readers of a message from [sender] with the [receipts] on it, given the messages [later] than it, oldest
     * first: each reader once, with the earliest time that shows it, newest first; never [sender].
     */
    fun of(
        sender: String,
        receipts: Map<String, Long>,
        later: List<Later>,
    ): List<Pair<String, Long>> {
        val read = LinkedHashMap(receipts)
        for (message in later) {
            message.receipts.forEach { (reader, time) -> read.putIfAbsent(reader, time) }
            if (message.sender.isNotEmpty()) read.putIfAbsent(message.sender, message.time)
        }
        return read.filterKeys { it != sender }.toList().sortedByDescending { it.second }
    }
}
