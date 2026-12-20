package tomoe;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ComplexTableTest {
    private static final String OUTER = "\\itap1\\trowd\\cellx80 ";
    private static final String CHILD = "\\itap2\\trowd\\cellx40\\cellx80 ";
    private static final String HR = "\\itap1\\trowd\\clmgf\\cellx40\\clmrg\\cellx80 ";
    private static final String C = "\ufdd1", R = "\ufdd2\n";
    private static String address(String coords) {
        return "\ufdd0\ufdd0" + coords + "\ufdd2";
    }
    private static String read(String body) throws Exception {
        return TextExtractor.rtf(("{\\rtf1\\ansi " + body + "}").getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void childRowsStayAtTheirPositionAndSiblingsHaveSeparateCoordinates() throws Exception {
        String parent = address("1:1,1");
        String prefix = "1:1,1/";
        String body = "Before\\par " + OUTER + "left " + CHILD + "one\\nestcell\\nestcell\\nestrow " + CHILD
                + "\\nestcell two\\par three\\nestcell\\nestrow center " + CHILD
                + "next\\nestcell\\nestcell\\nestrow right\\cell\\row After";
        assertEquals("Before\n" + parent + "left " + address(prefix + "1:1,1") + "one" + C
                        + address(prefix + "1:1,2") + C + R + address(prefix + "1:2,1") + C
                        + address(prefix + "1:2,2") + "two\n" + address(prefix + "1:2,2") + "three" + C + R
                        + parent + "center " + address(prefix + "2:1,1") + "next" + C + address(prefix + "2:1,2")
                        + C + R + parent + "right" + C + R + "After",
                read(body));
    }

    @Test
    void trailingPropertiesAndCompatibilityCopyProduceOneBody() throws Exception {
        String early = OUTER + CHILD + "one\\nestcell two\\nestcell\\nestrow\\cell\\row";
        String late = OUTER + "\\pard\\intbl\\itap2 one\\nestcell two\\nestcell"
                + "{\\*\\nesttableprops\\trowd\\cellx40\\cellx80\\nestrow}"
                + "{\\nonesttables duplicate\\par}\\cell\\row";
        assertEquals(read(early), read(late));
        assertEquals(2, TextContent.of(read(late)).words());
    }

    @Test
    void rectangularMergeHasOneAnchorAndThreeExplicitCoveredSlots() throws Exception {
        String row1 = "\\itap1\\trowd\\clmgf\\clvmgf\\cellx40\\clmrg\\cellx80 ";
        String row2 = "\\itap1\\trowd\\clmgf\\clvmrg\\cellx40\\clmrg\\cellx80 ";
        String text = read(row1 + "Anchor\\cell\\cell\\row " + row2 + "\\cell\\cell\\row");
        assertEquals(address("1:1,1@2,2") + "Anchor" + C + address("1:1,2>1,1") + C + R + address("1:2,1>1,1") + C
                        + address("1:2,2>1,1") + C + R,
                text);
        assertEquals(1, TextContent.of(text).words());
        assertTrue(TextContent.blankBody(text.replace("Anchor", "")));
    }

    @Test
    void childInMergedCellPreservesFontAndDiffersFromAnUnmergedPlacement() throws Exception {
        String font = "{\\fonttbl{\\f0\\fcharset0 West;}{\\f1\\fcharset128 East;}}";
        String child = CHILD + "\\f1 \\'82\\'a0\\nestcell\\nestcell\\nestrow";
        String merged = read(font + HR + child + "\\cell\\cell\\row");
        String unmerged = read(font + "\\itap1\\trowd\\cellx40\\cellx80 \\cell" + child + "\\cell\\row");
        assertTrue(merged.contains(address("1:1,1@1,2/1:1,1") + "あ"));
        assertTrue(unmerged.contains(address("1:1,2/1:1,1") + "あ"));
        assertNotEquals(TextContent.of(merged).normalized(), TextContent.of(unmerged).normalized());
        assertEquals(merged, read(font + HR + child + "\\cell\\cell\\row"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"\\trowd\\clmrg\\cellx40\\cell\\row",
                    "\\trowd\\clmgf\\cellx40\\clmrg\\cellx80 A\\cell stray\\cell\\row",
                    "\\trowd\\clvmrg\\cellx40\\cell\\row",
                    "\\trowd\\clvmgf\\cellx40 A\\cell\\row\\trowd\\clvmrg\\cellx60\\cell\\row",
                    "\\trowd\\clvmgf\\cellx40 A\\cell\\row", "\\trowd\\cellx80\\itap2\\trowd\\cellx40 x\\nestcell",
                    "\\trowd\\cellx80\\itap17\\trowd\\cellx40 x\\nestcell\\nestrow\\cell\\row",
                    "\\trowd\\cellx80\\itap2 x\\nestcell{\\*\\nesttableprops\\trowd\\cellx40}\\cell\\row"})
    void uncertainOwnershipRemainsAGap(String body) {
        assertThrows(ScanFailure.class, () -> read(body));
    }
}
