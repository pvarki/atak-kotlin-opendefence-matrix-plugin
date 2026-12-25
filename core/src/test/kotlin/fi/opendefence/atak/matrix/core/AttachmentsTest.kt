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

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun head(
        prefix: ByteArray,
        at: Int = 0,
    ) = ByteArray(Attachments.HEAD).also { prefix.copyInto(it, at) }

    private val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xE0)
    private val png = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val nothing = ByteArray(Attachments.HEAD)

    @Test
    fun readsSixteenBytes() = assertEquals(16, Attachments.HEAD)

    @Test
    fun knowsPhotoTypes() {
        for (type in listOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif")) {
            assertTrue(Attachments.photo(type, nothing), type)
        }
    }

    @Test
    fun readsTheTypeInAnyCaseAndWithoutItsParameters() {
        assertTrue(Attachments.photo("IMAGE/JPEG", nothing))
        assertTrue(Attachments.photo("image/png; charset=binary", nothing))
        assertTrue(Attachments.photo("  Image/WebP ;x=y", nothing))
    }

    @Test
    fun refusesGifAndTiffByType() {
        assertFalse(Attachments.photo("image/gif", nothing))
        assertFalse(Attachments.photo("image/tiff", nothing))
        assertFalse(Attachments.photo("image/svg+xml", nothing))
        assertFalse(Attachments.photo("application/pdf", nothing))
        assertFalse(Attachments.photo("", nothing))
    }

    @Test
    fun knowsAJpegByItsFirstBytes() = assertTrue(Attachments.photo("application/octet-stream", head(jpeg)))

    @Test
    fun knowsAPngByItsFirstBytes() = assertTrue(Attachments.photo("", head(png)))

    @Test
    fun knowsAWebpByItsFirstBytes() =
        assertTrue(
            Attachments.photo(
                "",
                head("RIFF".encodeToByteArray()).also {
                    "WEBP".encodeToByteArray().copyInto(it, 8)
                },
            ),
        )

    @Test
    fun aRiffThatIsNotWebpIsNotAPhoto() =
        assertFalse(
            Attachments.photo(
                "",
                head("RIFF".encodeToByteArray()).also {
                    "WAVE".encodeToByteArray().copyInto(it, 8)
                },
            ),
        )

    @Test
    fun knowsEveryHeifBrandByItsFirstBytes() {
        for (brand in listOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1", "avif", "avis")) {
            val file = head("ftyp".encodeToByteArray(), 4).also { brand.encodeToByteArray().copyInto(it, 8) }
            assertTrue(Attachments.photo("", file), brand)
        }
    }

    @Test
    fun otherBmffFilesAreNotPhotos() {
        val mp4 = head("ftyp".encodeToByteArray(), 4).also { "isom".encodeToByteArray().copyInto(it, 8) }
        assertFalse(Attachments.photo("", mp4))
    }

    @Test
    fun theBytesDecideWhenTheTypeIsWrong() {
        assertTrue(Attachments.photo("image/gif", head(jpeg)))
        assertTrue(Attachments.photo("application/octet-stream", head(png)))
    }

    @Test
    fun aGifOrTiffByItsFirstBytesIsNotAPhoto() {
        assertFalse(Attachments.photo("", head("GIF89a".encodeToByteArray())))
        assertFalse(Attachments.photo("", head(bytes(0x49, 0x49, 0x2A, 0x00))))
        assertFalse(Attachments.photo("", head(bytes(0x4D, 0x4D, 0x00, 0x2A))))
    }

    @Test
    fun shortInputIsNotAPhotoByItsBytes() {
        assertFalse(Attachments.photo("", ByteArray(0)))
        assertFalse(Attachments.photo("", bytes(0xFF, 0xD8)))
        assertFalse(Attachments.photo("", png.copyOf(7)))
        assertFalse(Attachments.photo("", "RIFF....WEB".encodeToByteArray()))
        assertFalse(Attachments.photo("", "....ftypheic".encodeToByteArray().copyOf(11)))
    }

    @Test
    fun aShortInputStillGoesByItsType() = assertTrue(Attachments.photo("image/jpeg", ByteArray(0)))

    @Test
    fun aMagicRightAtTheEndOfTheHeadCounts() {
        assertTrue(Attachments.photo("", "RIFF....WEBP".encodeToByteArray()))
        assertTrue(Attachments.photo("", "....ftypheic".encodeToByteArray()))
    }

    @Test
    fun knowsVideoTypes() {
        assertTrue(Attachments.video("video/mp4", nothing))
        assertTrue(Attachments.video("Video/QuickTime", nothing))
        assertTrue(Attachments.video(" video/webm", nothing))
    }

    @Test
    fun otherTypesAreNotVideo() {
        assertFalse(Attachments.video("", nothing))
        assertFalse(Attachments.video("image/jpeg", nothing))
        assertFalse(Attachments.video("application/video", nothing))
        assertFalse(Attachments.video("videos/x", nothing))
        assertFalse(Attachments.video("", ByteArray(0)))
    }

    @Test
    fun knowsAnIsoMediaVideoByItsFirstBytes() {
        for (brand in listOf("isom", "mp42", "qt  ", "3gp4", "M4V ", "avc1")) {
            assertTrue(Attachments.video("application/octet-stream", head("....ftyp$brand".encodeToByteArray())), brand)
        }
    }

    @Test
    fun aPhotoBrandIsNotVideo() {
        for (brand in listOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1", "avif", "avis")) {
            assertFalse(Attachments.video("", head("....ftyp$brand".encodeToByteArray())), brand)
        }
    }

    @Test
    fun audioIsNotVideo() {
        for (brand in listOf("M4A ", "M4B ", "M4P ")) {
            assertFalse(Attachments.video("application/octet-stream", head("....ftyp$brand".encodeToByteArray())), brand)
        }
        assertFalse(Attachments.video("audio/mp4", head("....ftypisom".encodeToByteArray())))
        assertFalse(Attachments.video("Audio/x-matroska", bytes(0x1A, 0x45, 0xDF, 0xA3)))
    }

    @Test
    fun anIsoMediaFileWithoutABrandInTheHeadIsVideo() = assertTrue(Attachments.video("", "....ftyp".encodeToByteArray()))

    @Test
    fun anIsoMediaMarkAnywhereButAtFourIsNotVideo() {
        assertFalse(Attachments.video("", head("...ftypmp42".encodeToByteArray())))
        assertFalse(Attachments.video("", head(".....ftypmp42".encodeToByteArray())))
    }

    @Test
    fun knowsMatroskaAndWebmByTheirFirstBytes() {
        assertTrue(Attachments.video("application/octet-stream", head(bytes(0x1A, 0x45, 0xDF, 0xA3))))
        assertTrue(Attachments.video("", bytes(0x1A, 0x45, 0xDF, 0xA3)))
    }

    @Test
    fun aMatroskaMarkNeedsAllFourBytesAtTheStart() {
        assertFalse(Attachments.video("", bytes(0x1A, 0x45, 0xDF)))
        assertFalse(Attachments.video("", head(bytes(0x1A, 0x45, 0xDF, 0xA3), at = 1)))
        assertFalse(Attachments.video("", head(bytes(0x1A, 0x45, 0xDF, 0xA2))))
    }

    @Test
    fun photosAndOtherFilesAreNotVideoByTheirBytes() {
        assertFalse(Attachments.video("", head(jpeg)))
        assertFalse(Attachments.video("", head(png)))
        assertFalse(Attachments.video("", head("RIFF....WEBP".encodeToByteArray())))
        assertFalse(Attachments.video("", head("%PDF-1.7".encodeToByteArray())))
    }

    @Test
    fun theVideoTypeWinsWhateverTheBytes() = assertTrue(Attachments.video("video/mp4", head(jpeg)))

    @Test
    fun capsAnItemsPhotosAtTen() = assertEquals(10, Attachments.MAX_ITEM_PHOTOS)

    @Test
    fun readsAPhotoNameByItsExtension() {
        for (ext in listOf("jpg", "jpeg", "png", "webp", "heic", "heif", "avif")) {
            assertTrue(Attachments.photoName("IMG_0001.$ext"), ext)
        }
    }

    @Test
    fun readsTheExtensionInAnyCase() {
        assertTrue(Attachments.photoName("IMG_0001.JPG"))
        assertTrue(Attachments.photoName("shot.HeIc"))
    }

    @Test
    fun readsOnlyTheLastExtension() {
        assertTrue(Attachments.photoName("a.b.png"))
        assertFalse(Attachments.photoName("shot.jpg.exe"))
    }

    @Test
    fun otherFilesAreNotPhotoNames() {
        for (name in listOf("plan.pdf", "map.tif", "map.tiff", "loop.gif", "clip.mp4", "notes.txt", "jpg", "photo", "photo.", "")) {
            assertFalse(Attachments.photoName(name), name)
        }
    }

    @Test
    fun aNameThatIsOnlyAnExtensionIsNotAPhotoName() = assertFalse(Attachments.photoName(".jpg"))
}
