package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoreTest {
    @TempDir Path temp;
    Window w(String text) {
        return new Window("r-test", "o-test", "test", "test", 1, 1, List.of(new Block("P1", 1, text, true)), "[]",
                List.of());
    }
    JsonObject claim(String quote) {
        return JSON
                .toJsonTree(fields("kind", "transfer", "subject", "Oren", "value", "cloak", "qualifiers",
                        fields("recipient", "Vale"), "evidence", List.of(fields("id", "P1", "quote", quote))))
                .getAsJsonObject();
    }
    @Test
    void validationRequiresRealFocalWordsRolesAndUnambiguousPosition() {
        String text = "Oren lent the cloak to Vale.";
        var f = claim(text);
        assertEquals("transfer", validateFact(w(text), f).kind());
        assertThrows(RuntimeException.class, () -> validateFact(w(text + text), f));
        f.getAsJsonArray("evidence").get(0).getAsJsonObject().addProperty("offset", text.length());
        assertEquals(text.length(), validateFact(w(text + text), f).evidence().getFirst().offset());
        assertThrows(RuntimeException.class, () -> validateFact(w("Someone left."), f));
        final var broken = claim(text);
        broken.getAsJsonObject("qualifiers").remove("recipient");
        assertThrows(RuntimeException.class, () -> validateFact(w(text), broken));
    }
    @Test
    void invalidWholeReplyIsDistinctFromAnAbstentionOrRejectedQuote() {
        var window = w("Oren lent his red cloak to Vale.");
        assertTrue(validate(window, "{\"facts\":[]}").facts().isEmpty());
        for (String body : List.of("{facts:[]}", "{\"facts\":[],\"facts\":[]}", "{\"facts\":[]} trailing", "null",
                     "{\"facts\":null}"))
            assertThrows(RuntimeException.class, () -> validate(window, body));
        var invented = claim("Oren handed an invented cloak to Vale.");
        assertEquals(1, validate(window, JSON.toJson(fields("facts", List.of(invented)))).rejected());
        var exact = claim(window.blocks().getFirst().text());
        exact.getAsJsonArray("evidence").get(0).getAsJsonObject().addProperty("offset", 0.5);
        assertThrows(RuntimeException.class, () -> validateFact(window, exact));
    }
    @Test
    void tableEvidenceUsesCellContentAndRetainsMergedAddresses() {
        String line = "[cell 1:1,1@1,2]Amber spindle[cell 1:1,2>1,1]";
        var w = new Window("r", "o", "p", "table", 1, 1, List.of(new Block("P1", 1, line, true)), "[]", List.of());
        var fact = new Fact("object", "Amber spindle", "", Map.of(),
                List.of(new Proof("P1", "Amber spindle", line.indexOf("Amber"))));
        assertEquals(List.of("1:1,1@1,2"), cellAddresses(w, fact.evidence().getFirst()));
        validateFact(w, JSON.toJsonTree(fact).getAsJsonObject());
        var coordinate = new Fact("object", "1:1,1", "", Map.of(), List.of(new Proof("P1", "1:1,1", 6)));
        assertThrows(RuntimeException.class, () -> validateFact(w, JSON.toJsonTree(coordinate).getAsJsonObject()));
    }
    @Test
    void blindHtmlTreatsSourceAsTextAndKeepsJudgmentsLocal() throws Exception {
        String html = LoreReview.render(List.of(Map.of("source", "</script><img src=x> & private")));
        assertEquals(1, html.split("</script>", -1).length - 1);
        assertFalse(html.contains("<img"));
        assertTrue(html.contains("\\u003c/script\\u003e"));
        assertTrue(html.contains("default-src 'none'"));
        assertTrue(html.contains("textContent"));
        assertFalse(html.contains("innerHTML"));
        assertFalse(html.contains("/*PRIVATE_WINDOWS*/"));
    }
    @Test
    void privateHiddenAndEditedEvidenceCannotBeReused() throws Exception {
        var p = temp.toRealPath();
        var dbfile = p.resolve("copy.sqlite");
        Database.init(dbfile, "fixture");
        var folder = RecoveryTest.fixture(p, "A", "{\\rtf1\\ansi Oren lent his red cloak to Vale.}");
        try (var db = Database.open(dbfile)) {
            new Importer(db).add("A", folder);
            var r = db.rows("SELECT * FROM current_file").getFirst();
            var w = new Window(str(r, "revision"), str(r, "occurrence"), "A", "dev", 1, 1,
                    List.of(new Block("P1", 1, "Oren lent his red cloak to Vale.", true)), "[]", List.of());
            LoreStore.init(db);
            db.update("INSERT INTO lore_window VALUES(1,?,'dev','fixture',null)", JSON.toJson(w));
            LoreModel.run(db, "dev", "java", "primary");
            LoreModel.run(db, "dev", "java", "primary");
            assertEquals(1, db.number("SELECT count(*) FROM lore_run"));
            var before = db.number("SELECT count(*) FROM lore_claim");
            db.execute("CREATE TEMP TRIGGER fail_after_one BEFORE INSERT ON lore_claim WHEN NEW.handle='"
                    + LoreStore.handle(w, "Vale") + "' BEGIN SELECT RAISE(ABORT,'fixture interruption'); END");
            assertThrows(Exception.class,
                    ()
                            -> LoreStore.persist(db, 1, w, "fault", "fault", "primary", "valid", Map.of(),
                                    baseline(w).facts()));
            assertEquals(before, db.number("SELECT count(*) FROM lore_claim"));
            assertEquals(1, db.number("SELECT count(*) FROM lore_run"));
            db.update("INSERT INTO lore_decision(claim,action) SELECT min(id),'reject' FROM lore_claim");
            assertThrows(Exception.class, () -> db.transaction(true, () -> {
                db.execute("DELETE FROM lore_decision");
                throw new Exception();
            }));
            assertEquals(1, db.number("SELECT count(*) FROM lore_decision"));
            new Discovery(db).label(w.occurrence(), "--add", "authorial-knowledge");
            assertFalse(LoreStore.current(db, w));
            new Discovery(db).label(w.occurrence(), "--remove", "authorial-knowledge");
            Files.writeString(
                    folder.resolve("Files/Data/shared/content.rtf"), "{\\rtf1\\ansi A revised crossing.}");
            new Importer(db).refresh("A");
            assertFalse(LoreStore.current(db, w));
            db.backup(p.resolve("backup.sqlite"));
        }
        try (var db = Database.open(p.resolve("backup.sqlite"), false)) {
            assertEquals(1, db.number("SELECT count(*) FROM lore_decision"));
            assertEquals(1, db.number("SELECT count(*) FROM lore_run"));
        }
    }
}
