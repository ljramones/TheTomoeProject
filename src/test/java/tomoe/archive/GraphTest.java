package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class GraphTest {
    @TempDir Path temp;
    Database db;
    Path pkg;
    String ref;
    final String line =
            "Vale met Vale. Vale saw Lin. Lin is not the father of Ena. Sol said Lin was her father. Perhaps Ena "
            + "hands the bell to Lin. After the vigil Una returned the bell. Loan Return Dawn Vigil Feast Storm. "
            + "Ava lent bell to Bea. Bea gave bell to Cam. Bea gave bell to Dan.";
    @BeforeEach
    void setup() throws Exception {
        var root = temp.toRealPath();
        Database.init(root.resolve("test.sqlite"), "ferry");
        db = Database.open(root.resolve("test.sqlite"));
        pkg = RecoveryTest.fixture(root, "A", "{\\rtf1 old}");
        Files.delete(pkg.resolve("Files/Data/shared/content.rtf"));
        Files.writeString(pkg.resolve("Files/Data/shared/content.txt"), line);
        new Importer(db).add("A", pkg);
        ref = db.scalar("select revision from current_file") + ":p1";
        call("init");
    }
    @AfterEach
    void close() throws Exception {
        db.close();
    }
    JsonObject call(String op, Object... args) throws Exception {
        var q = JSON.toJsonTree(fields(args)).getAsJsonObject();
        return JSON
                .toJsonTree(
                        db.transaction(GraphCommand.WRITES.contains(op), () -> GraphCommand.execute(db, op, q)))
                .getAsJsonObject();
    }
    String anchor(String name, int pos) throws Exception {
        return call("anchor", "ref", ref, "text", name, "kind", "person", "offset", pos)
                .get("mention")
                .getAsString();
    }
    int dec(String action, String a, String b) throws Exception {
        return (b == null ? call("decision", "action", action, "a", a)
                          : call("decision", "action", action, "a", a, "b", b))
                .get("decision")
                .getAsInt();
    }
    String fact(String kind, String sub, String val, String quote, Map<?, ?> qualifiers) throws Exception {
        return call("claim", "ref", ref, "fact",
                fields("kind", kind, "subject", sub, "value", val, "qualifiers", qualifiers, "evidence",
                        List.of(fields("id", "P1", "quote", quote))))
                .get("claim")
                .getAsString();
    }
    String event(String name) throws Exception {
        String id = fact("event", name, "", name,
                fields("account", "narration", "modality", "asserted", "polarity", "positive"));
        dec("establish", id, null);
        return id;
    }
    @Test
    void linksUndoAlternativePathsDistinctRollbackAndStaleness() throws Exception {
        String a = anchor("Vale", 0), b = anchor("Vale", 9), c = anchor("Vale", 15),
               d = anchor("Lin", line.indexOf("Lin"));
        assertEquals(a, anchor("Vale", 0));
        assertEquals(call("inspect", "id", a), call("inspect", "id", a.substring(0, 12)));
        assertEquals(4, db.number("select count(*) from lore_claim"));
        assertThrows(Exception.class, () -> call("anchor", "ref", ref, "text", "Vale", "kind", "person"));
        int create = dec("create", a, null);
        assertEquals(create, dec("create", a, null));
        int ab = dec("link", a, b);
        dec("link", a, c);
        dec("link", b, c);
        call("decision", "action", "undo", "target", ab);
        var linked = call("inspect", "id", b);
        assertEquals("e-" + a.substring(2), linked.get("entity").getAsString());
        dec("reject", a, d);
        dec("defer", b, d);
        dec("distinct", a, d);
        assertThrows(IllegalArgumentException.class, () -> dec("link", c, d));
        int before = db.number("select count(*) from graph_decision");
        assertThrows(IllegalArgumentException.class, () -> call("move", "id", a, "to", d));
        assertEquals(before, db.number("select count(*) from graph_decision"));
        assertFalse(call("preview", "id", b).get("applied").getAsBoolean());
        call("move", "id", b);
        assertTrue(call("inspect", "id", b).get("entity").isJsonNull());
        assertEquals("e-" + a.substring(2), call("inspect", "id", c).get("entity").getAsString());
        var file = temp.toRealPath().resolve("restore.sqlite");
        db.backup(file);
        try (var backup = Database.open(file, false)) {
            assertEquals(call("inspect", "id", a),
                    JSON.toJsonTree(GraphCommand.execute(
                            backup, "inspect", JSON.toJsonTree(fields("id", a)).getAsJsonObject())));
        }
        Files.writeString(pkg.resolve("Files/Data/shared/content.txt"), "Vale sailed.");
        new Importer(db).refresh("A");
        assertEquals("historical", call("inspect", "id", a).get("status").getAsString());
        assertTrue(call("assess").get("staleDecisions").getAsInt() > 0);
        new Discovery(db).label(
                (String) db.scalar("select occurrence from current_file"), "--add", "authorial-knowledge");
        assertThrows(Exception.class, () -> call("inspect", "id", a));
    }
    @Test
    void mergedCellsAndSearchOffsetsResolveRepeatedSurfaces() throws Exception {
        String rtf = "{\\rtf1\\ansi \\itap1\\trowd\\clmgf\\cellx40\\clmrg\\cellx80\\cellx120 Vale\\cell\\cell "
                + "Vale\\cell\\row}";
        var table = RecoveryTest.fixture(temp.toRealPath(), "Table", rtf);
        new Importer(db).add("Table", table);
        String target = db.scalar("select revision from current_file where alias='Table'") + ":p1";
        assertThrows(Exception.class, () -> call("anchor", "ref", target, "kind", "person", "text", "Vale"));
        var first = call("anchor", "ref", target, "kind", "person", "text", "Vale", "cell", "1:1,1@1,2");
        var third = call("anchor", "ref", target, "kind", "person", "text", "Vale", "cell", "1:1,3");
        assertNotEquals(first.get("mention"), third.get("mention"));
        assertThrows(Exception.class,
                () -> call("anchor", "ref", target, "kind", "person", "text", "Vale", "cell", "1:1,2>1,1"));
        assertEquals(5, call("search", "text", "Vale", "limit", 1).get("total").getAsInt());
        assertEquals(1, call("search", "text", "Vale", "limit", 1, "offset", 4).getAsJsonArray("rows").size());
    }
    @Test
    void timelinesKeepIncomparableEventsAndQuarantineLocalIssues() throws Exception {
        String a = event("Loan"), b = event("Return"), c = event("Dawn"), d = event("Vigil"), e = event("Feast"),
               f = event("Storm");
        for (String x : List.of(a, b))
            call("decision", "action", "date", "a", x, "precision", "exact", "calendar", "river", "lo", 10, "hi",
                    10);
        call("decision", "action", "date", "a", c, "precision", "interval", "calendar", "river", "lo", 2, "hi", 5);
        call("decision", "action", "date", "a", d, "precision", "exact", "calendar", "moon", "lo", 1, "hi", 1);
        call("decision", "action", "date", "a", e, "precision", "approximate", "wording", "an age later");
        var clock = new StoryTime(new EntityGraph(db, new JsonObject()));
        assertFalse(clock.before(a, b));
        assertFalse(clock.before(d, a));
        assertTrue(clock.before(c, a));
        assertFalse(clock.before(f, a));
        int impossible = dec("before", a, c);
        clock = new StoryTime(new EntityGraph(db, new JsonObject()));
        assertTrue(clock.inconsistent.contains(a));
        assertFalse(clock.inconsistent.contains(d));
        assertFalse(clock.before(a, c));
        assertFalse(clock.issues.isEmpty());
        call("decision", "action", "undo", "target", impossible);
        dec("before", d, e);
        dec("before", e, d);
        clock = new StoryTime(new EntityGraph(db, new JsonObject()));
        assertFalse(clock.before(d, e));
        assertTrue(clock.before(c, b));
        assertFalse(clock.inconsistent.contains(f));
    }
    @Test
    void competingReturnsAndDatedPathsRequireEvidenceAtEveryHop() throws Exception {
        String a = event("Loan"), point = event("Dawn"), end = event("Feast");
        dec("before", a, point);
        dec("before", point, end);
        String[] records = {"Ava lent bell to Bea.", "Bea gave bell to Cam.", "Bea gave bell to Dan."};
        String[] people = {"Ava", "Bea", "Bea"}, recipients = {"Bea", "Cam", "Dan"};
        var ids = new ArrayList<String>();
        var items = new ArrayList<String>();
        for (int i = 0; i < 3; i++) {
            String id = fact("transfer", people[i], "bell", records[i],
                    fields("recipient", recipients[i], "account", "narration", "polarity", "positive", "modality",
                            "asserted"));
            ids.add(id);
            dec("establish", id, null);
            items.add(call("inspect", "id", id)
                            .getAsJsonObject("roles")
                            .getAsJsonObject("value")
                            .get("mention")
                            .getAsString());
            if (i > 0) {
                dec("link", items.get(0), items.get(i));
                dec("before", ids.get(0), id);
                dec("before", id, point);
            }
        }
        var dispute = call("state", "item", items.get(0), "at", point, "boundary", "after", "carry", true);
        assertEquals("disputed", dispute.get("status").getAsString());
        assertEquals(2, dispute.getAsJsonArray("possibleHolders").size());
        var first = call("inspect", "id", ids.get(0)).getAsJsonObject("roles");
        var last = call("inspect", "id", ids.get(1)).getAsJsonObject("roles");
        String from = first.getAsJsonObject("subject").get("mention").getAsString(),
               to = last.getAsJsonObject("recipient").get("mention").getAsString();
        assertTrue(call("path", "from", from, "to", to).get("total").getAsInt() > 0);
        for (String id : ids) {
            dec("starts", id, a);
            dec("ends", id, end);
        }
        assertTrue(call("path", "from", from, "to", to, "at", point).get("total").getAsInt() > 0);
        assertEquals(0, call("path", "from", from, "to", to, "at", end).get("total").getAsInt());
    }
    @Test
    void movingAnEntityAnchorKeepsItsReviewedIdentityWithTheRemainingMentions() throws Exception {
        String a = anchor("Vale", 0), b = anchor("Vale", 9), c = anchor("Vale", 15);
        dec("create", a, null);
        dec("link", a, b);
        dec("link", a, c);
        String entity = call("inspect", "id", b).get("entity").getAsString();
        assertEquals(2, call("preview", "id", a).getAsJsonArray("survivingComponentRepresentatives").size());
        assertThrows(IllegalArgumentException.class, () -> call("move", "id", a));
        call("move", "id", a, "confirmRemaining", true);
        assertTrue(call("inspect", "id", a).get("entity").isJsonNull());
        for (String member : List.of(b, c, entity))
            assertEquals(entity, call("inspect", "id", member).get("entity").getAsString());
    }
    @Test
    void universeAndNativeOwnershipDoNotJoinByName() throws Exception {
        String a = anchor("Vale", 0);
        var path = temp.toRealPath().resolve("other.sqlite");
        Database.init(path, "other");
        try (var other = Database.open(path)) {
            new Importer(other).add("A", pkg);
            GraphStore.init(other);
            String ref2 = other.scalar("select revision from current_file") + ":p1";
            var m = GraphStore.register(other,
                    JSON.toJsonTree(fields("ref", ref2, "text", "Vale", "kind", "person", "offset", 0))
                            .getAsJsonObject(),
                    true);
            assertNotEquals(a, m.get("mention"));
            assertThrows(IllegalArgumentException.class,
                    ()
                            -> GraphCommand.execute(other, "decision",
                                    JSON.toJsonTree(fields("action", "link", "a", a, "b", m.get("mention")))
                                            .getAsJsonObject()));
        }
    }
    @Test
    void expectationsAndDisclosureAreIndependentGates() throws Exception {
        String a = anchor("Vale", 0);
        db.update("update lore_window set split='pilot'");
        assertEquals(0, call("lookup", "text", "Vale").get("total").getAsInt());
        assertThrows(Exception.class, () -> call("inspect", "id", a));
        assertEquals(1, call("assess").get("eligibleSpans").getAsInt());
        int window = db.number("select id from lore_window");
        assertFalse(call("blind-source", "window", window).has("claims"));
        call("lock", "window", window, "expected", "One independently labelled fixture mention");
        assertThrows(Exception.class, () -> call("lock", "window", window, "expected", "Changed after reveal"));
        assertEquals(1, call("lookup", "text", "Vale").get("total").getAsInt());
        var scope = List.of(ref.split(":")[0]);
        assertThrows(Exception.class, () -> call("lookup", "text", "Vale", "scope", scope));
        int grant = call("decision", "action", "permit", "ref", ref).get("decision").getAsInt();
        assertEquals(1, call("lookup", "text", "Vale", "scope", scope).get("total").getAsInt());
        call("decision", "action", "undo", "target", grant);
        assertThrows(Exception.class, () -> call("lookup", "text", "Vale", "scope", scope));
    }
    @Test
    void identicalWordsContradictoryAccountsAndRelinkingStayIndependent() throws Exception {
        String quote = "Lin is not the father of Ena.";
        String negative = fact("parent_of", "Lin", "Ena", quote,
                fields("account", "narration", "polarity", "negative", "modality", "asserted"));
        // Deliberately wrong positive reading of the very same evidence. Even explicit decisions can conflict.
        String positive = fact("parent_of", "Lin", "Ena", quote,
                fields("account", "narration", "polarity", "positive", "modality", "asserted"));
        dec("establish", positive, null);
        dec("establish", negative, null);
        for (String id : List.of(negative, positive))
            assertEquals("disputed", call("inspect", "id", id).get("status").getAsString());
        String left = anchor("Vale", 0), right = anchor("Vale", 9);
        var original = call("inspect", "id", negative);
        String subject = original.getAsJsonObject("roles").getAsJsonObject("subject").get("mention").getAsString();
        dec("link", subject, left);
        var previous = call("inspect", "id", negative);
        call("move", "id", subject, "to", right);
        var corrected = call("inspect", "id", negative);
        assertEquals(previous.get("original"), corrected.get("original"));
        assertNotEquals(previous.get("roles"), corrected.get("roles"));
        assertEquals(
                previous.getAsJsonObject("roles").get("value"), corrected.getAsJsonObject("roles").get("value"));
    }
    @Test
    void accountsPlansRolesAndNegativeRelationsRemainSeparate() throws Exception {
        String speech = fact("parent_of", "Lin", "Sol", "Sol said Lin was her father.",
                fields("account", "speech", "holder", "Sol", "polarity", "positive", "modality", "asserted"));
        String negative = fact("parent_of", "Lin", "Ena", "Lin is not the father of Ena.",
                fields("account", "narration", "polarity", "negative", "modality", "asserted"));
        String proposed = fact("transfer", "Ena", "bell", "Perhaps Ena hands the bell to Lin.",
                fields("recipient", "Lin", "modality", "possible", "account", "plan"));
        String witness = fact("observation", "Sol", "Lin", "Sol said Lin was her father.", Map.of());
        String participation =
                fact("participated_in", "Una", "vigil", "After the vigil Una returned the bell.", Map.of());
        for (String id : List.of(speech, proposed, witness, participation))
            assertThrows(IllegalArgumentException.class, () -> dec("establish", id, null));
        assertEquals("unresolved", call("inspect", "id", witness).get("status").getAsString());
        assertEquals("attributed", call("inspect", "id", speech).get("status").getAsString());
        dec("establish", negative, null);
        var r = call("inspect", "id", negative);
        String lin = r.getAsJsonObject("roles").getAsJsonObject("subject").get("mention").getAsString();
        String ena = r.getAsJsonObject("roles").getAsJsonObject("value").get("mention").getAsString();
        assertEquals("child_of",
                call("relations", "id", ena)
                        .getAsJsonArray("rows")
                        .get(0)
                        .getAsJsonObject()
                        .get("display")
                        .getAsString());
        assertEquals(0, call("path", "from", lin, "to", ena).get("total").getAsInt());
    }
}
