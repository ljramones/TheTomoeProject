package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.NarrativeBook.*;
import static tomoe.archive.GraphStore.need;
import com.google.gson.*;
import java.util.*;

/** Optional, identical context from reviewed 007 claims or released 008 signals. */
final class EditorialContext {
    record Entry(String id, String ref, String quote, String subject, String relation, String value,
            Map<String, String> qualifiers, String status, boolean established, List<String> opposed) {}
    static List<Entry> collect(ContinuitySource src, List<EditorialPacket.Piece> refs, boolean registered)
            throws Exception {
        if (!registered && !src.request.has("telling"))
            return List.of();
        var book = new NarrativeBook(src.db, src);
        var result = new ArrayList<Entry>();
        if (src.request.has("telling")) {
            if (!refs.isEmpty())
                throw new IllegalArgumentException("Use approved signals for a telling cutoff");
            var q = src.request;
            var telling = book.get(need(q, "telling"), "telling");
            var view = new NarrativeView(book, telling, objects(telling, "placements"));
            var input = ContinuityCommand.object("view", q.has("viewpoint") ? "character" : "audience",
                    "placement", need(q, "placement"), "boundary",
                    q.has("boundary") ? need(q, "boundary") : "after", "limit", Integer.MAX_VALUE);
            if (q.has("viewpoint"))
                input.add("character", q.get("viewpoint"));
            if (q.has("thread"))
                input.add("thread", q.get("thread"));
            var rows = JSON.toJsonTree(view.query(input, false)).getAsJsonObject();
            for (var r : objects(rows, "rows")) {
                var citation = r.getAsJsonObject("citation");
                String ref = need(citation, "ref");
                var p = src.available.get(ref);
                if (p == null)
                    continue;
                int off = integer(citation, "offset"), len = integer(citation, "length");
                if (!src.eligible(ref, off, p.text().substring(off, off + len)))
                    continue;
                var quals = new TreeMap<String, String>();
                quals.put("account", need(r, "basis"));
                for (var k : List.of("speaker", "recipient", "observer"))
                    if (r.has(k) && !r.get(k).isJsonNull())
                        quals.put(k, need(r, k));
                // Only approved wording leaves the narrative projection, never the full backing paragraph.
                result.add(new Entry("C%03d".formatted(result.size() + 1), ref, need(r, "text"), null,
                        "narrative disclosure", null, quals, "approved wording at the selected cutoff", false,
                        List.of()));
            }
        }
        if (!registered)
            return result;
        if (!ContinuityRecords.exists(src.db, "graph_decision"))
            throw new IllegalArgumentException("No registered graph");
        var allowed = new HashSet<String>();
        refs.forEach(r -> allowed.add(r.ref()));
        // Filter before graph joins. An identity decision supported by excluded evidence cannot qualify a premise.
        var g = new EntityGraph(src.db, new JsonObject(), false,
                (w, f)
                        -> book.allowFact(w, f)
                        && f.evidence().stream().allMatch(p
                                -> w.blocks().stream().anyMatch(
                                        b -> b.id().equals(p.id()) && allowed.contains(w.rev() + ":p" + b.n()))),
                d
                -> book.allowDecision(d) && allowed.contains(d.ref())
                        && strings(d.detail(), "requires").stream().allMatch(allowed::contains));
        var claims =
                g.claims.values()
                        .stream()
                        .filter(c -> "author".equals(c.arm()) && Set.of("accept", "correct").contains(c.review()))
                        .toList();
        var ids = new HashMap<String, String>();
        for (var c : claims) ids.put(c.id(), "C%03d".formatted(result.size() + ids.size() + 1));
        for (var c : claims) {
            var f = c.fact();
            var opposed = g.opposed(c)
                                  .stream()
                                  .filter(ids::containsKey)
                                  .filter(k -> {
                                      var other = g.claims.get(k);
                                      String time = f.qualifiers().get("time");
                                      return time != null && time.equals(other.fact().qualifiers().get("time"));
                                  })
                                  .map(ids::get)
                                  .toList();
            result.add(new Entry(ids.get(c.id()), c.ref(),
                    f.evidence()
                            .stream()
                            .map(LoreFacts.Proof::quote)
                            .distinct()
                            .collect(java.util.stream.Collectors.joining(" … ")),
                    f.subject(), f.kind(), f.value(), new TreeMap<>(f.qualifiers()), g.status(c), g.world(c),
                    opposed));
        }
        return result;
    }
    static String block(List<Entry> entries) {
        if (entries == null || entries.isEmpty())
            return "";
        var s = new StringBuilder("\n## Supplied reviewed context\n\n");
        for (var c : entries)
            s.append("[")
                    .append(c.id())
                    .append("] ")
                    .append(c.quote())
                    .append("\n")
                    .append(JSON.toJson(fields("subject", c.subject(), "relation", c.relation(), "value",
                            c.value(), "qualifiers", c.qualifiers(), "reviewedStatus", c.status(),
                            "worldFactEstablished", c.established())))
                    .append("\n\n");
        return s.toString();
    }
}
