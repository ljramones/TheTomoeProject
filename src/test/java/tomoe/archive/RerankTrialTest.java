package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.Retrieval.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RerankTrialTest {
    @TempDir Path temp;
    static final TokenCounter COUNTER = new TokenCounter() {
        public int count(String s) {
            return s.length();
        }
        public String identity() {
            return "character fixture";
        }
        public boolean exact() {
            return true;
        }
    };
    private Group group(int i, String project) {
        var d = new Document(new Source(project, "o-" + i, "r-" + String.format("%08x", i), "title", "p" + i,
                                     "research", "primary"),
                "Ferry entry " + i + " carries cargo.");
        var span = new Span(d, 0, 0);
        return new Group(new Candidate(span, span, new Score(1, 1, true, 1, false)), List.of(span));
    }
    @Test
    void cutoffAndBreadthAreIndependentAndDiversityOnlyChangesMembership() throws Exception {
        var groups = new ArrayList<Group>();
        for (int i = 1; i <= 24; i++) groups.add(group(i, i == 24 ? "B" : "A"));
        var r = new Ranked(Query.of("ferry"), groups, 24, fields("affectedFiles", 0, "inventoryWarnings", 0));
        var base = new RerankPool(groups, false);
        var diverse = new RerankPool(groups, true);
        assertEquals(12, base.entries.size());
        assertEquals(12, diverse.entries.size());
        assertFalse(base.groups(base.ids()).contains(groups.getLast()));
        assertTrue(diverse.groups(diverse.ids()).contains(groups.getLast()));
        var decisions = new ArrayList<String>();
        var p = EvidencePacket.select(r, groups, COUNTER, 8000, false, false, decisions);
        assertEquals(4, p.preview().get("selectedSpans"));
        assertEquals("evidence breadth limit", decisions.get(23));
        assertEquals(p.markdown(), EvidencePacket.select(r, groups, COUNTER, 2000, false).markdown());
        assertEquals(p.markdown(), EvidencePacket.select(r, groups, COUNTER, 8000, false, true, null).markdown());
        assertNotEquals(base.input("ferry", "Find cargo", false), base.input("ferry", "Find cargo", true));
    }
    @Test
    void hiddenDuplicatesNeighborsTitlesAndUnknownRevisionsCannotReachProductionPrompts() throws Exception {
        var root = temp.toRealPath();
        var path = root.resolve("db.sqlite");
        Database.init(path, "fixture");
        try (var db = Database.open(path)) {
            for (String book : List.of("allowed", "hidden", "unknown")) {
                var body = book.equals("hidden") ? "Shared ferry note.\\par Her identity is private."
                                                 : "Shared ferry note.";
                var pkg = RecoveryTest.fixture(root, book, "{\\rtf1\\ansi " + body + "}");
                if (!book.equals("allowed")) {
                    var binder = pkg.resolve(book + ".scrivx");
                    Files.writeString(binder, Files.readString(binder).replace("Gap title", "SECRET TITLE"));
                }
                new Importer(db).add(book, pkg);
            }
            var rows = db.rows("SELECT alias,occurrence,revision FROM current_file");
            var disclosed = new HashSet<String>();
            var excluded = new HashSet<String>();
            for (var row : rows) {
                String book = str(row, "alias"), rev = str(row, "revision");
                if (!book.equals("unknown")) disclosed.add(rev);
                if (!book.equals("allowed")) excluded.add(rev);
                if (book.equals("hidden"))
                    new Discovery(db).label(str(row, "occurrence"), "--add", "authorial-knowledge");
            }
            var filters = new Discovery.Filters(null, null, null, null);
            var q = Query.of("ferry");
            var r = Retrieval.rank(db, q, filters, true, disclosed);
            assertEquals(1, r.eligibleDocuments());
            var p = new RerankPool(r.groups(), false);
            var input = p.input("ferry", "Prepare a scene", false);
            assertTrue(input.contains("Shared ferry note."));
            assertFalse(input.contains("identity"));
            assertFalse(input.contains("SECRET"));
            assertFalse(input.contains("r-"));
            assertTrue(p.entries.stream()
                            .flatMap(e -> e.group().sources().stream())
                            .noneMatch(s -> excluded.contains(s.document().source.revision())));
            assertTrue(Retrieval.rank(db, q, filters, true, Set.of()).groups().isEmpty());
            assertEquals(2, Retrieval.rank(db, q, filters, true, null).eligibleDocuments());
        }
    }
    @Test
    void privateDiagnosticNeverNeedsAModel() throws Exception {
        var root = temp.toRealPath();
        var path = root.resolve("db.sqlite");
        Database.init(path, "fixture");
        try (var db = Database.open(path)) {
            var pkg = RecoveryTest.fixture(root, "A", "{\\rtf1\\ansi Winter ferry crossing.}");
            new Importer(db).add("A", pkg);
            var revision = (String) db.scalar("SELECT revision FROM current_file");
            var rubric = root.resolve("cases.json");
            Files.writeString(rubric,
                    JSON.toJson(List.of(fields("family", "research", "query", "ferry", "task", "Find the crossing",
                            "required", List.of(List.of(revision + ":p1")), "misleading", List.of()))));
            var reports = Path.of("workfiles/reports");
            Files.createDirectories(reports);
            var dest = reports.resolve("test-" + UUID.randomUUID() + ".json");
            try {
                String preview =
                        JSON.toJson(RerankTrial.run(db, rubric, dest, COUNTER, "java", true, false, false));
                assertFalse(preview.contains(revision));
                assertFalse(preview.contains("ferry"));
                var detail = Files.readString(dest);
                assertTrue(detail.contains(revision));
                assertFalse(detail.contains("Winter ferry crossing"));
                assertTrue(detail.contains("admitted"));
            } finally {
                Files.deleteIfExists(dest);
            }
        }
    }
}
