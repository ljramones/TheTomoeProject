package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.ContinuityCommand.object;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EditorialTest {
    @TempDir Path temp;
    EditorialPacket.Piece piece(String id, String text) {
        return new EditorialPacket.Piece(id, "source:" + id, "source", 1, text);
    }
    EditorialPacket.Manifest manifest() {
        return new EditorialPacket.Manifest("v", "run", "u", "", "", "", "", "", "scope", "none", "test",
                List.of(piece("D001", "A message arrived."), piece("D002", "Uma read it.")),
                List.of(piece("R001", "Eli raised Uma."), piece("R003", "A letter remained sealed.")),
                Map.of("F", new EditorialPacket.Packet("aaaaaaaaaaaa", "", List.of("R001", "R003"), 0, 0, 0, 0)),
                0, Map.of(), "", List.of());
    }
    String reply(String anchor, String evidence) {
        return "Request: aaaaaaaaaaaa\n## Who knew?\nDraft: " + anchor + "\nEvidence: " + evidence
                + ("\nType: question\nTension: The letter seems unopened.\nAlternative: A second letter might "
                        + "exist.");
    }
    EditorialAnswer.Parsed parse(String text) {
        return EditorialAnswer.parse(text, manifest(), "F", false);
    }
    @Test
    void rangesAreResolvedWithinTheArmAndSelfMatchesCannotSupportTheirOwnSpan() {
        assertEquals("leads", parse(reply("D001", "D002, R001")).status());
        assertEquals("outside this packet", parse(reply("D001", "[R001] to [R003]")).quarantine().getFirst());
        assertEquals("wording at a different location",
                parse(reply("D001", "[R003] Eli raised Uma.")).quarantine().getFirst());
        assertEquals("outside this packet", parse(reply("D001", "R001–R003")).quarantine().getFirst());
        assertEquals("self-corroboration", parse(reply("D001-D002", "D002")).quarantine().getFirst());
        assertEquals(List.of("R003"), parse(reply("D001-D002", "D002, R003")).leads().getFirst().evidence());
        assertEquals("quarantined", parse(reply("D001", "R003") + " A \"fabricated quote\".").status());
    }
    @Test
    void absentAnswerAndMissingIdentityAreDifferentFromAnExplicitAbstention() {
        assertEquals("unparseable", parse("").status());
        assertEquals("unparseable", parse("No supported concern.").status());
        assertEquals("abstained", parse("Request: aaaaaaaaaaaa\nNo supported concern.").status());
        assertThrows(IllegalArgumentException.class,
                () -> parse(reply("D001", "R001").replace("aaaaaaaaaaaa", "bbbbbbbbbbbb")));
    }
    @Test
    void duplicateAndContraryReadingsPreserveJavaPriorityAndAlternatives() {
        var v = new EditorialReport.View(manifest());
        var lead = parse(reply("D001", "R003")).leads().getFirst();
        v.cards.add(new EditorialReport.Card(EditorialReport.family(lead), "Check this", lead.affected(),
                lead.evidence(),
                new EditorialReport.Reading(
                        "Java", "Who knew?", "The letter seems unopened.", "Unknown.", null, "Check this")));
        v.add(lead, "Compact reading");
        v.add(new EditorialAnswer.Lead("Who knew?", "D001", lead.evidence(), "question",
                      "The letter seems unopened.", "A different reader might already know.", null,
                      lead.affected()),
                "Full reading");
        assertEquals(1, v.cards.size());
        assertEquals(3, v.cards.getFirst().readings.size());
        assertTrue(v.cards.getFirst().hybrid());
        assertEquals("Check this", v.cards.getFirst().priority);
    }
    @Test
    void kinshipTestimonyAndUpbringingRemainSeparateFromEstablishedOppositeStates() throws Exception {
        var fixture = new ContinuityTest();
        fixture.temp = temp;
        fixture.setup();
        try (var db = fixture.db) {
            Files.writeString(fixture.draft, "Paz opened the ledger beside the mirror.");
            String[] rows = {"At noon the mirror was bright.", "At noon the mirror was not bright.",
                    "Uma told Paz that Eli was not her father.", "Paz repeated that Eli was not Uma’s father.",
                    "The record says Eli raised Uma."};
            String rev = fixture.revision(1, rows);
            GraphStore.init(db);
            var claims = new ArrayList<Map<String, Object>>();
            var refs = new ArrayList<EditorialPacket.Piece>();
            for (int i = 0; i < rows.length; i++) {
                String ref = rev + ":p" + (i + 1);
                var qualifiers = new TreeMap<String, String>();
                qualifiers.put("account", i < 2 ? "narration" : i < 4 ? "speech" : "reference");
                qualifiers.put("modality", "asserted");
                qualifiers.put("polarity", i == 0 || i == 4 ? "positive" : "negative");
                if (i < 2)
                    qualifiers.put("time", "noon");
                if (i == 2 || i == 3)
                    qualifiers.put("holder", i == 2 ? "Uma" : "Paz");
                var fact = object("kind",
                        i < 2 ? "visible_state"
                                : i < 4 ? "parent_of"
                                        : "raised",
                        "subject", i < 2 ? "mirror" : "Eli", "value", i < 2 ? "bright" : "Uma", "qualifiers",
                        qualifiers, "evidence", List.of(fields("id", "P1", "quote", rows[i])));
                var c = GraphStore.register(db, object("ref", ref, "fact", fact), false);
                if (i < 2)
                    GraphCommand.execute(db, "decision", object("action", "establish", "a", c.get("claim")));
                claims.add(c);
                refs.add(new EditorialPacket.Piece("R%03d".formatted(i + 1), ref, rev, i + 1, rows[i]));
            }
            GraphCommand.execute(db, "decision",
                    object("action", "link", "a", claims.get(0).get("mention"), "b",
                            claims.get(1).get("mention")));
            var src = new ContinuitySource(db, fixture.req, temp, false);
            var entries = EditorialContext.collect(src, refs, true);
            assertEquals(5, entries.size());
            assertEquals(2, entries.stream().filter(EditorialContext.Entry::established).count());
            assertEquals(2, entries.stream().filter(e -> e.opposed().size() == 1).count());
            assertTrue(entries.stream()
                            .filter(e -> Set.of("parent_of", "raised").contains(e.relation()))
                            .allMatch(e -> !e.established() && e.opposed().isEmpty()));
            assertEquals(1, EditorialContext.collect(src, List.of(refs.getLast()), true).size());
        }
    }
}
