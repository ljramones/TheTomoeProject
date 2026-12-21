package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RetrievalCliIT {
    @TempDir Path temp;
    Path db;
    private String invoke(String command, String... args) throws Exception {
        var argv = new ArrayList<>(List.of("java", "-jar", "target/tomoe.jar", "archive", command, db.toString()));
        argv.addAll(List.of(args));
        var p = new ProcessBuilder(argv).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), command + " failed");
        return out;
    }
    private JsonObject json(String command, String... args) throws Exception {
        var a = new ArrayList<>(List.of(args));
        a.addAll(List.of("--format", "json"));
        return JsonParser.parseString(invoke(command, a.toArray(String[] ::new))).getAsJsonObject();
    }
    private JsonArray results(String... args) throws Exception {
        return json("search", args).getAsJsonArray("results");
    }
    private JsonObject source(JsonArray records, int n) {
        return records.get(n).getAsJsonObject().getAsJsonArray("sources").get(0).getAsJsonObject();
    }
    @Test
    void thousandsOfHitsFitOneScreenAndEveryCitationRemainsAccessibleOffline() throws Exception {
        var root = temp.toRealPath();
        db = root.resolve("books.sqlite");
        Database.init(db, "test");
        var body = new StringBuilder("{\\rtf1\\ansi ");
        for (int n = 0; n < 2100; n++) body.append("A ferry at berth ").append(n).append(".\\par ");
        String alias = "A".repeat(85);
        for (String project : List.of(alias, "B")) {
            var pkg = RecoveryTest.fixture(root, project, body + "}");
            var binder = pkg.resolve(project + ".scrivx");
            Files.writeString(binder,
                    Files.readString(binder).replace("Gap title",
                            "Long title "
                                    + "Z".repeat(500)));
            json("add", project, pkg.toString());
            Files.move(pkg, root.resolve(project + "-offline"));
        }
        String screen = invoke("search", "ferry");
        assertEquals(13, screen.lines().count());
        assertTrue(screen.getBytes(StandardCharsets.UTF_8).length < 2000);
        assertFalse(screen.contains("berth"));
        assertEquals(2, invoke("search", "ferry", "--summary").lines().count());
        var counts = json("search", "ferry", "--summary");
        assertEquals(4200, counts.get("matchingOccurrences").getAsInt());
        assertEquals(2100, counts.get("groupedHits").getAsInt());
        assertEquals(2, counts.get("distinctDocuments").getAsInt());
        var all = results("ferry", "--all");
        var middle = results("ferry", "--limit", "1100", "--offset", "1000");
        var first = results("ferry", "--limit", "1000");
        for (int i = 0; i < all.size(); i++)
            assertEquals(all.get(i), i < 1000 ? first.get(i) : middle.get(i - 1000));
        var grouped = results("ferry", "--group", "1", "--limit", "1", "--offset", "1");
        var copy = source(grouped, 0);
        assertEquals("B", copy.get("project").getAsString());
        assertTrue(json("show", copy.get("shortReference").getAsString()).toString().contains("berth 0"));
        assertEquals(2100, json("search", "ferry").getAsJsonArray("passageGroups").size());
        assertEquals(2100,
                json("search", "ferry", "--project", "B", "--summary").get("matchingOccurrences").getAsInt());
        assertTrue(json("tokens", "--estimate").getAsJsonObject("allOccurrences").get("tokens").getAsInt() > 0);
    }
    @Test
    void rankFiltersBeforeGroupingAndFreshRevisionsReplaceStaleText() throws Exception {
        var root = temp.toRealPath();
        db = root.resolve("local.sqlite");
        Database.init(db, "test");
        Path a = RecoveryTest.fixture(root, "A", "{\\rtf1\\ansi Blue salt assay complete.\\par }");
        Path b = RecoveryTest.fixture(root, "B", "{\\rtf1\\ansi Blue salt assay complete.\\par }");
        Path c = RecoveryTest.fixture(root, "C",
                "{\\rtf1\\ansi "
                        + "Blue ".repeat(200) + "}");
        for (var p : List.of(a, b, c)) json("add", p.getFileName().toString().substring(0, 1), p.toString());
        String query = "\"blue salt\" assay";
        var ranked = json("retrieve", query, "--explain");
        var first = ranked.getAsJsonArray("results").get(0).getAsJsonObject();
        assertEquals(2, first.get("copies").getAsInt());
        assertEquals(1, ranked.get("groups").getAsInt());
        assertTrue(first.has("why"));
        assertEquals("A",
                json("retrieve", "blue salt assay")
                        .getAsJsonArray("results")
                        .get(0)
                        .getAsJsonObject()
                        .get("project")
                        .getAsString());
        var filtered = new Discovery.Filters(null, null, "primary", null);
        try (var archive = Database.open(db)) {
            String id = (String) archive.scalar("SELECT occurrence FROM current_file WHERE alias='B'");
            new Discovery(archive).label(id, "--add", "authorial-knowledge");
            var allowed = Retrieval.rank(archive, Retrieval.Query.of(query), filtered, true);
            assertEquals(1, allowed.groups().getFirst().sources().size());
            assertEquals("A", allowed.groups().getFirst().best().span().document().source.project());
            assertEquals(2,
                    Retrieval.rank(archive, Retrieval.Query.of(query), filtered, false)
                            .groups()
                            .getFirst()
                            .sources()
                            .size());
            assertEquals(1,
                    Retrieval
                            .rank(archive, Retrieval.Query.of(query),
                                    new Discovery.Filters(null, null, null, "authorial-knowledge"), false)
                            .groups()
                            .size());
        }
        var old = first.get("reference").getAsString();
        var before = json("tokens", "--estimate").getAsJsonObject("allOccurrences").get("tokens").getAsLong();
        Files.writeString(a.resolve("Files/Data/shared/content.rtf"),
                "{\\rtf1\\ansi \\u19990?\\u30028? revised assay now contains several new details.}");
        json("refresh", "A");
        assertFalse(json("show", old).get("current").getAsBoolean());
        assertEquals(0, json("retrieve", query, "--project", "A").get("groups").getAsInt());
        assertEquals(1, json("retrieve", "世界", "--project", "A").get("groups").getAsInt());
        assertNotEquals(
                before, json("tokens", "--estimate").getAsJsonObject("allOccurrences").get("tokens").getAsLong());
    }
    @Test
    void zeroHitsStillReportIncompleteCoverage() throws Exception {
        var root = temp.toRealPath();
        db = root.resolve("partial.sqlite");
        Database.init(db, "test");
        Path p = RecoveryTest.fixture(root, "Gap", "{\\rtf1\\ansi\\itap2 nested}");
        try (var archive = Database.open(db)) {
            new Importer(archive).add("G", p);
        }
        var summary = json("search", "absent", "--summary");
        assertEquals(0, summary.get("matchingOccurrences").getAsInt());
        assertEquals(1, summary.getAsJsonObject("coverage").get("affectedFiles").getAsInt());
        assertEquals(0, json("retrieve", "absent").get("groups").getAsInt());
    }
}
