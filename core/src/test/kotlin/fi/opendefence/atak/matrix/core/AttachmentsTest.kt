package fi.opendefence.atak.matrix.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttachmentsTest {
    @Test
    fun refusesImpossibleOrHugeImages() {
        assertTrue(Attachments.refused(0, 100))
        assertTrue(Attachments.refused(100, -1))
        assertTrue(Attachments.refused(100_000, 100_000))
        assertFalse(Attachments.refused(4000, 3000))
    }

    @Test
    fun samplesDownToTheEdgeButNotBelow() {
        assertEquals(1, Attachments.sampleSize(1200, 800, 1600))
        assertEquals(2, Attachments.sampleSize(4000, 3000, 1600))
        assertEquals(8, Attachments.sampleSize(3000, 4000, 320))
    }

    @Test
    fun fitsTheLongSide() {
        assertEquals(1600 to 1200, Attachments.fit(4000, 3000, 1600))
        assertEquals(240 to 320, Attachments.fit(3000, 4000, 320))
        assertEquals(800 to 600, Attachments.fit(800, 600, 1600))
        assertEquals(1600 to 1, Attachments.fit(100_000, 10, 1600))
    }

    @Test
    fun makesNamesSafeToSave() {
        assertEquals("passwd", Attachments.safeName("../../etc/passwd"))
        assertEquals("evil.kmz", Attachments.safeName("C:\\Users\\x\\evil.kmz"))
        assertEquals("profile", Attachments.safeName(".profile"))
        assertEquals("file", Attachments.safeName(" .. "))
        assertEquals("gpj.exe", Attachments.safeName("\u202Egpj.exe"))
        assertEquals("ab.txt", Attachments.safeName("a\u0000b?.txt"))
    }

    @Test
    fun keepsTheExtensionOfALongName() {
        val name = Attachments.safeName("x".repeat(300) + ".kmz")
        assertEquals(100, name.length)
        assertTrue(name.endsWith(".kmz"))
        assertEquals(100, Attachments.safeName("y".repeat(300)).length)
    }

    @Test
    fun renamesForTheNewEncoding() {
        assertEquals("IMG_1.jpg", Attachments.withExtension("IMG_1.HEIC", "jpg"))
        assertEquals("photo.png", Attachments.withExtension("photo", "png"))
        assertEquals("image.jpg", Attachments.withExtension("", "jpg"))
    }
}
