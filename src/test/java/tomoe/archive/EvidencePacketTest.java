package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Retrieval.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvidencePacketTest {
    @TempDir Path temp;
    // A test vocabulary containing every individual character plus the two-character token LF LF.
    private final TokenCounter counter = new TokenCounter() {
        public int count(String s) {
            return s.replace("\n\n", "\n").length();
        }
        public String identity() {
            return "test-newline-pair";
        }
        public boolean exact() {
            return true;
        }
    };
    private Document doc(String revision, String body) {
        return new Document(new Source("A", "test", revision, "fixture", "folder", "research", "primary"), body);
    }
    private Group group(Document d, int first, int last) {
        var span = new Span(d, first, last);
        return new Group(new Candidate(span, span, new Score(1, 1, true, 1, false)), List.of(span));
    }
    private EvidencePacket.Result packet(int budget, Group... groups) throws Exception {
        var ranked = new Ranked(
                Query.of("ferry"), List.of(groups), 2, Map.of("affectedFiles", 0, "inventoryWarnings", 0));
        return EvidencePacket.select(ranked, ranked.groups(), counter, budget, false);
    }
    @Test
    void exactFitCountsCompleteSerializationAndTinyBudgetsAbstain() throws Exception {
        var g = group(doc("r-a", "A ferry costs five coins."), 0, 0);
        var full = packet(2000, g);
        assertNotEquals(counter.count("\n") + counter.count("\n"), counter.count("\n\n"));
        int cost = counter.count(full.markdown());
        assertEquals(cost, full.preview().get("tokens"));
        assertEquals(full.markdown(), packet(cost, g).markdown());
        assertNull(packet(cost - 1, g).markdown());
        assertNull(packet(1, g).markdown());
        assertTrue(full.markdown().endsWith("\n"));
    }
    @Test
    void oversizedFirstTenCannotHideALaterCoherentPassage() throws Exception {
        var shortHit = group(doc("r-short", "The ferry departs at noon."), 0, 0);
        int budget = (int) packet(2000, shortHit).preview().get("tokens");
        var candidates = new ArrayList<Group>();
        for (int i = 0; i < 12; i++) candidates.add(group(doc("r-" + i, "Long ferry ".repeat(80) + i), 0, 0));
        candidates.add(shortHit);
        var result = packet(budget, candidates.toArray(Group[] ::new));
        assertEquals(List.of("r-short:p1"), result.preview().get("references"));
        assertEquals(Map.of("coherent span exceeds budget", 12), result.preview().get("omissions"));
    }
    @Test
    void overlapKeepsTheNegationAndExactLineEndings() throws Exception {
        var d = doc("r-x", "A ferry crosses here.\r\nOnly in spring.\r\nIt does not run in winter.");
        var result = packet(2000, group(d, 0, 1), group(d, 1, 2));
        assertEquals(List.of("r-x:p1-3"), result.preview().get("references"));
        assertTrue(result.markdown().contains(d.raw));
        assertEquals(1, result.markdown().split("Only in spring", -1).length - 1);
    }
    @Test
    void exactSubjectWordingCanBeTheOnlyAvailableEvidence() throws Exception {
        var result=packet(1000,group(doc("r-name","Ferry"),0,0));
        assertTrue(result.markdown().contains("[r-name:p1]\nFerry\n"));
    }
    @Test
    void sharedPrefixHasAllCitationsAndDistinctVariantSuffix() throws Exception {
        var a = doc("r-a", "The ferry leaves at noon.");
        var b = doc("r-b", a.raw + "\nExcept Sundays.");
        var result = packet(2000, group(a, 0, 0), group(b, 0, 1));
        assertEquals(List.of("r-a:p1", "r-b:p2"), result.preview().get("references"));
        assertEquals(1, result.markdown().split(a.raw, -1).length - 1);
        assertTrue(Database.JSON.toJson(result.manifest()).contains("r-b:p1"));
        assertTrue(result.markdown().contains("Except Sundays."));
    }
    @Test
    void estimateAndChangedArtifactCannotEnforceABudget() throws Exception {
        var ranked = new Ranked(Query.of("ferry"), List.of(), 0, Map.of());
        var estimate = TokenCounter.open(null, true);
        assertFalse(estimate.exact());
        assertThrows(IllegalArgumentException.class,
                () -> EvidencePacket.select(ranked, List.of(), estimate, 30, false));
        assertThrows(IllegalArgumentException.class, () -> TokenCounter.open("anything", true));
        assertThrows(
                java.io.IOException.class, () -> TokenCounter.open(temp.resolve("missing").toString(), false));
        Files.writeString(temp.resolve("runtime.jar"), "changed");
        var config = temp.resolve("config.json");
        Files.writeString(config, "{\"jar\":\"runtime.jar\",\"definition\":\"vocab.bin\"}");
        assertTrue(assertThrows(java.io.IOException.class, () -> TokenCounter.open(config.toString(), false))
                        .getMessage()
                        .contains("fingerprint"));
    }
    @Test
    void horizontalRowsEndAfterTheHitAndComplexLayoutsRemainWhole() {
        String start = "\ufdd0\ufdd0", end = "\ufdd2";
        String first = start + "1:1,1@1,2" + end + "Toll";
        var d = doc("r-t",
                first + "\n" + start + "1:2,1" + end + "Seven\n" + start + "1:2,2" + end + "shells\n" + start
                        + "1:3,1" + end + "Nine");
        assertArrayEquals(new int[] {3, 2, 2, 3}, d.tableLast);
        var nested = doc("r-n", d.raw.replace("1:2,1", "1:2,1/1:1,1"));
        assertEquals(3, nested.tableLast[1]);
        var vertical = doc("r-v", d.raw.replace("@1,2", "@2,2"));
        assertEquals(3, vertical.tableLast[1]);
    }
}
