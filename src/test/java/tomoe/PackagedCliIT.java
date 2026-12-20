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
}
