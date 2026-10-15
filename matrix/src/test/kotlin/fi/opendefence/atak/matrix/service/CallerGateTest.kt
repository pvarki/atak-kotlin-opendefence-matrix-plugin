package fi.opendefence.atak.matrix.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallerGateTest {
    @Test
    fun atakSignedByAPinIsAdmitted() = assertTrue(CallerGate.permits(listOf(CallerGate.ATAK)) { true })

    @Test
    fun atakWithAnotherSignerIsRefused() = assertFalse(CallerGate.permits(listOf(CallerGate.ATAK)) { false })

    @Test
    fun anotherAppIsRefused() = assertFalse(CallerGate.permits(listOf("com.example.evil")) { true })

    @Test
    fun aSharedUserIdIsRefused() = assertFalse(CallerGate.permits(listOf(CallerGate.ATAK, "com.example.evil")) { true })

    @Test
    fun noPackageIsRefused() = assertFalse(CallerGate.permits(emptyList()) { true })

    @Test
    fun pinsParseWithOrWithoutColons() {
        val pins =
            CallerGate.pins(
                "CC:B0:99:4D:EF:1E:51:28:77:A0:2B:F8:4E:F1:09:9E:BA:E3:D1:56:DD:78:E6:38:B7:7F:5C:31:C9:AC:72:34, " + "00".repeat(32),
            )
        assertEquals(2, pins.size)
        assertEquals(0xCC.toByte(), pins[0][0])
        assertEquals(0x34.toByte(), pins[0][31])
    }

    @Test
    fun noPinsMeansNone() = assertEquals(0, CallerGate.pins(" ").size)

    @Test
    fun aBadPinFailsTheBuildConfig() {
        assertFailsWith<IllegalArgumentException> { CallerGate.pins("CC:B0") }
    }
}
