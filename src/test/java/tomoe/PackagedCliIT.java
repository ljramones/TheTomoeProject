package tomoe;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PackagedCliIT {
    @TempDir Path temp;
    record Run(int exit, String out, String err) {}
    record Entry(FileTime modified, String contents) {}

    private Run run(String... args) throws Exception {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-jar", "target/tomoe.jar"));
        command.addAll(List.of(args));
        Path stdout = Files.createTempFile(temp, "stdout", ".txt");
        Path stderr = Files.createTempFile(temp, "stderr", ".txt");
        var process = new ProcessBuilder(command).redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Inventory timed out");
            return new Run(process.exitValue(), Files.readString(stdout), Files.readString(stderr));
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void loreCliDeniesLiveArchiveAndRequiresPrivateReports() throws Exception {
        for(String db : List.of("workfiles/archives/tomoe.sqlite", temp.resolve("outside.sqlite").toString())){
            var outcome=run("lore","preview",db);
            assertEquals(2,outcome.exit());
            assertEquals("",outcome.out());
            assertFalse(outcome.err().contains(db));
        }
    }

    private Map<String, Entry> snapshot(Path project) throws Exception {
        var result = new TreeMap<String, Entry>();
        try (var walk = Files.walk(project)) {
            for (Path path : walk.toList()) {
                String contents = Files.isRegularFile(path) ? HexFormat.of().formatHex(Files.readAllBytes(path)) : null;
                result.put(project.relativize(path).toString(), new Entry(Files.getLastModifiedTime(path), contents));
            }
        }
        return result;
    }

    @Test
    void bothReportsAreRepeatablePrivateAndLeaveSourceUntouched() throws Exception {
        Path project = temp.toRealPath().resolve("Paper Sea.scriv");
        Path example = Path.of("examples/Example.scriv");
        try (var walk = Files.walk(example)) {
            for (Path path : walk.toList()) Files.copy(path, project.resolve(example.relativize(path)));
        }
        var before = snapshot(project);
        Run tree = run("inventory", project.toString());
        Run json = run("inventory", project.toString(), "--format", "json");
        assertEquals(0, tree.exit(), tree.err());
        assertEquals(0, json.exit(), json.err());
        assertEquals("", tree.err());
        assertEquals("", json.err());
        assertEquals(tree, run("inventory", project.toString()));
        assertEquals(json, run("inventory", project.toString(), "--format", "json"));
        assertEquals(json, run("inventory", project.resolve("Example.scrivx").toString(), "--format", "json"));
        assertEquals(before, snapshot(project));

        assertTrue(tree.out().contains("  #2 Chapter One [Folder]"));
        assertTrue(tree.out().contains("    #3 Écho [Text]"));
        assertTrue(tree.out().contains("    #4 Écho [Text]"));
        assertTrue(tree.out().contains("#8 Discarded [TrashFolder]"));
        JsonObject report = JsonParser.parseString(json.out()).getAsJsonObject();
        assertEquals(1, report.get("formatVersion").getAsInt());
        var items = report.getAsJsonArray("items");
        assertEquals(8, items.size());
        assertEquals(2, items.get(2).getAsJsonObject().get("parentKey").getAsInt());
        assertTrue(items.get(0).getAsJsonObject().get("parentKey").isJsonNull());
        assertEquals(0, items.get(3).getAsJsonObject().getAsJsonArray("files").size());
        var summary = report.getAsJsonObject("summary");
        assertEquals(items.size(), summary.get("binderItems").getAsInt());
        assertEquals(5, report.getAsJsonArray("files").size());
        assertEquals(5, summary.getAsJsonObject("filesByAccess").get("readable").getAsInt());
        assertEquals(report.getAsJsonArray("issues").size(), summary.get("issueCount").getAsInt());
        for (String output : List.of(json.out(), tree.out())) {
            for (String privateText : List.of(project.toString(), "bell rang under the paper sea",
                    "lantern bobbed", "Count the buoys", "A light returns", "stroke=\"navy\"")) {
                assertFalse(output.contains(privateText), "Report exposed a path or file contents");
            }
        }
    }

    @Test
    void incompleteResultsReturnOneAndFatalOrInvalidInputReturnsTwoWithoutAReport() throws Exception {
        var project = Files.createDirectory(temp.toRealPath().resolve("Incomplete.scriv"));
        var xml = project.resolve("Binder.scrivx");
        Files.writeString(xml, "<ScrivenerProject Version='2.0'><Binder><BinderItem UUID='x'/></Binder></ScrivenerProject>");
        var partial = run("inventory", project.toString(), "--format", "json");
        assertEquals(1, partial.exit());
        assertEquals(1, JsonParser.parseString(partial.out()).getAsJsonObject().getAsJsonArray("issues").size());
        assertTrue(partial.err().contains("Files"));
        assertFalse(partial.err().contains(temp.toString()));

        Files.writeString(xml, "<broken");
        for (var failure : List.of(run("inventory", project.toString(), "--format", "json"),
                run("inventory", project.toString(), "--format", "yaml"), run(), run("inventory", "missing.scriv"))) {
            assertEquals(2, failure.exit());
            assertEquals("", failure.out());
            assertFalse(failure.err().isBlank());
            assertFalse(failure.err().contains(temp.toString()));
        }
    }
    private Path copyExample(String name, String destination) throws Exception {
        Path source = Path.of("examples", name + ".scriv");
        Path copy = temp.toRealPath().resolve(destination + ".scriv");
        try (var walk = Files.walk(source)) {
            for (var path : walk.toList()) Files.copy(path, copy.resolve(source.relativize(path)));
        }
        return copy;
    }

    @Test
    void packagedCompareReconcilesAllLocationsAndOnlyExplicitDiffRevealsText() throws Exception {
        Path a = copyExample("Example", "Volume A"), b = copyExample("Companion", "Volume B");
        var beforeA = snapshot(a);
        var beforeB = snapshot(b);
        String left = a.toString(), right = b.toString();
        Run text = run("compare", left, right);
        Run json = run("compare", left, right, "--format", "json");
        assertEquals(0, text.exit(), text.err());
        assertEquals(0, json.exit(), json.err());
        assertEquals("", text.err());
        assertEquals("", json.err());
        assertEquals(text, run("compare", left, right));
        assertEquals(json, run("compare", a.resolve("Example.scrivx").toString(),
                b.resolve("Companion.scrivx").toString(), "--format", "json"));
        String sentence = "One buoy carries a silver flag.";
        for (String output : List.of(text.out(), json.out(), text.err(), json.err())) {
            for (String secret : List.of("bell rang", "Count the buoys", sentence, "lantern bobbed",
                    "A light returns", "tide turns", "stroke=", left, right)) {
                assertFalse(output.contains(secret), "Ordinary report disclosed text or a machine path");
            }
        }
        var report = JsonParser.parseString(json.out()).getAsJsonObject();
        assertEquals(1, report.get("formatVersion").getAsInt());
        var inputs = report.getAsJsonArray("inputs");
        int words = 0, eligible = 0;
        for (var element : inputs) {
            var side = element.getAsJsonObject();
            var files = side.getAsJsonArray("files");
            assertEquals(5, files.size());
            for (var file : files) {
                var f = file.getAsJsonObject();
                if (f.get("eligible").getAsBoolean()) {
                    eligible++;
                    words += f.get("words").getAsInt();
                }
            }
            for (String map : List.of("byRole", "byStatus")) {
                assertEquals(files.size(), side.getAsJsonObject(map).entrySet().stream()
                        .mapToInt(e -> e.getValue().getAsInt()).sum());
            }
        }
        var bFiles = inputs.get(1).getAsJsonObject().getAsJsonArray("files");
        assertFalse(bFiles.get(4).getAsJsonObject().get("eligible").getAsBoolean());
        assertTrue(bFiles.get(4).getAsJsonObject().getAsJsonObject("location").get("trash").getAsBoolean());
        var totals = report.getAsJsonObject("totals");
        assertEquals(8, eligible);
        assertEquals(96, words);
        assertEquals(eligible, totals.get("eligibleDocuments").getAsInt());
        assertEquals(words, totals.get("eligibleWords").getAsInt());
        assertEquals(5, totals.get("normalizedDocuments").getAsInt());
        assertEquals(51, totals.get("wordsWithOnePerNormalizedDocument").getAsInt());
        assertEquals(45, totals.get("hypotheticalReductionWords").getAsInt());

        var exact = report.getAsJsonArray("exactGroups").get(0).getAsJsonObject();
        assertEquals(JsonParser.parseString("[\"A:1\",\"A:3\",\"B:1\"]"), exact.get("documents"));
        assertEquals(JsonParser.parseString("[\"within-A\",\"cross-project\"]"), exact.get("scopes"));
        var normalized = report.getAsJsonArray("normalizationGroups").get(0).getAsJsonObject();
        assertEquals(JsonParser.parseString("[\"A:1\",\"A:3\",\"B:1\",\"B:3\"]"), normalized.get("documents"));
        assertEquals(1, report.getAsJsonArray("overlaps").size());
        var overlap = report.getAsJsonArray("overlaps").get(0).getAsJsonObject();
        for (var member : overlap.getAsJsonArray("members")) {
            assertEquals(JsonParser.parseString("[{\"first\":1,\"last\":1}]"), member.getAsJsonObject().get("sharedRanges"));
            assertEquals(JsonParser.parseString("[{\"first\":2,\"last\":2}]"), member.getAsJsonObject().get("unmatchedRanges"));
        }
        Run diff = run("compare", left, right, "--diff", "A:3", "B:2");
        assertEquals(0, diff.exit(), diff.err());
        assertTrue(diff.out().contains("Shared: A:3 ¶1 and B:2 ¶1"));
        assertTrue(diff.out().lines().anyMatch(l -> l.startsWith("  Only B:2") && l.endsWith(sentence)));
        assertTrue(diff.out().contains("Harbor notebook / Buoy survey"));
        assertTrue(diff.out().contains("Manuscript / Chapter One / Écho"));
        Run manual = run("compare", left, right, "--format", "json", "--diff", "A:2", "B:4");
        assertEquals(0, manual.exit(), manual.err());
        var pair = JsonParser.parseString(manual.out()).getAsJsonObject().getAsJsonObject("diff");
        assertEquals(0, pair.getAsJsonArray("common").size());
        assertTrue(manual.out().contains("A lantern bobbed beyond the breakwater."));
        assertEquals(beforeA, snapshot(a));
        assertEquals(beforeB, snapshot(b));
    }

    @Test
    void compareReportsPartialCoverageAndIdentifiesFatalSide() throws Exception {
        Path a = copyExample("Example", "First"), b = copyExample("Companion", "Second");
        String left = a.toString(), right = b.toString();
        Path bad = b.resolve("Files/Data/AF000000-0000-4000-8000-000000000002/notes.txt");
        Files.write(bad, new byte[]{(byte) 0xff});
        Run partial = run("compare", left, right, "--format", "json");
        assertEquals(1, partial.exit());
        assertTrue(partial.err().contains("B Warning:"));
        assertTrue(partial.err().contains("notes.txt"));
        var side = JsonParser.parseString(partial.out()).getAsJsonObject().getAsJsonArray("inputs").get(1).getAsJsonObject();
        assertEquals(1, side.getAsJsonObject("byStatus").get("failed").getAsInt());
        assertEquals(0, side.getAsJsonObject("byStatus").get("empty").getAsInt());

        var same = run("compare", left, a.resolve("Example.scrivx").toString());
        assertEquals(2, same.exit());
        assertTrue(same.err().contains("same project"));
        assertTrue(same.out().isEmpty());
        Files.writeString(b.resolve("Companion.scrivx"), "<broken");
        for (String failing : List.of("A", "B")) {
            Run fatal = failing.equals("A") ? run("compare", right, left) : run("compare", left, right);
            assertEquals(2, fatal.exit());
            assertTrue(fatal.out().isEmpty());
            assertTrue(fatal.err().contains(failing + ":"));
        }
    }
}
