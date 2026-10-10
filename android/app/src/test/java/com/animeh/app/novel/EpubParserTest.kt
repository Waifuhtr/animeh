package com.animeh.app.novel

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small EPUB is built in memory with the shape real books have: an OPF in
 * a subfolder, a nav document, one chapter split over two files, a picture
 * referenced with `../`, and a copyright page.
 */
class EpubParserTest {

    private fun epub(files: Map<String, String>, binary: Map<String, ByteArray> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            (files.mapValues { it.value.toByteArray() } + binary).forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val container = """<?xml version="1.0"?><container><rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>"""

    private val opf = """<?xml version="1.0"?>
        <package xmlns:dc="http://purl.org/dc/elements/1.1/">
          <metadata><dc:title>Deneme &amp; Roman</dc:title><dc:creator>Yazar Adı</dc:creator></metadata>
          <manifest>
            <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            <item id="c0" href="text/copy.xhtml" media-type="application/xhtml+xml"/>
            <item id="c1" href="text/ch1.xhtml" media-type="application/xhtml+xml"/>
            <item id="c1b" href="text/ch1b.xhtml" media-type="application/xhtml+xml"/>
            <item id="c2" href="text/ch2.xhtml" media-type="application/xhtml+xml"/>
            <item id="img" href="images/map%201.png" media-type="image/png"/>
          </manifest>
          <spine><itemref idref="c0"/><itemref idref="c1"/><itemref idref="c1b"/><itemref idref="c2"/></spine>
        </package>"""

    private val nav = """<html><body><nav epub:type="toc"><ol>
        <li><a href="text/ch1.xhtml">Birinci Bölüm</a></li>
        <li><a href="text/ch2.xhtml#start">İkinci <b>Bölüm</b></a></li>
        </ol></nav></body></html>"""

    @Test
    fun `chapters follow the table of contents and keep their pictures`() {
        val bytes = epub(
            mapOf(
                "META-INF/container.xml" to container,
                "OEBPS/content.opf" to opf,
                "OEBPS/nav.xhtml" to nav,
                "OEBPS/text/copy.xhtml" to "<html><body><p>Telif hakkı.</p></body></html>",
                "OEBPS/text/ch1.xhtml" to """<html><head><title>x</title><style>p{}</style></head><body>
                    <h1>Birinci Bölüm</h1>
                    <p>Bir <b>kalın</b> ve <i>eğik</i> cümle&nbsp;&mdash; burada.</p>
                    <p><img src="../images/map%201.png" alt="Harita"/></p>
                    </body></html>""",
                "OEBPS/text/ch1b.xhtml" to "<html><body><p>Bölümün devamı.</p><hr/><p>Yeni sahne.</p></body></html>",
                "OEBPS/text/ch2.xhtml" to "<html><body><h2>İkinci</h2><blockquote><p>Alıntı.</p></blockquote><p>Satır<br/>kırılır.</p></body></html>",
            ),
            mapOf("OEBPS/images/map 1.png" to byteArrayOf(1, 2, 3)),
        )

        val book = EpubParser.parse(ByteArrayInputStream(bytes))

        assertEquals("Deneme & Roman", book.title)
        assertEquals("Yazar Adı", book.author)

        // The copyright page stays a chapter of its own (the preview offers
        // to drop it); chapter one spans two files; chapter two is the last.
        assertEquals(3, book.chapters.size)
        assertTrue(book.chapters[0].looksLikeFrontMatter)

        val first = book.chapters[1]
        assertEquals("Birinci Bölüm", first.title)
        assertTrue(first.body.contains("# Birinci Bölüm"))
        assertTrue(first.body.contains("Bir **kalın** ve *eğik* cümle — burada."))
        assertTrue(first.body.contains("![Harita](file:g001.png)"))
        assertTrue(first.body.contains("Bölümün devamı.\n\n***\n\nYeni sahne."))
        assertArrayEquals(byteArrayOf(1, 2, 3), first.images["g001.png"])

        val second = book.chapters[2]
        assertEquals("İkinci Bölüm", second.title)
        assertTrue(second.body.contains("> Alıntı."))
        assertTrue(second.body.contains("Satır\nkırılır."))
        assertTrue(second.images.isEmpty())
    }

    @Test
    fun `a non-epub is refused with a reason`() {
        val bytes = epub(mapOf("hello.txt" to "merhaba"))
        val error = runCatching { EpubParser.parse(ByteArrayInputStream(bytes)) }.exceptionOrNull()
        assertTrue(error is EpubParser.EpubException)
    }

    @Test
    fun `relative paths resolve`() {
        assertEquals("OEBPS/images/a b.png", EpubParser.resolve("OEBPS/text", "../images/a%20b.png"))
        assertEquals("x.html", EpubParser.resolve("", "./x.html"))
    }

    @Test
    fun `plain text splits on chapter lines`() {
        val chapters = TextImporter.split("Bölüm 1\nİlk bölümün metni.\n\nBÖLÜM 2: Dönüş\nİkinci bölümün metni.")

        assertEquals(listOf("Bölüm 1", "BÖLÜM 2: Dönüş"), chapters.map { it.title })
        assertEquals("İlk bölümün metni.", chapters[0].body)
    }

    @Test
    fun `plain text without chapter lines is one chapter`() {
        val chapters = TextImporter.split("Sadece bir paragraf.\n\nVe bir tane daha.")
        assertEquals(1, chapters.size)
    }

    @Test
    fun `turkish windows text is decoded`() {
        val bytes = "Şeyma ığdır".toByteArray(charset("windows-1254"))
        assertEquals("Şeyma ığdır", TextImporter.decode(bytes))
    }
}
