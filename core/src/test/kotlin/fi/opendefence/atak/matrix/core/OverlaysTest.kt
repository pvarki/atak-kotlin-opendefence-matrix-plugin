package fi.opendefence.atak.matrix.core

import fi.opendefence.atak.matrix.core.Overlays.Refusal
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OverlaysTest {
    private val kml =
        """<?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
        <Style id="s"><IconStyle><Icon><href>files/pin.png</href></Icon></IconStyle></Style>
        <Placemark><name>OP North</name><styleUrl>#s</styleUrl><Point><coordinates>24.9,60.1</coordinates></Point></Placemark>
        <Placemark><name>OP South</name><Point><coordinates>24.9,60.0</coordinates></Point></Placemark>
        </Document></kml>"""

    private val gpx =
        """<?xml version="1.0"?><gpx version="1.1" creator="x"><metadata><link href="https://example.org"/></metadata>
        <wpt lat="60.1" lon="24.9"><name>RV</name></wpt><trk><name>Patrol</name></trk></gpx>"""

    private fun refusal(
        name: String,
        text: String,
    ) = Overlays.check(name, text.toByteArray()).refusal

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            entries.forEach { (n, c) ->
                z.putNextEntry(ZipEntry(n))
                z.write(c.toByteArray())
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun takesKmlAndGpxAndCountsTheirItems() {
        val k = Overlays.check("routes.KML", kml.toByteArray())
        assertNull(k.refusal)
        assertEquals(Overlays.Kind.KML, k.kind)
        assertEquals(2, k.items)
        val g = Overlays.check("patrol.gpx", gpx.toByteArray())
        assertNull(g.refusal)
        assertEquals(2, g.items)
    }

    @Test
    fun refusesWhatIsNotAnOverlay() {
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("package.zip", kml))
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("x.kml", "<html><body/></html>"))
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("x.gpx", kml))
        assertEquals(Refusal.NOT_AN_OVERLAY, Overlays.check("x.kml", byteArrayOf(0xC3.toByte(), 0x28)).refusal)
    }

    @Test
    fun refusesDeclarations() {
        val xxe = """<?xml version="1.0"?><!DOCTYPE kml [<!ENTITY x SYSTEM "file:///etc/hosts">]><kml>&x;</kml>"""
        assertEquals(Refusal.DECLARATIONS, refusal("x.kml", xxe))
        assertEquals(Refusal.DECLARATIONS, refusal("x.gpx", "<!doctype gpx><gpx/>"))
    }

    @Test
    fun refusesAnythingAtakWouldFetch() {
        val wrap = { inner: String -> "<kml><Document>$inner</Document></kml>" }
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<NetworkLink><Link><href>https://evil/x.kml</href></Link></NetworkLink>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<kml:NetworkLinkControl/>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<GroundOverlay><Icon><href>http://evil/a.png</href></Icon></GroundOverlay>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<Placemark><styleUrl>https://evil/s.kml#a</styleUrl></Placemark>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<Icon><href>/sdcard/atak/x.png</href></Icon>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<Icon><href>../../x.png</href></Icon>")))
        assertEquals(Refusal.FETCHES, refusal("x.kml", wrap("<SchemaData schemaUrl=\"http://evil/s\"/>")))
    }

    @Test
    fun takesAKmzAndRepacksIt() {
        val c = Overlays.check("area.kmz", zip("doc.kml" to kml, "files/pin.png" to "png"))
        assertNull(c.refusal)
        assertEquals(2, c.items)
        val names = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(c.bytes)).use { z -> while (true) names += (z.nextEntry ?: break).name }
        assertEquals(listOf("doc.kml", "files/pin.png"), names)
    }

    @Test
    fun refusesKmzEntriesThatAreNotKmlOrImages() {
        assertEquals(Refusal.BAD_ENTRY, Overlays.check("a.kmz", zip("doc.kml" to kml, "prefs/atak.pref" to "x")).refusal)
        assertEquals(Refusal.BAD_ENTRY, Overlays.check("a.kmz", zip("doc.kml" to kml, "app.apk" to "x")).refusal)
        assertEquals(Refusal.BAD_ENTRY, Overlays.check("a.kmz", zip("../doc.kml" to kml)).refusal)
        // Two entries of one name, which a writer refuses to make: patched in, same length, so offsets hold.
        val twice = String(zip("doc.kml" to kml, "doX.kml" to kml), Charsets.ISO_8859_1).replace("doX.kml", "doc.kml")
        assertEquals(Refusal.BAD_ENTRY, Overlays.check("a.kmz", twice.toByteArray(Charsets.ISO_8859_1)).refusal)
        assertEquals(Refusal.NO_KML, Overlays.check("a.kmz", zip("pin.png" to "png")).refusal)
        assertEquals(Refusal.FETCHES, Overlays.check("a.kmz", zip("doc.kml" to "<kml><NetworkLink/></kml>")).refusal)
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("a.kmz", "not a zip"))
    }

    @Test
    fun capsSizes() {
        assertEquals(Refusal.TOO_LARGE, Overlays.check("x.kml", ByteArray(Overlays.MAX_BYTES + 1)).refusal)
        val bomb = zip("doc.kml" to "<kml>" + " ".repeat(Overlays.MAX_UNPACKED) + "</kml>")
        assertEquals(Refusal.TOO_LARGE, Overlays.check("bomb.kmz", bomb).refusal)
        val many = zip(*Array(Overlays.MAX_ENTRIES + 1) { "p$it.png" to "x" })
        assertEquals(Refusal.TOO_LARGE, Overlays.check("many.kmz", many).refusal)
    }

    @Test
    fun aLongPrologIsRefusedWithoutAnError() {
        val body = "<kml><Placemark/></kml>"
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("x.kml", "<??>".repeat(2000) + body))
        assertEquals(Refusal.NOT_AN_OVERLAY, refusal("x.kml", "<!---->".repeat(25_000) + body))
    }

    @Test
    fun aDeclarationAndCommentsBeforeTheRootStillPass() {
        val checked = Overlays.check("x.kml", "<?xml version=\"1.0\"?>\n<!-- one -->\n<!-- two -->\n<kml><Placemark/></kml>".toByteArray())
        assertNull(checked.refusal)
        assertEquals(1, checked.items)
    }
}
