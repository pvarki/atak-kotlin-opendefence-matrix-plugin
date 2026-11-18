package fi.opendefence.atak.matrix.service

import fi.opendefence.atak.matrix.ipc.SearchHit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.matrix.rustcomponents.sdk.Client
import org.matrix.rustcomponents.sdk.SearchService
import org.matrix.rustcomponents.sdk.SearchServiceResult
import org.matrix.rustcomponents.sdk.SearchServiceResultsListener
import org.matrix.rustcomponents.sdk.SearchServiceResultsUpdate
import org.matrix.rustcomponents.sdk.TaskHandle
import uniffi.matrix_sdk.SearchBackfillStrategy

/**
 * Searching message contents (docs/features.md, Search). The server cannot read encrypted rooms, so the SDK indexes
 * the messages this device decrypts, in a store encrypted with the session's store key. Once signed in, the SDK's
 * background backfill pages the rooms' history into the index, so older messages are found too; it costs data once.
 */
internal object Search {
    private const val MAX_QUERY = 200
    private const val MAX_HITS = 50
    private const val ANSWER_MS = 5_000L

    private var backfill: TaskHandle? = null

    /** Starts indexing the rooms' history in the background for [client], at most once a session. */
    fun start(client: Client) {
        backfill?.cancel()
        backfill = runCatching { client.runSearchBackfill(SearchBackfillStrategy.BACKGROUND) }.getOrNull()
    }

    fun stop() {
        backfill?.cancel()
        backfill = null
    }

    private var owner: Client? = null
    private var service: SearchService? = null
    private var stream: TaskHandle? = null
    private val results = mutableListOf<SearchServiceResult>()

    @Volatile private var changed: CompletableDeferred<Unit>? = null

    /** The index's password: the store key, written out, so the index is as safe at rest as the store. */
    fun password(key: ByteArray): String = key.joinToString("") { "%02x".format(it) }

    fun messages(query: String): List<SearchHit> =
        Matrix.signedIn(emptyList()) { client ->
            val term = query.trim()
            if (term.isEmpty() || term.length > MAX_QUERY) return@signedIn emptyList()
            val search = serviceFor(client)
            val answered = CompletableDeferred<Unit>().also { changed = it }
            search.setQuery(term)
            withTimeoutOrNull(ANSWER_MS) { answered.await() }
            synchronized(results) { results.take(MAX_HITS).mapNotNull(::hit) }
        }

    // One service per signed-in client; a new sign-in gets a new one.
    private suspend fun serviceFor(client: Client): SearchService {
        if (owner === client) service?.let { return it }
        stream?.cancel()
        synchronized(results) { results.clear() }
        val created = client.searchService()
        stream = created.subscribeToResults(updates)
        owner = client
        service = created
        return created
    }

    private val updates =
        object : SearchServiceResultsListener {
            override fun onUpdate(updates: List<SearchServiceResultsUpdate>) {
                synchronized(results) {
                    // An update that does not fit the list would throw on the SDK's thread: start the list again.
                    runCatching { updates.forEach(::apply) }.onFailure { results.clear() }
                }
                changed?.complete(Unit)
            }
        }

    private fun apply(update: SearchServiceResultsUpdate) {
        when (update) {
            is SearchServiceResultsUpdate.Append -> {
                results += update.values
            }

            is SearchServiceResultsUpdate.PushFront -> {
                results.add(0, update.value)
            }

            is SearchServiceResultsUpdate.PushBack -> {
                results += update.value
            }

            is SearchServiceResultsUpdate.Insert -> {
                results.add(update.index.toInt(), update.value)
            }

            is SearchServiceResultsUpdate.Set -> {
                results[update.index.toInt()] = update.value
            }

            is SearchServiceResultsUpdate.Remove -> {
                results.removeAt(update.index.toInt())
            }

            is SearchServiceResultsUpdate.Truncate -> {
                results.subList(update.length.toInt(), results.size).clear()
            }

            is SearchServiceResultsUpdate.Reset -> {
                results.clear()
                results += update.values
            }

            else -> {
                results.clear()
            } // Clear, and any kind a later SDK adds
        }
    }

    private fun hit(result: SearchServiceResult): SearchHit? {
        val message = (result as? SearchServiceResult.Message) ?: return null
        val found = message.result
        return SearchHit().apply {
            roomId = message.roomId
            eventId = found.eventId
            sender = found.sender
            senderName = nameOf(found.senderProfile, found.sender)
            kind = kindOf(found.content)
            body = bodyOf(found.content)
            time = found.timestamp.toLong()
        }
    }
}
