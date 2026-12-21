package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.JSON;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class ContinuityCliIT {
    @TempDir Path temp;
    Path base, db, request, draft, record;
    static final Path JAR = Path.of("target/tomoe.jar").toAbsolutePath();
    void cli(int exit, String... args) throws Exception {
        var cmd = new ArrayList<>(List.of("java", "-jar", JAR.toString(), "continuity", args[0], db.toString()));
        cmd.addAll(Arrays.asList(args).subList(1, args.length));
        var p = new ProcessBuilder(cmd).directory(temp.toFile()).redirectErrorStream(true).start();
        String text = new String(p.getInputStream().readAllBytes());
        assertEquals(exit, p.waitFor(), text);
    }
    JsonObject read(Path file) throws Exception {
        return JSON.fromJson(Files.readString(file), JsonObject.class);
    }
    JsonObject review(String label) throws Exception {
        cli(0, "check", "--request", request.toString(), "--out", base.resolve(label).toString(), "--decisions",
                record.toString());
        return read(base.resolve(label + "/review.json"));
    }
    void decide(String source, String key, String action) throws Exception {
        cli(0, "decide", "--report", base.resolve(source).toString(), "--key", key, "--action", action, "--reason",
                "Intentional in this exercise", "--decisions", record.toString());
    }
    @BeforeEach
    void setup() throws Exception {
        var pb = new ProcessBuilder(
                "python3", "-B", Path.of("scripts/continuity-demo.py").toAbsolutePath().toString())
                         .directory(temp.toFile())
                         .redirectErrorStream(true);
        pb.environment().put("TOMOE_JAR", JAR.toString());
        var p = pb.start();
        String message = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), message);
        base = Path.of(message.strip());
        db = base.resolve("archive.sqlite");
        request = base.resolve("check.json");
        draft = base.resolve("scene.md");
        record
        = base.resolve("local-decisions.json");
    }
    @Test
    void decisionsSurviveLineShiftsAndReopenOnEvidenceChanges() throws Exception {
        String raw = "The sealed case held two coins. Hana withdrew four coins from the case.";
        Files.writeString(draft, raw);
        var initial = review("first");
        String key = initial.getAsJsonArray("findings").get(0).getAsJsonObject().get("key").getAsString();
        decide("first", key, "intentional");
        Files.writeString(draft, "<script>danger()</script>\n\n" + raw);
        var filed = review("filed");
        assertEquals(1, filed.getAsJsonArray("filed").size());
        String html = Files.readString(base.resolve("filed/index.html"));
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        Files.writeString(draft, raw.replace("two", "three"));
        assertTrue(review("changed").getAsJsonObject("reopened").has(key));
        decide("changed", key, "repair");
        assertEquals(1, review("ack").getAsJsonArray("findings").size());
        decide("ack", key, "defer");
        assertEquals(0, review("held").getAsJsonArray("findings").size());
        decide("held", key, "undo");
        assertEquals(1, review("restored").getAsJsonArray("findings").size());
        decide("restored", key, "dismiss");
        assertEquals(0, review("dismissed").getAsJsonArray("findings").size());
        Files.writeString(draft, raw.replace("four", "one"));
        assertEquals(0, review("repaired").getAsJsonArray("findings").size());
        cli(2, "check", "--request", request.toString(), "--out", base.resolve("first").toString());
    }
    @Test
    void chooseAnArchiveItemAndKeepDirectorOutputSeparate() throws Exception {
        cli(0, "chapters", "--project", "Harbour", "--out", base.resolve("catalog.json").toString());
        assertTrue(JSON.fromJson(Files.readString(base.resolve("catalog.json")), JsonArray.class).size() > 0);
        request = base.resolve("selected.json");
        cli(0, "start", "--project", "Harbour", "--chapter", "1", "--out", request.toString());
        assertTrue(review("selection").get("scope").getAsString().contains("Archive selection"));
        var q = read(request);
        q.remove("spans");
        q.addProperty("draft", draft.toString());
        q.addProperty("audience", "director");
        Files.writeString(request, JSON.toJson(q));
        Files.writeString(draft, "TOP SECRET NAME");
        cli(0, "check", "--request", request.toString(), "--out", base.resolve("restricted").toString());
        for (String name : List.of("review.json", "index.html"))
            assertFalse(Files.readString(base.resolve("restricted/" + name)).contains("TOP SECRET"));
        assertFalse(Files.exists(base.resolve("restricted/diagnostics.json")));
    }
}
