package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.ContinuityReview.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

class ContinuityTest {
    @Test
    void aKnownDerivativeCannotSupportTheDraft() throws Exception {
        String ref = revision(4, "Neri gave the copper bowl to Aro.") + ":p1";
        assertFalse(review("Neri used the copper bowl.").cards.isEmpty());
        req.add("dependentParagraphs", JSON.toJsonTree(List.of(ref)));
        assertTrue(review("Neri used the copper bowl.").cards.isEmpty());
    }
    @Test
    void wrappedMarkdownAndRepeatedTextRetainOriginalPositions() throws Exception {
        String opening = "The sealed box held three keys.";
        String change = "Dori took four keys\r\nfrom the box.";
        var r = review("# Inventory\r\n\r\n" + opening + "\r\n" + change + "\r\n\r\n" + opening + " " + change);
        assertEquals(2, r.cards.size());
        assertEquals(change, r.cards.getFirst().anchor().text());
        assertEquals(4, r.cards.getFirst().anchor().line());
        assertNotEquals(r.cards.getFirst().key(), r.cards.getLast().key());
    }
    @TempDir Path temp;
    Database db;
    JsonObject req;
    Path draft;
    @BeforeEach
    void setup() throws Exception {
        temp = temp.toRealPath();
        Database.init(temp.resolve("test.sqlite"), "invented");
        db = Database.open(temp.resolve("test.sqlite"));
        db.update("insert into project(id,alias,root,source) values(1,'A',?,'synthetic')", temp.toString());
        db.update("insert into binder values('binder',1,'{}')");
        draft = temp.resolve("draft.md");
        req = ContinuityCommand.object("project", "A", "universe", db.scalar("select uuid from archive"),
                "audience", "author", "draft", draft.toString());
    }
    @AfterEach
    void close() throws Exception {
        if (db != null)
            db.close();
    }
    ContinuityReview review(String text) throws Exception {
        Files.writeString(draft, text);
        var r = new ContinuityReview(new ContinuitySource(db, req, temp, false));
        ContinuityProse.run(r);
        r.finish();
        return r;
    }
    String revision(int n, String... paragraphs) throws Exception {
        String rev = String.format("r-%08d", n), occ = "o-" + n;
        db.update("insert into occurrence values(?,1,?,null,1)", occ, "item-" + n);
        db.update("insert into payload values(?,?,?,?,?)", n, "digest-" + n, "", "", 1);
        for (int i = 0; i < paragraphs.length; i++)
            db.update("insert into paragraph values(?,?,?,?,1)", n, i + 1, paragraphs[i], paragraphs[i]);
        db.update("insert into revision "
                        + "values(?,?,null,'1','binder',?,'x','manuscript','primary','txt','readable','extracted',"
                          + "null,'"
                        + "[]','Item','item',?)",
                rev, occ,
                JSON.toJson(new Importer.Trail("binder", "manuscript",
                        List.of(new Importer.Node(n, "id" + n, n, "Item", "Text")), List.of(n))),
                n);
        db.update("update occurrence set head=? where id=?", rev, occ);
        return rev;
    }
    @Test
    void arithmeticUsesBoundedSetAndResupply() throws Exception {
        String open = "The sealed pouch started with five amber beads. ";
        var conflict = review(open + "Dara withdrew six amber beads from the pouch.");
        assertEquals(List.of("Contradiction"), conflict.cards.stream().map(Card::priority).toList());
        assertTrue(review(
                open + "Dara added two amber beads to the pouch. Dara withdrew six amber beads from the pouch.")
                        .cards.isEmpty());
        assertEquals("Check this",
                review(open.replace("sealed", "open") + "Dara removed six amber beads from the pouch.")
                        .cards.getFirst()
                        .priority());
        for (String ignored : List.of("Dara withdrew six bronze beads from the pouch.",
                     "Dara withdrew six amber beads from the box.",
                     "Several days passed. Dara withdrew six amber beads from the pouch.",
                     "Three opponents were disabled. One later reappeared."))
            assertTrue(review(open + ignored).cards.isEmpty());
    }
    @Test
    void transfersPlansAndCounterTransfers() throws Exception {
        String loan = "Tarin handed Sela the green lantern. ", use = "Then Tarin raised the green lantern.";
        var r = review(loan + use);
        assertEquals(1, r.cards.size());
        assertEquals("Check this", r.cards.getFirst().priority());
        assertTrue(review(loan + "Sela passed the green lantern back to Tarin. " + use).cards.isEmpty());
        assertTrue(review(loan + use.replace("green", "blue")).cards.isEmpty());
        assertTrue(review("Tarin planned to hand Sela the green lantern. " + use).cards.isEmpty());
        assertTrue(review(loan + "Then Sela raised the green lantern.").cards.isEmpty());
        String before = r.cards.getFirst().version();
        req.addProperty("persistPossession", true);
        assertNotEquals(before, review(loan + use).cards.getFirst().version());
        req.remove("persistPossession");
        assertEquals(before, review(loan + use).cards.getFirst().version());
        assertTrue(review("“Listen. Tarin handed Sela the green lantern. Then Tarin raised the green lantern.”")
                        .cards.isEmpty());
    }
    @Test
    void datesAccountsAndNamesakeAbstentions() throws Exception {
        String a = "At 09:15 on 1520-03-21, Zora stood in the city of Arin. ";
        assertEquals(
                TIME, review(a + "At that instant, she stood in the city of Brin.").cards.getFirst().family());
        assertTrue(review(a + "In a flashback she stood in the city of Brin.").cards.isEmpty());
        assertTrue(
                review("Long ago Zora stood in the city of Arin. At that instant, she stood in the city of Brin.")
                        .cards.isEmpty());
        var corrected = review("Ona assumed Idris was her brother. “Idris is not my brother,” Ona said.");
        assertTrue(corrected.cards.isEmpty());
        assertEquals(1, corrected.resolved.size());
        assertTrue(
                review("The Harbour Master left in 1310. The Harbour Master returned in 1710.").cards.isEmpty());
        var opposed = review("“The west gate was open,” said Miri. “The west gate was not open,” Pell said.");
        assertEquals("Competing accounts", opposed.cards.getFirst().priority());
        assertTrue(review("“The west gate was open,” said Miri. “The east gate was not open,” Pell said.")
                        .cards.isEmpty());
    }
    @Test
    void offsetsEscapingRepeatedAnchorsAndStability() throws Exception {
        String first = "Léa handed Åsa the ruby ring. ", use = "Then Léa wore the ruby ring.";
        String text = "🪶 <script>alert(1)</script>\r\n\r\n" + first + use;
        var r = review(text);
        var c = r.cards.getFirst();
        assertEquals(3, c.anchor().line());
        assertEquals(first.length(), c.anchor().start());
        assertEquals(use, text.substring(r.src.draft.getLast().offset() + c.anchor().start()));
        var shift = review("Heading\n" + text).cards.getFirst();
        assertEquals(c.key(), shift.key());
        assertEquals(c.version(), shift.version());
        assertEquals("&lt;script&gt;", ContinuityOutput.html("<script>"));
    }
    @Test
    void selectionAndReplacementWithholdOriginsButKeepUnrelatedSentences() throws Exception {
        String use = "Then Anja used the bronze key.";
        String r1 = revision(1, use);
        String repeated =
                revision(2, "In a copy: THEN ANJA USED THE BRONZE KEY! Rudi gave the iron seal to Tama.");
        req.addProperty("replaces", r1);
        var r = review(use);
        assertFalse(r.src.available.containsKey(r1 + ":p1"));
        assertEquals(1, r.src.independent.get(repeated + ":p1").size());
        assertFalse(r.src.eligibleRef(repeated + ":p1"));
        assertTrue(r.src.eligible(
                repeated + ":p1", r.src.independent.get(repeated + ":p1").getFirst().start(), "Rudi gave"));
        assertTrue(r.cards.isEmpty());
        req.remove("draft");
        req.add("spans", JSON.toJsonTree(List.of(fields("revision", r1))));
        assertFalse(new ContinuitySource(db, req, temp, false).available.containsKey(r1 + ":p1"));
    }
    @Test
    void counterevidenceBeyondTwelveAndSelectedPriorTransfer() throws Exception {
        for (int i = 1; i <= 15; i++) revision(i, "The brass comb lay beside ledger " + i + ".");
        String rev = revision(16, "Isa loaned the brass comb to Ula.");
        String use = "Isa used the brass comb.";
        var question = review(use);
        assertEquals(rev + ":p1", question.cards.getFirst().evidence().getFirst().ref());
        req.add("priorTransfer", ContinuityCommand.object("ref", rev + ":p1", "offset", 0));
        req.addProperty("persistPossession", true);
        assertTrue(review(use).cards.getFirst().reading().contains("Ula would still hold"));
        db.update("update occurrence set present=0 where head=?", rev);
        assertThrows(IllegalArgumentException.class, () -> review(use));
    }
}
