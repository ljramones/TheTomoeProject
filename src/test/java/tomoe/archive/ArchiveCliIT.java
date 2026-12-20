package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchiveCliIT {
    @TempDir Path temp;

    private static JsonObject run(int expected, String command, Path db, Object... args) throws Exception {
        var argv = new ArrayList<>(List.of("java", "-jar", "target/tomoe.jar", "archive", command, db.toString()));
        for (Object arg : args) argv.add(arg.toString());
        argv.addAll(List.of("--format", "json"));
        var proc = new ProcessBuilder(argv).start();
        String out = new String(proc.getInputStream().readAllBytes());
        String err = new String(proc.getErrorStream().readAllBytes());
        assertEquals(expected, proc.waitFor(), command + " " + err + " " + out);
        return out.isBlank() ? new JsonObject() : JsonParser.parseString(out).getAsJsonObject();
    }

    @Test
    void packagedUpgradePreservesLegacyCitationsAndLabelsAcrossAnInterruptedRefresh() throws Exception {
        Path root = temp.toRealPath(), file = root.resolve("archive.sqlite");
        String row = "{\\rtf1\\ansi\\trowd\\clmgf\\cellx40\\clmrg\\cellx80 ";
        Path a = RecoveryTest.fixture(root, "Left", row + "amber\\cell\\cell\\row}");
        Path b = RecoveryTest.fixture(root, "Right", row + "blue\\cell uncertain\\cell\\row}");
        Database.init(file, "test");
        String occurrence, legacy, other;
        try (var db = Database.open(file)) {
            var old = new Importer(db, tomoe.ArchiveSource.LEGACY, (f,e) ->
                    new tomoe.ArchiveSource.Result("unsupported", "Merged RTF table cells.", null));
            old.add("A", a);
            old.add("B", b);
            occurrence = (String) db.scalar("SELECT occurrence FROM current_file WHERE alias='A'");
            legacy = (String) db.scalar("SELECT revision FROM current_file WHERE alias='A'");
            other = (String) db.scalar("SELECT revision FROM current_file WHERE alias='B'");
            new Discovery(db).label(occurrence, "--add", "research");
            db.execute("CREATE TRIGGER interrupt BEFORE UPDATE OF head ON occurrence BEGIN SELECT raise(ABORT,'interrupted'); END");
        }
        assertFalse(run(2, "refresh", file, "A").get("published").getAsBoolean());
        try (var db = Database.open(file)) {
            assertEquals(2, db.number("SELECT count(*) FROM revision"));
            assertEquals(0, db.number("SELECT count(*) FROM payload"));
            db.execute("DROP TRIGGER interrupt");
        }
        assertEquals(1, run(0, "refresh", file, "A").get("evaluated").getAsInt());
        var hit = firstSource(run(0, "search", file, "amber", "--label", "research"));
        assertEquals(occurrence, hit.get("occurrence").getAsString());
        assertEquals("1:1,1@1,2", hit.getAsJsonArray("tableCells").get(0).getAsString());
        assertFalse(run(0, "show", file, legacy + ":title").get("current").getAsBoolean());
        assertTrue(run(0, "show", file, other + ":title").get("current").getAsBoolean());
        assertEquals(0, run(0, "search", file, "1:1,1").getAsJsonArray("passageGroups").size());
        assertEquals(1, run(1, "refresh", file, "B").get("unresolved").getAsInt());
        assertEquals(0, run(1, "refresh", file, "B").get("evaluated").getAsInt());
        assertEquals(0, run(0, "refresh", file, "A").get("revisionsAdded").getAsInt());
    }

    private Path copy(String alias) throws Exception {
        Path source = Path.of("examples/archive/Ferry" + alias + ".scriv"),
             dest = temp.toRealPath().resolve(source.getFileName());
        try (var walk = Files.walk(source)) {
            for (Path entry : walk.toList()) {
                Path file = dest.resolve(source.relativize(entry));
                if (Files.isDirectory(entry))
                    Files.createDirectories(file);
                else
                    Files.copy(entry, file);
            }
        }
        return dest;
    }

    private static JsonObject firstSource(JsonObject search) {
        return search.getAsJsonArray("passageGroups")
                .get(0)
                .getAsJsonObject()
                .getAsJsonArray("sources")
                .get(0)
                .getAsJsonObject();
    }

    @Test
    void revisionsLabelsOfflineSearchAndBackupAcrossProcesses() throws Exception {
        Path root = temp.toRealPath(), db = root.resolve("demo.sqlite"), alt = root.resolve("other.sqlite"),
             a = copy("A"), b = copy("B");
        Path binder = a.resolve("FerryA.scrivx"), body = a.resolve("Files/Data/ferry-note/content.txt");
        run(0, "init", db, "--universe", "demo");
        run(2, "init", db, "--universe", "replacement");
        run(2, "init", a.resolve("inside.sqlite"), "--universe", "bad");
        run(0, "add", db, "A", binder);
        run(2, "add", db, "Again", a);
        run(2, "add", db, "A", b);
        run(0, "add", db, "B", b);
        var found = run(0, "search", db, "WINTER FERRY");
        var groups = found.getAsJsonArray("passageGroups");
        assertEquals(3, groups.size());
        assertEquals(2, groups.get(0).getAsJsonObject().get("count").getAsInt());
        assertFalse(found.toString().contains("leaves at noon"));
        var source = firstSource(found);
        String ref = source.get("reference").getAsString(), id = source.get("occurrence").getAsString();
        run(0, "init", alt, "--universe", "unrelated");
        assertEquals(0, run(0, "search", alt, "winter ferry").getAsJsonArray("passageGroups").size());
        run(2, "show", alt, ref);
        run(0, "label", db, id, "--add", "planning");
        run(0, "label", db, id, "--add", "worldbuilding");
        assertEquals(2, run(0, "label", db, id).getAsJsonArray("labels").size());
        assertEquals(1, run(0, "search", db, "--label", "planning").getAsJsonArray("titles").size());
        assertEquals(0,
                run(0, "search", db, "winter ferry", "--project", "B", "--label", "planning")
                        .getAsJsonArray("passageGroups")
                        .size());
        assertEquals(2,
                run(0, "search", db, "winter ferry", "--label", "unclassified")
                        .getAsJsonArray("passageGroups")
                        .size());
        Files.writeString(binder,
                Files.readString(binder)
                        .replace("ResearchFolder", "Folder")
                        .replace("Field book", "New parent")
                        .replace("Harbor timetable", "Été – North")
                        .replace("<Children>",
                                "<Children><BinderItem ID='extra' Type='Folder'><Title>Empty "
                                + "folder</Title><Children>")
                        .replace("</Children></BinderItem>", "</Children></BinderItem></Children></BinderItem>"));
        Files.writeString(body, "The winter ferry leaves at dusk.\nA second revised paragraph.");
        assertEquals(1, run(0, "refresh", db, "A").get("changed").getAsInt());
        var newHit = firstSource(run(
                0, "search", db, "winter ferry", "--label", "planning", "--branch", "other", "--role", "body"));
        assertEquals(id, newHit.get("occurrence").getAsString());
        assertNotEquals(ref, newHit.get("reference").getAsString());
        var before = run(0, "show", db, ref);
        assertFalse(before.get("current").getAsBoolean());
        assertTrue(before.toString().contains("at noon"));
        assertTrue(before.toString().contains("Field book"));
        assertTrue(run(0, "show", db, newHit.get("reference").getAsString()).toString().contains("at dusk"));
        var title = run(0, "search", db, "ÉTÉ").getAsJsonArray("titles");
        assertEquals(1, title.size());
        var folder = run(0, "search", db, "empty folder").getAsJsonArray("titles").get(0).getAsJsonObject();
        assertFalse(run(0, "show", db, folder.get("reference").getAsString()).get("bodyAvailable").getAsBoolean());
        assertEquals(0, run(0, "refresh", db, "A").get("revisionsAdded").getAsInt());
        Files.move(a, root.resolve("offline"));
        assertEquals(1, run(0, "search", db, "at dusk").getAsJsonArray("passageGroups").size());
        assertFalse(run(2, "refresh", db, "A").get("published").getAsBoolean());
        run(2, "backup", db, b.resolve("forbidden.sqlite"));
        Path backup = root.resolve("backup.sqlite"), export = root.resolve("labels.json");
        run(2, "backup", db, db.resolveSibling(db.getFileName() + "-wal"));
        run(0, "backup", db, backup);
        run(2, "backup", db, backup);
        Files.move(db, root.resolve("main-offline.sqlite"));
        assertEquals(before, run(0, "show", backup, ref));
        run(0, "export-labels", backup, export);
        assertEquals(2,
                JsonParser.parseString(Files.readString(export))
                        .getAsJsonObject()
                        .getAsJsonArray("labels")
                        .size());
        run(2, "export-labels", backup, export);
        run(0, "label", backup, id, "--remove", "planning");
        assertEquals(1, run(0, "label", backup, id).getAsJsonArray("labels").size());
    }

    @Test
    void unreadableMissingAndIncompleteEnumerationNeverPublishStaleText() throws Exception {
        Path root = temp.toRealPath(), db = root.resolve("gaps.sqlite"), a = copy("A");
        run(0, "init", db, "--universe", "demo");
        run(0, "add", db, "A", a);
        var original = firstSource(run(0, "search", db, "winter ferry"));
        Path body = a.resolve("Files/Data/ferry-note/content.txt");
        Files.write(body, new byte[] {(byte) 0xff});
        var partial = run(1, "refresh", db, "A");
        assertTrue(partial.get("published").getAsBoolean());
        assertEquals(1, partial.get("failed").getAsInt());
        var noHits = run(0, "search", db, "winter ferry");
        assertEquals(0, noHits.getAsJsonArray("passageGroups").size());
        assertEquals(1, noHits.getAsJsonObject("coverage").get("affectedFiles").getAsInt());
        assertFalse(run(0, "search", db, "harbor timetable")
                        .getAsJsonArray("titles")
                        .get(0)
                        .getAsJsonObject()
                        .get("bodyAvailable")
                        .getAsBoolean());
        assertEquals(1,
                run(0, "status", db, "--project", "A", "--reason", "utf")
                        .getAsJsonObject("coverage")
                        .getAsJsonArray("unresolved")
                        .size());
        assertEquals(0, run(1, "refresh", db, "A").get("evaluated").getAsInt());
        Path data = body.getParent().getParent(), aside = a.resolve("hold");
        Files.move(data, aside);
        assertFalse(run(2, "refresh", db, "A").get("published").getAsBoolean());
        assertEquals(1, run(0, "status", db).getAsJsonObject("coverage").get("affectedFiles").getAsInt());
        Files.move(aside, data);
        Files.delete(body);
        Files.createSymbolicLink(body, a.resolve("FerryA.scrivx"));
        var unreadable = run(1, "refresh", db, "A");
        assertEquals(1, unreadable.get("failed").getAsInt());
        var skipped = run(0, "status", db).getAsJsonObject("coverage");
        assertEquals(1, skipped.get("affectedFiles").getAsInt());
        assertEquals(2, skipped.getAsJsonObject("reasonCounts").size());
        Files.delete(body);
        Files.writeString(a.resolve("FerryA.scrivx"), "<ScrivenerProject><Binder/></ScrivenerProject>");
        assertEquals(1, run(0, "refresh", db, "A").get("missing").getAsInt());
        assertEquals(0, run(0, "status", db).getAsJsonObject("coverage").get("affectedFiles").getAsInt());
        assertFalse(run(0, "show", db, original.get("reference").getAsString()).get("current").getAsBoolean());
    }
}
