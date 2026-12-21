package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LoreViewTest {
    @TempDir Path temp;
    @Test
    void separateUsesOfOneNameDoNotResolveAnIdentity() {
        var text = "Lin saw Lin.";
        var w = new Window(
                "r", "o", "P", "invented", 1, 1, List.of(new Block("P1", 1, text, true)), "[]", List.of());
        var first = new Fact("person", "Lin", "", Map.of(), List.of(new Proof("P1", "Lin", 0)));
        var last = new Fact("person", "Lin", "", Map.of(), List.of(new Proof("P1", "Lin", 8)));
        assertNotEquals(LoreViews.mentionHandle(w, first, "Lin"), LoreViews.mentionHandle(w, last, "Lin"));
    }
    @Test
    void sameWitnessRecordsSupportThreeExplicitAuthorScopesAfterRestart() throws Exception {
        var root = temp.toRealPath();
        var file = root.resolve("archive.sqlite");
        Database.init(file, "fixture");
        var cases = JsonParser.parseString(Files.readString(Path.of("examples/lore/cases.json"))).getAsJsonArray();
        List<String> revs = new ArrayList<>(), handles = new ArrayList<>();
        List<Integer> all = new ArrayList<>();
        try (var db = Database.open(file)) {
            LoreStore.init(db);
            for (int i = 0; i < 6; i++) {
                var c = cases.get(i).getAsJsonObject();
                String prose = c.get("text").getAsString();
                String alias = "Book" + i;
                var pkg = RecoveryTest.fixture(root, alias, "{\\rtf1\\ansi fallback}");
                Files.writeString(pkg.resolve("Files/Data/shared/content.txt"), prose);
                Files.delete(pkg.resolve("Files/Data/shared/content.rtf"));
                new Importer(db).add(alias, pkg);
                var row = db.rows("select * from current_file where alias=?", alias).getFirst();
                String rev = str(row, "revision"), occ = str(row, "occurrence");
                revs.add(rev);
                if (i == 5) {
                    new Discovery(db).label(occ, "--add", "authorial-knowledge");
                    continue;
                }
                var w = new Window(rev, occ, alias, "fixture", 1, 1, List.of(new Block("P1", 1, prose, true)),
                        "[]", List.of());
                db.update("INSERT INTO lore_window VALUES(?,?,'dev','key',null)", i + 1, JSON.toJson(w));
                var facts = new ArrayList<Fact>();
                for (var gold : c.getAsJsonArray("gold")) {
                    var g = gold.getAsJsonObject();
                    var q = new TreeMap<String, String>();
                    g.entrySet()
                            .stream()
                            .filter(e -> !Set.of("kind", "subject", "value").contains(e.getKey()))
                            .forEach(e -> q.put(e.getKey(), e.getValue().getAsString()));
                    if(i<=3) {
                        q.putIfAbsent("account","narration");
                        q.putIfAbsent("polarity","positive");
                        q.putIfAbsent("modality","asserted");
                    }
                    if (i == 0 && g.get("kind").getAsString().equals("transfer"))
                        q.put("owner", "Oren");
                    var f = new Fact(g.get("kind").getAsString(), g.get("subject").getAsString(),
                            g.get("value").getAsString(), q, List.of(new Proof("P1", prose, 0)));
                    facts.add(validateFact(w, JSON.toJsonTree(f).getAsJsonObject()));
                }
                LoreStore.persist(db, i + 1, w, "fixture", "key", "primary", "valid", Map.of(), facts);
                if (i == 0 || i == 2 || i == 3)
                    handles.add(LoreViews.mentionHandle(w,
                            facts.stream().filter(f -> f.subject().equals("Oren")).findFirst().orElseThrow(),
                            "Oren"));
            }
            for (var r : db.rows("select id from lore_claim")) {
                int id = (int) r.get("id");
                all.add(id);
                db.update("insert into lore_decision(claim,action) values(?,'accept')", id);
            }
        }
        try (var db = Database.open(file, false)) {
            var author = JSON.toJson(LoreViews.browse(db, "fixture", String.join(",", handles), false, 0));
            for (int i : List.of(0, 2, 3)) assertTrue(author.contains(revs.get(i) + ":p1"));
            assertTrue(author.contains("\"owner\":\"Oren\""));
            assertTrue(author.contains("speech"));
            assertTrue(author.contains("undetermined"));
            var scope = Set.of(revs.get(0), revs.get(2), revs.get(3), revs.get(4));
            var editor = LoreViews.editor(db, "fixture", scope, Set.of(revs.get(4)), "Oren", "cloak", true,
                    "Oren fastens the cloak at midnight.");
            assertEquals(3, ((Set<?>) editor.get("evidence")).size());
            assertEquals(true, editor.get("possibleUnexplainedChange"));
            assertEquals(false,
                    LoreViews
                            .editor(db, "fixture", scope, Set.of(revs.get(4)), "Oren", "cloak", false,
                                    "After dawn Oren fastens the cloak.")
                            .get("possibleUnexplainedChange"));
            String shot = JSON.toJson(LoreViews.shot(db, revs.get(1), all,
                    List.of("midnight", "red cloak", "fog", "could not see the wearer's face", "purple gloves")));
            for (String word : List.of("midnight", "red cloak", "fog", "could not see"))
                assertTrue(shot.contains(word));
            for (String word :
                    List.of("Vale", "Oren", "passenger", "returned", "Book", "r-", "Files/", "Nia", "gloves"))
                assertFalse(shot.contains(word));
        }
        try (var db = Database.open(file)) {
            db.update(
                    "INSERT INTO lore_meta VALUES(?,?)", "reveal:" + revs.get(1), "unknown until author release");
            assertTrue(LoreViews.shot(db, revs.get(1), all, List.of("red cloak")).isEmpty());
        }
    }
}
