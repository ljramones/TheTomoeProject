package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import static tomoe.archive.Retrieval.*;

import com.google.gson.*;
import java.util.*;

/** Compare reading strategies for the same question; curated alternatives stay outside the selector. */
final class LorePackets {
    static Object compare(Database db, String query, List<String> anchors, boolean completeEvidenceKey,
            TokenCounter counter, String dest) throws Exception {
        var ranked = rank(db, Query.of(query), new Discovery.Filters(null, null, null, null), true);
        var direct = EvidencePacket.select(ranked, ranked.groups(), counter, 2000, false);
        List<String> directRefs = new ArrayList<>();
        var selected = JSON.toJsonTree(direct.manifest().get("selected")).getAsJsonArray();
        selected.forEach(e
                -> e.getAsJsonObject().getAsJsonArray("sources").forEach(
                        s -> directRefs.add(s.getAsJsonObject().get("reference").getAsString())));
        var available = new ArrayList<String>();
        var focal = new ArrayList<String>();
        for (var r : db.rows("SELECT spec FROM lore_window")) {
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (LoreStore.current(db, w)) {
                focal.add(w.rev() + ":p" + w.first() + "-" + w.last());
                available.add(w.rev() + ":p" + w.blocks().getFirst().n() + "-" + w.blocks().getLast().n());
            }
        }
        int inSource = 0, eligible = 0;
        for (String anchor : anchors) {
            var range = RerankTrial.Range.of(anchor);
            if (db.number("SELECT count(*) FROM revision r JOIN paragraph p ON p.payload=r.payload WHERE r.id=? "
                                + "AND p.n BETWEEN ? AND ?",
                        range.revision(), range.first(), range.last())
                    == range.last() - range.first() + 1) {
                inSource++;
                if (db.number("SELECT count(*) FROM current_file f WHERE f.revision=? AND " + LoreStore.ELIGIBLE,
                            range.revision())
                        > 0)
                    eligible++;
            }
        }
        var answer = new ArrayList<Object>();
        var dossiers = new ArrayList<Object>();
        for (String arm : List.of("java", "inkling", "mistral", "qwen")) {
            var collected = new LinkedHashMap<String, Span>();
            var claims = new ArrayList<Object>();
            var cited = new ArrayList<String>();
            for (var row :
                    db.rows(LoreCommand.CLAIMS + LoreCommand.LATEST + " AND r.arm=? ORDER BY w.id,c.id", arm)) {
                var w = JSON.fromJson(str(row, "spec"), Window.class);
                if (!LoreStore.current(db, w) || "reject".equals(row.get("review")))
                    continue;
                var f = JSON.fromJson(str(row, row.get("correction") == null ? "fact" : "correction"), Fact.class);
                if (LoreViews.participants(f).stream().noneMatch(s -> s.equalsIgnoreCase(query)))
                    continue;
                claims.add(LoreCommand.card(row, w, true));
                String raw = (String) db.scalar(
                        "SELECT p.raw FROM revision r JOIN payload p ON p.id=r.payload WHERE r.id=?", w.rev());
                var doc = new Document(
                        new Source(w.project(), w.occurrence(), w.rev(), "", "", w.strata(), "primary"), raw);
                for (var e : f.evidence()) {
                    int n = w.blocks().stream().filter(b -> b.id().equals(e.id())).findFirst().orElseThrow().n()
                            - 1;
                    cited.add(w.rev() + ":p" + (n + 1));
                    var span = doc.tableFirst[n] < 0 ? new Span(doc, n, n)
                                                     : new Span(doc, doc.tableFirst[n], doc.tableLast[n]);
                    collected.putIfAbsent(span.ref(), span);
                }
            }
            var packet = new ArrayList<EvidencePacket.Selection>();
            for (var span : collected.values()) {
                var attempt = new ArrayList<>(packet);
                attempt.add(new EvidencePacket.Selection(span, List.of(span)));
                if (counter.count(EvidencePacket.render(ranked, attempt)) <= 2000)
                    packet = attempt;
            }
            String text = packet.isEmpty() ? "" : EvidencePacket.render(ranked, packet);
            var refs = packet.stream().map(x -> x.span().ref()).toList();
            int tokens = counter.count(text);
            int directTokens = ((Number) direct.preview().get("tokens")).intValue();
            int all = anchors.size(), baseline = count(directRefs, anchors), kept = count(refs, anchors);
            answer.add(fields("arm", arm, "sampledAnchors", all, "inSource", inSource, "eligible", eligible,
                    "supplied", count(available, anchors), "focal", count(focal, anchors), "withCandidateEvidence",
                    count(cited, anchors), "correctExtraction", "requires independent review", "directAnchors",
                    baseline, "dossierAnchors", kept, "directTokens", direct.preview().get("tokens"),
                    "dossierTokens", tokens, "matchedProposals", claims.size(), "savings",
                    completeEvidenceKey && all > 0 && baseline == all && kept == all ? directTokens - tokens
                                                                                     : null));
            dossiers.add(
                    fields("arm", arm, "view", "author-only surface matches; identities remain occurrence scoped",
                            "claims", claims, "packet", text));
        }
        LoreCommand.export(db, dest, JSON.toJson(dossiers));
        return answer;
    }
    static int count(List<String> refs, List<String> anchors) {
        return (int) anchors.stream().filter(a -> RerankTrial.found(refs, List.of(a))).count();
    }
}
