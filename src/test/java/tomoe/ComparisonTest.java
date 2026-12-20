package tomoe;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ComparisonTest {
    @TempDir Path temp;

    private Path project(String name, String items) throws Exception {
        Path root = temp.toRealPath().resolve(name + ".scriv");
        Files.createDirectories(root.resolve("Files/Data"));
        Files.writeString(root.resolve("Binder.scrivx"), "<ScrivenerProject Version='2.0'><Binder>"
                + items + "</Binder></ScrivenerProject>");
        return root;
    }

    private static Path file(Path root, String relative, String text) throws Exception {
        Path path = root.resolve("Files/Data").resolve(relative);
        Files.createDirectories(path.getParent());
        return Files.writeString(path, text);
    }

    private static String rtf(String input) throws ScanFailure {
        return TextExtractor.rtf(input.getBytes(StandardCharsets.ISO_8859_1));
    }

    @Test
    void westernRtfUnicodeEscapesLiteralSyntaxAndParagraphs() throws Exception {
        assertEquals("Café “Ω”… {x} \\z\n\nBack.\n",
                rtf("{\\rtf1\\ansi\\ansicpg1252\\uc1 Caf\\'e9 \\'93\\u937?\\'94\\'85 \\{x\\} \\\\z\\par\\par Back.\\par}"));
        assertEquals("“λ”", rtf("{\\rtf1\\ansi \\'93\\u955?\\'94}"));
        assertEquals("First\nSecond", rtf("{\\rtf1\\ansi First\\\nSecond}"));
        assertEquals(" Plain", rtf("{\\rtf1  Plain}"));
        assertEquals("", rtf("{\\rtf1\\ansi{\\fonttbl{\\f0 Helvetica;}}}"));
        assertEquals("Body", rtf("{\\rtf1\\ansi{\\*\\expandedcolortbl;}Body}"));
    }

    @Test
    void comparesCachedHyperlinkTextWithoutReadingItsTarget() throws Exception {
        String link = "{\\field{\\*\\fldinst{HYPERLINK \"https://example.invalid/\\{left\\}\"}}"
                + "{\\fldrslt{\\b visible \\u937?}}}";
        assertEquals("Before visible Ω and visible Ω.", rtf("{\\rtf1\\ansi Before " + link + " and " + link + ".}"));
        assertEquals("List body", rtf("{\\rtf1\\ansi{\\*\\listtable{\\listlevel{\\*\\levelmarker text}}}List body}"));
        assertThrows(ScanFailure.class, () -> rtf("{\\rtf1{\\field{\\*\\fldinst HYPERLINK omitted}}}"));
        assertThrows(ScanFailure.class, () -> rtf("{\\rtf1{\\field{\\*\\fldinst DATE}{\\fldrslt yesterday}}}"));
    }

    @Test
    void retainsInlinePicturePositionsAndExcludesGraphicsOnlyDocuments() throws Exception {
        var root = project("Graphics", "<BinderItem UUID='a'/><BinderItem UUID='b'/>");
        String picture = "{\\*\\shppict{\\pict\\pngblip{\\*\\picprop hidden} 00112233}}";
        file(root, "a/content.rtf", "{\\rtf1\\ansi one" + picture + "two\\par next}");
        file(root, "b/content.rtf", "{\\rtf1\\ansi " + picture + "}");
        var input = Extraction.load("A", root.toString(), null);
        assertEquals("one\ufffctwo\nnext", input.documents().get("A:1").raw());
        assertEquals(3, input.documents().get("A:1").words());
        assertTrue(input.side().files().getFirst().reason().contains("artwork"));
        assertEquals("excluded", input.side().files().getLast().status());
        assertFalse(input.documents().containsKey("A:2"));
        assertThrows(ScanFailure.class, () -> rtf("{\\rtf1{\\*\\shppict{\\pict 0011}unexpected}}"));
        assertThrows(ScanFailure.class, () -> rtf("{\\rtf1{\\*\\shppict{\\pict\\bin2 ab}}}"));
    }

    @Test
    void inventoriesKnownHousekeepingFilesAndExcludesOnlyTheirExpectedLocations() throws Exception {
        var root = project("Styles", "<BinderItem UUID='scene'/>");
        file(root, "docs.checksum", "example bookkeeping");
        file(root, "scene/content.styles", "example style ranges");
        file(root, "scene/other/content.styles", "unknown");
        file(root, "scene/docs.checksum", "unknown");
        var side = Extraction.load("A", root.toString(), null).side();
        assertEquals(2, side.byStatus().get("excluded"));
        assertEquals(2, side.byRole().get("metadata"));
        assertEquals(2, side.byStatus().get("unsupported"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not RTF", "{\\rtf1\\ansi lost", "{\\rtf1 Bad}{another group}",
            "{\\rtf1 \\'xq}", "{\\rtf1\\ansi{\\field lost}}", "{\\rtf1\\ansi\\ansicpg932 text}",
            "{\\rtf1{\\*\\unknown hidden}}"})
    void uncertainRtfIsAnExtractionFailure(String input) {
        assertThrows(ScanFailure.class, () -> rtf(input));
    }

    @Test
    void plainTextDecodingAndConservativeNormalization() throws Exception {
        String a = "  Cafe\u0301\t\u00a0north.\r\n\r\nI’m here!";
        String b = "Café north.\n\nI’m here!";
        assertEquals(a, TextExtractor.plainText(a.getBytes(StandardCharsets.UTF_8)));
        assertEquals(a, TextExtractor.plainText(a.getBytes(StandardCharsets.UTF_16)));
        assertEquals(a, TextExtractor.plainText(("\ufeff" + a).getBytes(StandardCharsets.UTF_8)));
        assertThrows(ScanFailure.class, () -> TextExtractor.plainText(new byte[]{(byte) 0xfe}));
        var content = TextContent.of(a);
        assertEquals(b, content.normalized());
        assertEquals(a, content.raw());
        assertEquals(4, content.words());
        for (String different : List.of("Café north!\n\nI’m here!", "Cafe north.\n\nI’m here!",
                "café north.\n\nI’m here!", "Café north.\nI’m here!", b + "\n")) {
            assertNotEquals(content.normalized(), TextContent.of(different).normalized());
        }
    }

    @Test
    void incompleteCoverageAccountsForEveryInventoriedFileOnce() throws Exception {
        Path root = project("Mixed", """
                <BinderItem UUID='a' Type='Folder'/><BinderItem UUID='x'/><BinderItem UUID='x'/>
                <BinderItem UUID='img' Type='Image'/>
                """);
        file(root, "a/notes.rtf", "{\\rtf1\\ansi Folder note.}");
        file(root, "a/synopsis.txt", " \t");
        file(root, "a/content.rtf", "{\\rtf1 Broken");
        file(root, "a/unknown.dat", "not indexed");
        file(root, "a/synopsis.rtf", "{\\rtf1{\\field display}}");
        file(root, "x/content.rtf", "ambiguous");
        file(root, "img/content.png", "invented image");
        file(root, "orphan/content.txt", "unassociated text");
        Files.createSymbolicLink(root.resolve("Files/Data/a/notes.txt"), temp.resolve("outside"));
        var a = Extraction.load("A", root.toString(), null);
        assertEquals(9, a.side().files().size());
        assertEquals(Map.of("extracted", 1, "empty", 1, "failed", 2, "unsupported", 3, "excluded", 1, "ambiguous", 1),
                a.side().byStatus());
        assertEquals(9, a.side().byRole().values().stream().mapToInt(i -> i).sum());
        assertTrue(a.side().issues().stream().anyMatch(i -> i.reason().contains("RTF")));
        assertTrue(a.side().files().stream().anyMatch(f -> f.location() != null
                && "a".equals(f.location().nativeId()) && f.role().equals("notes") && f.eligible()));
        assertEquals(1, a.side().files().stream().filter(Extraction.Source::eligible).count());
    }

    @Test
    void extractionRefusesAnInventoriedDirectoryReplacedWithASymlink() throws Exception {
        var root = project("Changing", "<BinderItem UUID='scene' Type='Text'/>");
        file(root, "scene/content.txt", "Inside.");
        var dataFile = ScrivenerReader.read(root).files().getFirst();
        var folder = root.resolve("Files/Data/scene");
        Files.move(folder, root.resolve("former"));
        var outside = Files.createDirectory(temp.resolve("outside"));
        Files.writeString(outside.resolve("content.txt"), "Secret.");
        Files.createSymbolicLink(folder, outside);
        try (var pkg = Directory.open(root)) {
            assertThrows(IOException.class, () -> TextExtractor.read(pkg, dataFile));
        }
    }

    @Test
    void differentTextsWithTheSameJavaHashStayDistinctAndBlanksNeverMatch() throws Exception {
        var items = "<BinderItem UUID='x' Type='Text'/><BinderItem UUID='y' Type='Text'/>";
        var a = project("First", items);
        var b = project("Second", items);
        file(a, "x/content.txt", "Aa");
        file(b, "x/content.txt", "BB");
        file(a, "y/content.rtf", "");
        file(b, "y/content.rtf", "{\\rtf1\\ansi }");
        var left = Extraction.load("A", a.toString(), null);
        var right = Extraction.load("B", b.toString(), left.packageKey());
        var report = Comparison.of(left, right);
        assertEquals("Aa".hashCode(), "BB".hashCode());
        assertEquals(new Comparison.Totals(2, 2, 2, 2, 0), report.totals());
        assertTrue(report.exactGroups().isEmpty() && report.normalizationGroups().isEmpty() && report.overlaps().isEmpty());
        assertEquals(1, left.side().byStatus().get("empty"));
        assertEquals(1, right.side().byStatus().get("empty"));
    }

    @Test
    void popularRepeatedDialogueKeepsAllPositionsWithoutPairExpansion() throws Exception {
        var ids = new StringBuilder();
        for (int i = 0; i < 20; i++) ids.append("<BinderItem Type='Text' UUID='d").append(i).append("'/>");
        var a = project("Crowd", ids.toString());
        var b = project("Other", "<BinderItem Type='Text' UUID='d0'/>");
        for (int i = 0; i < 20; i++) file(a, "d" + i + "/content.txt", "Again.\nScene " + i + "\nAgain.");
        file(b, "d0/content.txt", "First.\nAgain.");
        var report = Comparison.of(Extraction.load("A", a.toString(), null), Extraction.load("B", b.toString(), null));
        assertEquals(1, report.overlaps().size());
        var group = report.overlaps().getFirst();
        assertEquals(21, group.members().size());
        assertEquals(1, group.sharedParagraphs());
        var first = group.members().getFirst();
        assertEquals(List.of(1, 3), first.hits().getFirst().paragraphs());
        assertEquals(List.of(new Comparison.Range(2, 3)), first.unmatchedRanges());
        assertEquals(List.of(new Comparison.Range(1, 1)), group.members().getLast().unmatchedRanges());
        assertEquals(List.of("within-A", "cross-project"), group.scopes());
    }

    @Test
    void explicitDiffPreservesEditsWhenOnlyTheLineEndingChanges() {
        var diff = PairDiff.of("A:1", TextContent.of("a\r\nb"), "B:1", TextContent.of("a\nb"));
        assertEquals(List.of(new PairDiff.Common(2, 2, 1)), diff.common());
        assertEquals(List.of("a\r\n"), diff.changes().getFirst().firstParagraphs());
        assertEquals(List.of("a\n"), diff.changes().getFirst().secondParagraphs());
    }
}
