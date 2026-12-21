package tomoe.archive;
import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.JSON;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.*;
import org.junit.jupiter.api.io.*;

class EditorialCliIT {
    public static class ReportDirectory implements TempDirFactory {
        public Path createTempDirectory(AnnotatedElementContext ignored, ExtensionContext context)
                throws Exception {
            var root = Path.of("workfiles/reports").toAbsolutePath();
            return Files.createTempDirectory(Files.createDirectories(root), "invented-test-");
        }
    }
    @TempDir(factory = ReportDirectory.class) Path temp;
    Path database;
    void cli(int expected, String op, Object... args) throws Exception {
        var cmd =
                new ArrayList<>(List.of("java", "-jar", "target/tomoe.jar", "editorial", op, database.toString()));
        for (var arg : args) cmd.add(arg.toString());
        var p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        var output = new String(p.getInputStream().readAllBytes());
        assertEquals(expected, p.waitFor(), output);
    }
    @Test
    void offlineRoundTripRejectsSwapsStaleSourcesAndRestrictedPerspectives() throws Exception {
        var f = new ContinuityTest();
        f.temp = temp;
        f.setup();
        database = f.db.path;
        var request = temp.resolve("request.json");
        var bundle = temp.resolve("packets");
        var baseline = temp.resolve("baseline");
        String rev;
        var config = Path.of("workfiles/tokenizers/llama31.json").toAbsolutePath();
        try (var db = f.db) {
            String[] paragraphs = new String[16];
            Arrays.setAll(paragraphs, n -> "A coastal map includes island " + n + ".");
            paragraphs[0] = "Selma carried the map away.";
            rev = f.revision(3, paragraphs);
            Files.writeString(f.draft, "<script>Selma found the map offshore.</script>\n\nThe voyage ends here.");
            Files.writeString(request, JSON.toJson(f.req));
            ContinuityCommand.execute(
                    db, "check", Map.of("request", request.toString(), "out", baseline.toString()));
            // Exercise import/render on installations without the optional Burr runtime as well.
            if (!Files.exists(config)) {
                var chars = new TokenCounter() {
                    public boolean exact() {
                        return true;
                    }
                    public String identity() {
                        return "fixture:characters";
                    }
                    public int count(String s) {
                        return s.length();
                    }
                };
                EditorialPacket.export(db, request, bundle, rev, chars, false);
            }
        }
        if (Files.exists(config))
            cli(0, "export", "--request", request, "--references", rev, "--tokenizer", config, "--out", bundle);
        var manifest =
                JSON.fromJson(Files.readString(bundle.resolve("manifest.json")), EditorialPacket.Manifest.class);
        assertEquals(2, manifest.packets().size());
        assertArrayEquals(Files.readAllBytes(baseline.resolve("review.json")),
                Files.readAllBytes(bundle.resolve("review.json")));
        var answer = temp.resolve("answer.md");
        Files.writeString(answer,
                "Request: " + manifest.packets().get("F").key()
                        + ("\n## Where was the map?\nDraft: D001\nEvidence: R001\nTension: Selma had carried it "
                           + "away.\nAlternative: The ship returned."));
        var imported = temp.resolve("imported");
        cli(2, "import", "--bundle", bundle, "--arm", "P", "--answer", answer, "--reader", "Invented", "--out",
                imported);
        cli(0, "import", "--bundle", bundle, "--arm", "F", "--answer", answer, "--reader", "Invented", "--out",
                imported);
        Path reading = temp.resolve("reading");
        cli(0, "render", "--bundle", bundle, "--full", imported, "--out", reading);
        var page = Files.readString(reading.resolve("index.html"));
        assertTrue(page.contains("Where was the map?"));
        assertTrue(page.contains("&lt;script&gt;"));
        assertFalse(page.contains("<script>"));
        assertTrue(page.contains("default-src 'none'"));
        Files.writeString(answer, "");
        var empty = temp.resolve("empty");
        cli(0, "import", "--bundle", bundle, "--arm", "P", "--reader", "Different reader", "--answer", answer,
                "--out", empty);
        assertEquals("\n", Files.readString(empty.resolve("response.md")));
        assertTrue(Files.readString(empty.resolve("result.json")).contains("unparseable"));
        cli(2, "render", "--bundle", bundle, "--full", imported, "--compact", empty, "--out",
                temp.resolve("mixed"));
        var wrong = temp.resolve("wrong");
        cli(2, "local", "--bundle", bundle, "--arm", "F", "--out", wrong);
        String original = Files.readString(f.draft);
        Files.writeString(f.draft, "Different draft.");
        cli(2, "render", "--bundle", bundle, "--out", wrong);
        Files.writeString(f.draft, original);
        String saved = Files.readString(bundle.resolve("manifest.json"));
        Files.writeString(bundle.resolve("manifest.json"), saved.replace(rev + ":p1\"", rev + ":p9\""));
        cli(2, "render", "--bundle", bundle, "--out", wrong);
        Files.writeString(bundle.resolve("manifest.json"), saved);
        f.req.addProperty("audience", "director");
        Files.writeString(request, JSON.toJson(f.req));
        if (Files.exists(config))
            cli(2, "export", "--request", request, "--references", rev, "--tokenizer", config, "--out", wrong);
        cli(2, "render", "--bundle", bundle, "--out", wrong);
        assertFalse(Files.exists(wrong));
    }
}
