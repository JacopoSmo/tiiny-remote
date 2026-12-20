package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Excel's dates, times and percentages as their cell's format means them (5.8.78). The numbers are those of a real
 * file read on 20 Dec 2026 (Time.xlsm), which came out as 46266 and 0.14583333333333334; the styles are made for the
 * test, with the ids and codes Excel writes.
 */
class XlsxFormatsTest {
    @Test fun aNumberAsItsKindMeansIt() {
        assertEquals("2026-09-01", XlsxFormats.shown("46266", 'd'))
        assertEquals("3:30", XlsxFormats.shown("0.14583333333333334", 't'))
        assertEquals("4:00", XlsxFormats.shown("0.16666666666666666", 't'))
        assertEquals("2:00", XlsxFormats.shown("8.3333333333333329E-2", 't'))
        assertEquals("4:30", XlsxFormats.shown("0.1875", 't'))
        assertEquals("36:00:00", XlsxFormats.shown("1.5", 's'))
        assertEquals("2026-09-01 12:00", XlsxFormats.shown("46266.5", 'b'))
        assertEquals("12.5%", XlsxFormats.shown("0.125", 'p'))
        assertEquals("7%", XlsxFormats.shown("0.07", 'p'))
        // A plain number, and what isn't one, stay as they are.
        assertEquals("0.14583333333333334", XlsxFormats.shown("0.14583333333333334", 'n'))
        assertEquals("n/a", XlsxFormats.shown("n/a", 'd'))
        // A workbook that counts from 1904 (older Mac files).
        assertEquals("2026-09-01", XlsxFormats.shown("44804", 'd', date1904 = true))
    }

    @Test fun theKindOfAFormat() {
        assertEquals('d', XlsxFormats.kindOf(14, null))
        assertEquals('t', XlsxFormats.kindOf(20, null))
        assertEquals('s', XlsxFormats.kindOf(46, null))
        assertEquals('p', XlsxFormats.kindOf(10, null))
        assertEquals('n', XlsxFormats.kindOf(2, null))
        assertEquals('d', XlsxFormats.kindOfCode("dd.mm.yyyy"))
        assertEquals('d', XlsxFormats.kindOfCode("[\$-807]d. mmmm yyyy"))
        assertEquals('t', XlsxFormats.kindOfCode("[h]:mm"))
        assertEquals('s', XlsxFormats.kindOfCode("mm:ss"))
        assertEquals('b', XlsxFormats.kindOfCode("dd.mm.yyyy hh:mm"))
        assertEquals('p', XlsxFormats.kindOfCode("0.0%"))
        assertEquals('n', XlsxFormats.kindOfCode("#,##0.00"))
        assertEquals('n', XlsxFormats.kindOfCode("0.00 \"days\""))
        assertEquals('n', XlsxFormats.kindOfCode("[Red]0.00"))
        assertEquals('n', XlsxFormats.kindOfCode("General"))
    }

    @Test fun aSheetReadWithItsStyles() {
        val styles = "<styleSheet><numFmts count=\"1\"><numFmt numFmtId=\"164\" formatCode=\"[h]:mm\"/></numFmts>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\"/><xf numFmtId=\"14\" applyNumberFormat=\"1\"/><xf numFmtId=\"164\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>"
        val sheet = "<worksheet><sheetData>" +
            "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c><c r=\"C1\" t=\"s\"><v>2</v></c></row>" +
            "<row r=\"2\"><c r=\"A2\" s=\"1\"><v>46266</v></c><c r=\"B2\" t=\"s\"><v>3</v></c><c r=\"C2\" s=\"2\"><v>0.14583333333333334</v></c></row>" +
            "<row r=\"3\"><c r=\"A3\" s=\"1\"><v>46273</v></c><c r=\"B3\" t=\"s\"><v>4</v></c><c r=\"C3\" s=\"2\"><v>8.3333333333333329E-2</v></c></row>" +
            "<row r=\"4\"><c r=\"A4\"><v>42</v></c></row>" +
            "</sheetData></worksheet>"
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            // The sheet before its styles, as a file may hold them: the order in the file mustn't matter.
            for ((n, t) in listOf(
                "xl/worksheets/sheet1.xml" to sheet,
                "xl/sharedStrings.xml" to "<sst><si><t>Date</t></si><si><t>Company</t></si><si><t>Duration</t></si><si><t>Fabentech</t></si><si><t>BD</t></si></sst>",
                "xl/styles.xml" to styles,
                "xl/workbook.xml" to "<workbook><workbookPr/></workbook>",
            )) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
        }
        assertEquals(
            "Sheet 1:\nDate\tCompany\tDuration\n2026-09-01\tFabentech\t3:30\n2026-09-08\tBD\t2:00\n42",
            Docs.xlsx(ByteArrayInputStream(out.toByteArray()), "Time.xlsm"),
        )
    }
}
