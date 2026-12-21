package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class NarrativeTest {
    @TempDir Path temp;
    Database db;
    String universe, ref;
    JsonObject beat, thread, telling, intent;
    static JsonObject obj(Object... pairs) {
        return JSON.toJsonTree(fields(pairs)).getAsJsonObject();
    }
    @BeforeEach
    void setup() throws Exception {
        Path root = temp.toRealPath(), file = root.resolve("demo.sqlite");
        Database.init(file, "invented");
        db = Database.open(file);
        new Importer(db).add("A", RecoveryTest.fixture(root, "A", "{\\rtf1 A bell rang.}"));
        ref = db.scalar("select revision from current_file") + ":p1";
        universe = call("init", obj()).get("universe").getAsString();
        beat = obj("id", "ring", "type", "beat", "name", "Private heading", "description", "A private rationale",
                "planned", false, "spans", List.of(obj("ref", ref, "offset", 2, "quote", "bell")));
        thread = obj("id", "tone", "type", "thread", "name", "Private log", "disposition", "open");
        var placements = List.of(obj("id", "private-name", "scene", "station", "beat", "ring"),
                obj("id", "again", "scene", "station", "beat", "ring"));
        telling = obj("id", "book", "type", "telling", "policy", "book", "name", "Private folder", "placements",
                placements);
        intent = obj("id", "aim", "type", "intent", "beat", "ring", "thread", "tone", "purpose", "Watch the bell",
                "role", "clue", "status", "accepted", "scope", List.of("book"), "rationale",
                "Private [file](file:///private/secret.md)", "signals",
                List.of(obj("view", "audience", "basis", "clue", "text", "A bell.", "span", 0)));
    }
    @AfterEach
    void close() throws Exception {
        db.close();
    }
    JsonObject call(String op, JsonObject q) throws Exception {
        return JSON
                .toJsonTree(db.transaction(Set.of("init", "import", "save", "undo").contains(op),
                        () -> NarrativeCommand.execute(db, op, q)))
                .getAsJsonObject();
    }
    JsonObject put(JsonObject... rows) throws Exception {
        return call("import", obj("version", 1, "universe", universe, "records", List.of(rows)));
    }
    JsonObject grant() throws Exception {
        return JSON
                .toJsonTree(db.transaction(
                        true, () -> GraphCommand.execute(db, "decision", obj("action", "permit", "ref", ref))))
                .getAsJsonObject();
    }
    JsonObject reading(String place) throws Exception {
        return call("view", obj("telling", "book", "view", "audience", "placement", place, "boundary", "after"));
    }
    @Test
    void passageAloneSupportsAThreadAndExactNavigableCitations() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> put(beat, thread, telling, intent));
        assertEquals(0, db.number("select count(*) from narrative_batch"));
        grant();
        put(beat, thread, telling, intent);
        assertEquals(0, db.number("select count(*) from lore_claim"));
        var answer = reading("private-name");
        var row = answer.getAsJsonArray("rows").get(0).getAsJsonObject();
        assertEquals(answer, reading(row.get("placement").getAsString()));
        assertEquals(2, row.getAsJsonObject("citation").get("offset").getAsInt());
        for (String hidden : List.of("private-name", "Private", "secret.md", "file:", "station")) {
            assertFalse(answer.toString().contains(hidden));
            assertFalse(NarrativeCommand.markdown(answer, "view").contains(hidden));
        }
        assertEquals(2, reading("again").get("total").getAsInt());
    }
    @Test
    void revocationWithholdsEveryRowAndKeepsHistoricalDecision() throws Exception {
        int grant = grant().get("decision").getAsInt();
        put(beat, thread, telling, intent);
        GraphCommand.execute(db, "decision", obj("action", "undo", "target", grant));
        assertEquals(0, reading("again").get("total").getAsInt());
        assertEquals("Watch the bell",
                call("inspect", obj("id", "aim")).getAsJsonObject("record").get("purpose").getAsString());
    }
    @Test
    void distinctBeatsCanShareAPassageAndSceneCutsAreReadOnly() throws Exception {
        var other = beat.deepCopy();
        other.addProperty("id", "echo");
        telling.getAsJsonArray("placements").get(1).getAsJsonObject().addProperty("beat", "echo");
        grant();
        put(beat, other, thread, telling, intent);
        var base = call("export", obj());
        var preview = call("compare", obj("telling", "book", "edit", obj("action", "cut", "scene", "station")));
        assertEquals(0, preview.getAsJsonArray("proposed").size());
        assertEquals(base, call("export", obj()));
        var moved = call(
                "compare", obj("telling", "book", "edit", obj("action", "move", "placement", "private-name")));
        assertEquals("again", moved.getAsJsonArray("proposed").get(0).getAsString());
    }
    @Test
    void correctingWordingPreservesAuditAndRejectsSilentSpanReplacement() throws Exception {
        grant();
        put(beat, thread, telling, intent);
        var newer = intent.deepCopy();
        newer.addProperty("purpose", "Let the sound linger.");
        var change = put(newer);
        assertEquals("Let the sound linger.",
                call("inspect", obj("id", "aim")).getAsJsonObject("record").get("purpose").getAsString());
        var error = beat.deepCopy();
        error.getAsJsonArray("spans").get(0).getAsJsonObject().addProperty("quote", "be");
        assertThrows(IllegalArgumentException.class, () -> put(error));
        call("undo", obj("batch", change.get("batch")));
        assertEquals(intent, call("inspect", obj("id", "aim")).get("record"));
        assertTrue(call("history", obj()).toString().contains("Let the sound linger."));
    }
    @Test
    void undoWalksBackThroughEarlierBatchesWithoutOverwritingLaterEdits() throws Exception {
        var initial = put(beat);
        var second = put(thread);
        assertThrows(IllegalArgumentException.class, () -> call("undo", obj("batch", initial.get("batch"))));
        call("undo", obj("batch", second.get("batch")));
        var reverse = call("undo", obj("batch", initial.get("batch")));
        assertEquals(0, call("list", obj()).get("total").getAsInt());
        call("undo", obj("batch", reverse.get("batch")));
        assertEquals(1, call("list", obj()).get("total").getAsInt());
    }
    @Test
    void privateAndSuggestedIntentCannotGrantARestrictedRow() throws Exception {
        var secret = intent.deepCopy();
        secret.remove("scope");
        secret.remove("signals");
        put(beat, thread, telling, secret);
        assertEquals(0, reading("again").get("total").getAsInt());
        grant();
        intent.addProperty("status", "suggested");
        put(intent);
        assertEquals(0, reading("again").get("total").getAsInt());
        assertThrows(IllegalArgumentException.class, () -> call("export", obj("view", "director")));
    }
}
