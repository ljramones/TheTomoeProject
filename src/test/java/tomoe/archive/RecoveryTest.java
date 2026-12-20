package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tomoe.ArchiveSource;
import tomoe.TextContent;

class RecoveryTest {
    @TempDir Path temp;

    static Path fixture(Path root, String name, String rtf) throws Exception {
        Path project = root.resolve(name + ".scriv");
        Path file = project.resolve("Files/Data/shared/content.rtf");
        Files.createDirectories(file.getParent());
        Files.writeString(file, rtf);
        Files.writeString(project.resolve(name + ".scrivx"),
                "<ScrivenerProject><Binder><BinderItem ID='shared' Type='Text'><Title>Gap "
                + "title</Title></BinderItem></Binder></ScrivenerProject>");
        return project;
    }

    @Test
    void independentFailuresUpgradeAndRollbackKeepOccurrenceEvidence() throws Exception {
        Path root = temp.toRealPath(), archive = root.resolve("test.sqlite");
        Path a = fixture(root, "One", "{\\rtf1\\ansi\\itap2 nested}");
        Path b = fixture(root, "Two", "{\\rtf1\\ansi\\trowd\\clmgf merged}");
        Database.init(archive, "demo");
        String old, occurrence;
        try (var db = Database.open(archive)) {
            var importer = new Importer(db);
            assertEquals(1, importer.add("A", a).unresolved());
            assertEquals(1, importer.add("B", b).unresolved());
            var rows = db.rows("SELECT * FROM current_file ORDER BY alias");
            assertEquals(rows.get(0).get("path"), rows.get(1).get("path"));
            assertNotEquals(rows.get(0).get("reasons"), rows.get(1).get("reasons"));
            old = Database.str(rows.getFirst(), "revision");
            occurrence = Database.str(rows.getFirst(), "occurrence");
            new Discovery(db).label(occurrence, "--add", "research");
        }
        try (var db = Database.open(archive)) {
            var same = new Importer(
                    db, ArchiveSource.VERSION, (f, e) -> { throw new AssertionError("unexpected decode"); });
            for (String alias : new String[] {"A", "B"}) assertEquals(1, same.refresh(alias).cached());
            var upgrade = new Importer(db, "test-v2", (f, e) -> {
                var result = e.decode().get();
                return result.reason().contains("Nested")
                        ? new ArchiveSource.Result("extracted", null, TextContent.of("Recovered ferry"))
                        : result;
            });
            assertEquals(0, upgrade.refresh("A").unresolved());
            assertEquals(1, upgrade.refresh("B").unresolved());
            assertEquals(0, upgrade.refresh("A").revisionsAdded());
            assertEquals("extracted", db.scalar("SELECT status FROM current_file WHERE occurrence=?", occurrence));
            assertEquals("unsupported", db.scalar("SELECT status FROM revision WHERE id=?", old));
            assertEquals(1, db.number("SELECT count(*) FROM label WHERE occurrence=?", occurrence));
            assertEquals(1, db.number("SELECT count(*) FROM paragraph WHERE folded='recovered ferry'"));
            assertEquals(2, db.number("SELECT count(*) FROM occurrence"));
            int revisions = db.number("SELECT count(*) FROM revision");
            // Abort after the new revision was inserted but before the project head can advance.
            db.execute("CREATE TEMP TRIGGER crash BEFORE UPDATE OF head ON occurrence BEGIN SELECT "
                       + "raise(ABORT,'simulated interruption'); END");
            Files.writeString(a.resolve("Files/Data/shared/content.rtf"), "{\\rtf1 changed}");
            assertThrows(Exception.class, () -> new Importer(db).refresh("A"));
            assertEquals(revisions, db.number("SELECT count(*) FROM revision"));
            assertEquals("test-v2", db.scalar("SELECT version FROM current_file WHERE alias='A'"));
            assertEquals(0, db.number("SELECT count(*) FROM payload WHERE raw='changed'"));
        }
    }

    @Test
    void conflictingOwnersNeverInheritTheOriginalLabels() throws Exception {
        Path root = temp.toRealPath(), archive = root.resolve("ownership.sqlite");
        Path a = fixture(root, "Owners", "{\\rtf1 heading}");
        Path binder = a.resolve("Owners.scrivx");
        String original = Files.readString(binder);
        Database.init(archive, "demo");
        try (var db = Database.open(archive)) {
            var importer = new Importer(db);
            var discovery = new Discovery(db);
            importer.add("A", a);
            String unique = (String) db.scalar("SELECT occurrence FROM current_file");
            discovery.label(unique, "--add", "planning");
            Files.writeString(binder,
                    original.replace("</Binder>",
                            "<BinderItem ID='shared' Type='Text'><Title>Second "
                            + "candidate</Title></BinderItem></Binder>"));
            assertEquals(1, importer.refresh("A").unresolved());
            String ambiguous = (String) db.scalar("SELECT occurrence FROM current_file");
            assertNotEquals(unique, ambiguous);
            assertEquals("ambiguous", db.scalar("SELECT status FROM current_file"));
            assertEquals(0, db.number("SELECT count(*) FROM label WHERE occurrence=?", ambiguous));
            assertThrows(IllegalArgumentException.class, () -> discovery.label(ambiguous, "--add", "research"));
            Files.writeString(binder, original);
            assertEquals(0, importer.refresh("A").unresolved());
            assertEquals(unique, db.scalar("SELECT occurrence FROM current_file"));
            assertEquals(1, db.number("SELECT count(*) FROM current_file JOIN label USING(occurrence)"));
        }
    }

    @Test
    void tableAndFontStructureSurviveStorageAndColumnChanges() throws Exception {
        Path root = temp.toRealPath(), archive = root.resolve("table.sqlite");
        String header = "{\\rtf1\\ansi{\\fonttbl{\\f0\\fcharset0 West;}{\\f1\\fcharset128 East;}}";
        String row = "\\trowd\\cellx100\\cellx200\\cellx300 ";
        Path a = fixture(root, "Table", header + row + "\\f1 \\'82\\'a0\\par North\\cell\\cell South\\cell\\row}");
        String expected = "\ufdd0あ\nNorth\ufdd1\ufdd1South\ufdd1\ufdd2\n";
        Database.init(archive, "demo");
        try (var db = Database.open(archive)) {
            new Importer(db).add("A", a);
        }
        try (var db = Database.open(archive)) {
            assertEquals(expected, db.scalar("SELECT raw FROM payload"));
            var queries = new Discovery(db);
            var filters = new Discovery.Filters(null, null, null, null);
            assertTrue(
                    Database.JSON.toJson(queries.search("North South", filters)).contains("\"passageGroups\":[]"));
            Files.writeString(a.resolve("Files/Data/shared/content.rtf"),
                    header + row + "\\cell\\f1 \\'82\\'a0\\par North\\cell South\\cell\\row}");
            assertEquals(1, new Importer(db).refresh("A").changed());
            assertEquals(2, db.number("SELECT count(DISTINCT normalized) FROM payload"));
            assertEquals(expected, db.scalar("SELECT raw FROM payload ORDER BY id LIMIT 1"));
        }
    }
}
