package fi.opendefence.atak.matrix.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Received KML, KMZ and GPX files that may become ATAK overlays (docs/features.md, Map overlays; docs/decisions.md
 * B19). Runs in the Matrix process, before ATAK sees a byte: nothing in them may make ATAK fetch anything, declare
 * entities, or carry other kinds of files. A KMZ is repacked from the entries checked, so ATAK reads exactly what
 * passed.
 */
object Overlays {
    const val MAX_BYTES = 10 * 1024 * 1024
    const val MAX_UNPACKED = 20 * 1024 * 1024
    const val MAX_ENTRIES = 100

    // Java's regex engine recurses per repetition, so the prolog is read only from the first 1024 characters.
    private const val PROLOG_MAX = 1024

    enum class Kind { KML, KMZ, GPX }

    enum class Refusal { NOT_AN_OVERLAY, TOO_LARGE, DECLARATIONS, FETCHES, BAD_ENTRY, NO_KML }

    /** A file that passed, as ATAK gets it, with how many places, routes or tracks it holds; or why it did not. */
    data class Checked(
        val kind: Kind?,
        val refusal: Refusal?,
        val items: Int,
        val bytes: ByteArray?,
    )

    private val images = setOf("png", "jpg", "jpeg", "gif")
    private val firstElement = Regex("<\\s*(?:[A-Za-z_][\\w.-]*:)?([A-Za-z_][\\w.-]*)")
    private val prolog = Regex("\\A\\uFEFF?\\s*(?:<\\?[^>]*\\?>\\s*|<!--.*?-->\\s*)*", RegexOption.DOT_MATCHES_ALL)
    private val declarations = Regex("<!\\s*(?:DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE)
    private val networkLink = Regex("<\\s*(?:[\\w.-]+:)?NetworkLink(?:Control)?[\\s>/]")
    private val linkElement = Regex("<\\s*(?:[\\w.-]+:)?(href|styleUrl|targetHref|schemaUrl)\\s*>([^<]*)<")
    private val linkAttribute = Regex("\\b(href|styleUrl|targetHref|schemaUrl)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val placemark = Regex("<\\s*(?:[\\w.-]+:)?Placemark[\\s>/]")
    private val gpxItem = Regex("<\\s*(?:[\\w.-]+:)?(wpt|rte|trk)[\\s>/]")

    fun kindOf(name: String): Kind? =
        when (name.substringAfterLast('.', "").lowercase()) {
            "kml" -> Kind.KML
            "kmz" -> Kind.KMZ
            "gpx" -> Kind.GPX
            else -> null
        }

    fun check(
        name: String,
        bytes: ByteArray,
    ): Checked {
        val kind = kindOf(name) ?: return refused(null, Refusal.NOT_AN_OVERLAY)
        if (bytes.size > MAX_BYTES) return refused(kind, Refusal.TOO_LARGE)
        return when (kind) {
            Kind.KML -> {
                document(bytes, "kml")?.let { refused(kind, it) } ?: Checked(kind, null, count(placemark, bytes), bytes)
            }

            Kind.GPX -> {
                document(bytes, "gpx")?.let { refused(kind, it) } ?: Checked(kind, null, count(gpxItem, bytes), bytes)
            }

            Kind.KMZ -> {
                kmz(bytes)
            }
        }
    }

    // A KML or GPX document: UTF-8, its root as named, no declarations, and for KML nothing ATAK would fetch.
    private fun document(
        bytes: ByteArray,
        root: String,
    ): Refusal? {
        val text = utf8(bytes) ?: return Refusal.NOT_AN_OVERLAY
        val body =
            text.substring(
                prolog
                    .find(text.take(PROLOG_MAX))
                    ?.range
                    ?.last
                    ?.plus(1) ?: 0,
            )
        if (declarations.containsMatchIn(text)) return Refusal.DECLARATIONS
        if (firstElement
                .find(body)
                ?.takeIf { it.range.first == 0 }
                ?.groupValues
                ?.get(1) != root
        ) {
            return Refusal.NOT_AN_OVERLAY
        }
        if (root == "kml" && fetches(text)) return Refusal.FETCHES
        return null
    }

    private fun fetches(kml: String): Boolean =
        networkLink.containsMatchIn(kml) ||
            (linkElement.findAll(kml) + linkAttribute.findAll(kml)).any { !local(it.groupValues[2].trim()) }

    // A link inside the file: a style in it ("#id"), or a relative path within a KMZ.
    private fun local(link: String): Boolean = link.isEmpty() || link.startsWith("#") || safePath(link)

    private fun safePath(path: String): Boolean =
        path.isNotEmpty() && !path.startsWith("/") && ':' !in path && '\\' !in path &&
            path.split('/').none { it == ".." } && path.none { it.isISOControl() }

    private fun kmz(bytes: ByteArray): Checked {
        // A zip starts with a local file header ("PK\u0003\u0004"); anything else has no entries to read.
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte() || bytes[2] != 3.toByte() ||
            bytes[3] != 4.toByte()
        ) {
            return refused(Kind.KMZ, Refusal.NOT_AN_OVERLAY)
        }
        val out = ByteArrayOutputStream()
        var unpacked = 0L
        var entries = 0
        var kmls = 0
        var items = 0
        val seen = HashSet<String>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                ZipOutputStream(out).use { repacked ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (++entries > MAX_ENTRIES) return refused(Kind.KMZ, Refusal.TOO_LARGE)
                        if (entry.isDirectory) continue
                        val name = entry.name
                        val ext = name.substringAfterLast('.', "").lowercase()
                        if (!safePath(name) || !seen.add(name) || (ext != "kml" && ext !in images)) {
                            return refused(Kind.KMZ, Refusal.BAD_ENTRY)
                        }
                        val content = readCapped(zip, MAX_UNPACKED - unpacked) ?: return refused(Kind.KMZ, Refusal.TOO_LARGE)
                        unpacked += content.size
                        if (ext == "kml") {
                            document(content, "kml")?.let { return refused(Kind.KMZ, it) }
                            kmls++
                            items += count(placemark, content)
                        }
                        repacked.putNextEntry(ZipEntry(name))
                        repacked.write(content)
                        repacked.closeEntry()
                    }
                }
            }
        } catch (_: ZipException) {
            return refused(Kind.KMZ, Refusal.NOT_AN_OVERLAY)
        } catch (_: IllegalArgumentException) {
            return refused(Kind.KMZ, Refusal.BAD_ENTRY) // a name that is not valid UTF-8
        }
        if (kmls == 0) return refused(Kind.KMZ, Refusal.NO_KML)
        return Checked(Kind.KMZ, null, items, out.toByteArray())
    }

    private fun readCapped(
        zip: ZipInputStream,
        left: Long,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER)
        var total = 0L
        while (true) {
            val n = zip.read(buffer)
            if (n < 0) return out.toByteArray()
            total += n
            if (total > left) return null
            out.write(buffer, 0, n)
        }
    }

    private fun utf8(bytes: ByteArray): String? {
        val decoder = Charsets.UTF_8.newDecoder()
        return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrNull()
    }

    private fun count(
        pattern: Regex,
        bytes: ByteArray,
    ) = pattern.findAll(String(bytes, Charsets.UTF_8)).count()

    private fun refused(
        kind: Kind?,
        why: Refusal,
    ) = Checked(kind, why, 0, null)

    private const val BUFFER = 8192
}
