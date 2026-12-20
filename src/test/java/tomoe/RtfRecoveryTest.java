package tomoe;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class RtfRecoveryTest {
    // Western, Japanese and an intentionally unknown charset in a flat Cocoa-style font table.
    private static final String FONTS = "{\\fonttbl\\f0\\fnil\\fcharset0 Western;"
            + "\\f1\\fnil\\fcharset128 Font name;\\f2\\fnil\\fcharset250 Unused;}";
    private static final String ROW = "\\trowd\\cellx100\\cellx200\\cellx300 ";
    private static final String START = "\ufdd0", CELL = "\ufdd1", END = "\ufdd2\n";

    private static String read(String body) throws ScanFailure {
        return TextExtractor.rtf(("{\\rtf1\\ansi\\deff0" + body + "}").getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void decodesActiveFontBytesAndRestoresTheParentFont() throws Exception {
        // 0x82 0xA0 spells Hiragana A in Windows-31J. 0x93/0x94 are Western smart quotes.
        assertEquals("“あ” Café", read(FONTS + "\\f0 \\'93{\\f1 \\'82\\'a0}\\'94 Caf\\'e9"));
        assertEquals("Ё", read("{\\fonttbl{\\f0\\cpg1251 Western name;}}\\f0 \\'a8"));
        assertEquals("“", read(FONTS + "\\f1\\plain \\'93"));
    }

    @ParameterizedTest
    @CsvSource({"77, 8e, é", "134, d6d0, 中", "136, a4a4, 中", "178, c8, ب", "204, c6, Ж"})
    void usesTheDeclaredCharsetForActiveBytes(int charset, String hex, String expected) throws Exception {
        StringBuilder bytes = new StringBuilder();
        for (int i = 0; i < hex.length(); i += 2) bytes.append("\\'").append(hex, i, i + 2);
        assertEquals(expected, read("{\\fonttbl{\\f0\\fcharset" + charset + " Font;}}" + bytes));
    }

    @Test
    void unicodeFallbackIsSkippedExactlyOnceAndMetadataStaysOutOfBody() throws Exception {
        String body = FONTS + "{\\info{\\title Hidden title}}{\\f2\\uc2\\u12354\\'82\\'a0}"
                + "{\\v Hidden}{\\deleted Also hidden}\\f0\\uc1\\u937?\\u233\\~!{\\uc0\\u955}X";
        assertEquals("あΩé!λX", read(body));
        assertEquals("Visible", read("{\\fonttbl{\\f0\\fcharset250{\\*\\falt AlternateName}FontName;}}"
                + "\\f0\\uc0\\u86\\u105\\u115\\u105\\u98\\u108\\u101"));
        assertEquals("A", read("{\\fonttbl{\\f0{\\*\\falt Alternate name}\\fcharset0 Name;}}A"));
    }

    @Test
    void flatTablesKeepEmptyCellsRowsInternalParagraphsAndSurroundingProse() throws Exception {
        String body = FONTS + "Before\\par " + ROW + "\\intbl\\f1 \\'82\\'a0\\par X\\cell\\cell\\f0 End\\cell\\row "
                + ROW + "\\cell\\cell\\cell\\row\\pard After";
        String expected = "Before\n" + START + "あ\nX" + CELL + CELL + "End" + CELL + END
                + START + CELL + CELL + CELL + END + "After";
        assertEquals(expected, read(body));
        assertEquals(expected, read(body));
        assertTrue(TextContent.blankBody(TextContent.of(read(ROW + "\\cell\\cell\\cell\\row")).normalized()));
    }

    @Test
    void columnAssignmentsSurviveNormalization() throws Exception {
        String left = read(ROW + "First\\cell\\cell Last\\cell\\row");
        String middle = read(ROW + "\\cell First\\cell Last\\cell\\row");
        assertNotEquals(TextContent.of(left).normalized(), TextContent.of(middle).normalized());
        assertNotEquals(TextContent.of(left).normalized(), TextContent.of("First\t\tLast\n").normalized());
        assertThrows(ScanFailure.class, () -> read("\\u-560?"));
        assertThrows(ScanFailure.class, () -> read(FONTS + "\\u-559?"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\\f2 a", "\\f9 missing", "\\f1 \\'82", "\\uc-1\\u233?",
            "\\trowd\\cellx100 x\\row", "\\trowd\\cellx100 x\\cell", "\\cell\\row",
            "\\trowd\\cellx100 x\\cell stray\\row", "\\trowd\\cellx100\\cellx20\\cell\\cell\\row",
            "\\itap2\\nestrow", "\\trowd\\clmgf\\cellx100\\cell\\row",
            "\\trowd\\rtlrow\\cellx100\\cell\\row", "\\trowd\\cellx100 x\\cell\\par\\row",
            "\\trowd\\cellx100 x\\cell\\~\\row", "\\'00", "{\\*\\unknown private}", "{\\*\\f0 private}", "{\\v hidden"})
    void flagsUnsupportedOrMalformedRunsWithoutReturningPartialText(String body) {
        assertThrows(ScanFailure.class, () -> read(FONTS + body));
    }
}
