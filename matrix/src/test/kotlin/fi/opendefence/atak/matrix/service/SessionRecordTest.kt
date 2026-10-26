package fi.opendefence.atak.matrix.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SessionRecordTest {
    private val full =
        SessionRecord(
            serverName = "alpha.deployment.example",
            extraCa = "-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----\n",
            storeDir = "store-1",
            accessToken = "mat_a=b:c#d!e\\f",
            refreshToken = "mar_x",
            userId = "@eagle:alpha.deployment.example",
            deviceId = "wPPh3SWJws",
            homeserverUrl = "https://synapse.alpha.deployment.example/",
            oauthData = """{"client_id":"01K","issuer":"https://mas.example/"}""",
            slidingSync = "NATIVE",
        )

    @Test
    fun roundTripsEveryField() = assertEquals(full, SessionRecord.decode(full.encode()))

    @Test
    fun roundTripsWithoutOptionalFields() {
        val bare = full.copy(extraCa = null, refreshToken = null, oauthData = null)
        assertEquals(bare, SessionRecord.decode(bare.encode()))
    }

    @Test
    fun aMissingRequiredFieldIsRefused() {
        assertFailsWith<IllegalArgumentException> { SessionRecord.decode("userId=@a:b\n".toByteArray()) }
    }
}
