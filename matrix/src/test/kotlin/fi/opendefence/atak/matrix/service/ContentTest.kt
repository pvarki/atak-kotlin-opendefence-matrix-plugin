package fi.opendefence.atak.matrix.service

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentTest {
    private val names = mapOf("@hawk:example.org" to "HAWK whole-quail")

    private fun readable(body: String) = runBlocking { readable(body) { names[it] } }

    @Test
    fun showsAMentionByName() =
        assertEquals(
            "@HAWK whole-quail are you at OP North?",
            readable("[@hawk:example.org](https://matrix.to/#/@hawk:example.org) are you at OP North?"),
        )

    @Test
    fun fallsBackToTheLinkText() =
        assertEquals("@raven:example.org, copy", readable("[@raven:example.org](https://matrix.to/#/@raven:example.org), copy"))

    @Test
    fun leavesOtherLinksAlone() {
        val body = "[map](https://example.org/map) and [room](https://matrix.to/#/!room:example.org)"
        assertEquals(body, readable(body))
    }

    @Test
    fun keepsAFailedLookupReadable() =
        assertEquals(
            "@hawk:example.org",
            runBlocking { readable("[@hawk:example.org](https://matrix.to/#/@hawk:example.org)") { error("offline") } },
        )
}
