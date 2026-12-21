package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoreCliIT {
    @TempDir Path root;
    private String cli(int code, String... arguments) throws Exception {
        var argv = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-jar", Path.of("target/tomoe.jar").toAbsolutePath().toString(), "lore"));
        argv.addAll(List.of(arguments));
        var process = new ProcessBuilder(argv).directory(root.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS));
            var message =
                    new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(code, process.exitValue(), message);
            assertFalse(message.contains("red cloak"));
            return message;
        } finally {
            process.destroyForcibly();
        }
    }

    @Test
    void restartReviewCorrectReverseCacheAndReopenBackup() throws Exception {
        root = root.toRealPath();
        var reports = Files.createDirectories(root.resolve("workfiles/reports"));
        var archive = reports.resolve("demo.sqlite");
        Database.init(archive, "invented");
        String text = "Before dusk, Oren lent his red cloak to Vale.";
        var pkg = RecoveryTest.fixture(root, "A", "{\\rtf1\\ansi " + text + "}");
        String handle;
        try (var db = Database.open(archive)) {
            new Importer(db).add("A", pkg);
            var r = db.rows("select * from current_file").getFirst();
            var w = new Window(str(r, "revision"), str(r, "occurrence"), "A", "invented", 1, 1,
                    List.of(new Block("P1", 1, text, true)), "[]", List.of());
            handle = LoreViews.mentionHandle(w, baseline(w).facts().getFirst(), "Oren");
            LoreStore.init(db);
            db.update("insert into lore_window values(1,?,'dev','origin',null)", JSON.toJson(w));
        }
        String db = archive.toString();
        cli(2, "run", db, "dev", "inkling");
        cli(0, "run", db, "dev", "java");
        assertTrue(cli(0, "run", db, "dev", "java").contains("\"cacheHits\":1"));
        var out = reports.resolve("list.json");
        cli(0, "review", db, "java", out.toString());
        var rows = JsonParser.parseString(Files.readString(out)).getAsJsonArray();
        var item = rows.asList()
                           .stream()
                           .map(JsonElement::getAsJsonObject)
                           .filter(e -> e.getAsJsonObject("fact").get("kind").getAsString().equals("transfer"))
                           .findFirst()
                           .orElseThrow();
        String id = item.get("id").getAsString();
        var fact = item.getAsJsonObject("fact");
        fact.getAsJsonObject("qualifiers").addProperty("change", "lent");
        var correction = reports.resolve("edit.json");
        Files.writeString(correction, JSON.toJson(fact));
        cli(0, "decide", db, id, "correct", correction.toString());
        var evidence = reports.resolve("evidence.json");
        cli(0, "evidence", db, "java", id, evidence.toString());
        assertTrue(Files.readString(evidence).contains("\"change\":\"lent\""));
        for (String action : List.of("accept", "unreviewed", "reject")) cli(0, "decide", db, id, action);
        cli(0, "run", db, "dev", "java");
        var copy = reports.resolve("backup.sqlite");
        try (var connection = Database.open(archive)) {
            connection.backup(copy);
        }
        cli(0, "dossier", copy.toString(), "java", handle, reports.resolve("reopened.json").toString());
        String saved = Files.readString(reports.resolve("reopened.json"));
        assertTrue(saved.contains("\"review\":\"reject\""));
        assertTrue(saved.contains(item.getAsJsonArray("citations").get(0).getAsString()));
        assertTrue(saved.contains("\"canon\":\"undetermined\""));
    }
}
