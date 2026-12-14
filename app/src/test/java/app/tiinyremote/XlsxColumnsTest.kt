package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Excel (5.8.41): each value under its own column, also when cells in between are empty (and so not in the file). */
class XlsxColumnsTest {
    private fun book(sheet: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            z.write("<sst><si><t>Name</t></si><si><t>Price</t></si><si><t>Tea</t></si></sst>".toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            z.write(sheet.toByteArray())
            z.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun aGapKeepsItsColumn() {
        val xml = "<worksheet><sheetData>" +
            "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\"><v>2020</v></c><c r=\"C1\" t=\"s\"><v>1</v></c></row>" +
            "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>2</v></c><c r=\"C2\"><v>4.5</v></c></row>" +
            "<row r=\"3\"><c r=\"C3\"><v>7</v></c></row>" +
            "</sheetData></worksheet>"
        assertEquals("Sheet 1:\nName\t2020\tPrice\nTea\t\t4.5\n\t\t7", Docs.xlsx(ByteArrayInputStream(book(xml)), "a.xlsx"))
    }

    @Test
    fun cellsWithoutAReferenceFollowOn() {
        val xml = "<worksheet><sheetData><row><c t=\"n\"><v>1</v></c><c t=\"n\"><v>2</v></c></row></sheetData></worksheet>"
        assertEquals("Sheet 1:\n1\t2", Docs.xlsx(ByteArrayInputStream(book(xml)), "a.xlsx"))
    }
}
