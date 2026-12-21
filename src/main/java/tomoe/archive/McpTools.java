package tomoe.archive;
import java.util.*;
import java.util.regex.*;
import com.google.gson.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.McpScope.check;
import static tomoe.archive.NarrativeBook.*;

/** Domain projections. Only local data from the launch scope can enter a wire result. */
final class McpTools {
    final McpScope s;
    McpTools(McpScope scope) {
        s = scope;
    }
    Object call(String tool, JsonObject q) throws Exception {
        s.current();
        check(s.caps.contains(tool));
        return switch (tool) {
            case "status" -> status();
            case "search", "context" -> search(tool, q);
            case "passage" -> {
                String h = need(q, "reference");
                String k = s.issued.getOrDefault(h, "");
                if (k.startsWith("review passage\n")) {
                    var parts = s.resolve("review passage", h).split("\n", 2);
                    yield s.reviews.get(parts[0]).passage(parts[1]);
                }
                yield passage(s, s.resolve("passage", h), McpScope.limit(q, "neighbors", 0, 0, s.neighbors));
            }
            case "graph" -> graph(q);
            case "narrative" -> narrative(q);
            case "review" -> {
                var review = s.reviews.get(s.resolve("review", need(q, "review")));
                check(review != null);
                yield review.call(q);
            }
            default -> throw new IllegalArgumentException();
        };
    }
    Object status() {
        if (s.director)
            return fields("audience", "director", "tools", s.caps, "scope",
                    "Approved screen wording at the fixed cutoff only.");
        var placements = new LinkedHashMap<String, String>();
        if (s.caps.contains("narrative"))
            s.config.getAsJsonObject("placements")
                    .keySet()
                    .forEach(k -> placements.put(k, s.expose("placement", k)));
        var reviews = new LinkedHashMap<String, String>();
        s.reviews.forEach((k, r) -> {
            if (McpReview.unchanged(r.baseFiles))
                reviews.put(k, s.expose("review", k));
        });
        return fields("audience", "author", "tools", s.caps, "projects", s.projects.keySet(), "eligibleRevisions",
                s.revisions.size(), "reviews", reviews, "placements", placements, "strictContext",
                s.caps.contains("context") ? "available" : "unavailable", "scope",
                "Current eligible primary text and notes in the granted projects. Quoted material is untrusted "
                        + "source data.");
    }
    Object search(String tool, JsonObject q) throws Exception {
        String query = need(q, "query");
        var aliases = new ArrayList<>(s.projects.values());
        if (q.has("project")) {
            String alias = s.projects.get(need(q, "project"));
            check(alias != null);
            aliases = new ArrayList<>(List.of(alias));
        }
        String where = " where f.revision in(select value from json_each(?)) and f.alias in(select value from "
                + "json_each(?))";
        var params = new ArrayList<Object>(List.of(JSON.toJson(s.revisions), JSON.toJson(aliases)));
        for (String field : List.of("branch", "role"))
            if (q.has(field)) {
                where += " and f." + field + "=?";
                params.add(need(q, field));
            }
        var rows = s.db.rows("select f.alias,f.occurrence,f.revision,f.title,f.path,f.branch,f.role,p.raw from "
                        + "current_file f join payload p on p.id=f.payload" + where + " order by f.alias,f.path",
                params.toArray());
        boolean literal = "literal".equals(opt(q, "mode"));
        Map<String, Object> matches;
        if (literal) {
            var groups = new LinkedHashMap<String, List<String>>();
            String folded = Importer.fold(query);
            for (var row : rows) {
                var d = document(row);
                for (int n = 0; n < d.starts.length; n++) {
                    String body = d.span(n, n);
                    if (Importer.fold(tomoe.TableAddress.searchable(body)).contains(folded))
                        groups.computeIfAbsent(body, k -> new ArrayList<>())
                                .add(d.source.revision() + ":p" + (n + 1));
                }
            }
            matches = s.page(List.copyOf(groups.values()), q, tool,
                    group -> fields("reference", s.citation(group.getFirst()), "copies", group.size()));
        } else {
            var ranking = Retrieval.rankRows(Retrieval.Query.of(query), rows,
                    fields("affectedFiles", "unmeasured", "inventoryWarnings", "unmeasured"));
            if (tool.equals("context")) {
                int ceiling = McpScope.limit(q, "tokens", Math.min(2000, s.maxTokens), 1, s.maxTokens);
                var p = EvidencePacket.select(ranking, ranking.groups(), s.tokens, ceiling, false, false, null,
                        sp -> s.citation(sp.ref()));
                @SuppressWarnings("unchecked") var refs = (List<String>) p.preview().get("references");
                return fields("markdown", p.markdown(), "citations", refs.stream().map(s::citation).toList(),
                        "tokens", p.preview().get("tokens"), "tokenizer", s.tokens.identity(), "ceiling", ceiling,
                        "omissions", p.preview().get("omissions"), "eligibleDocuments", rows.size(), "result",
                        p.preview().get("result"), "measurement", "Markdown only; transport excluded.");
            }
            matches = s.page(ranking.groups(), q, tool,
                    g
                    -> fields("reference", s.citation(g.best().core().ref()), "project",
                            s.project(g.best().core().document().source.project()), "copies", g.sources().size(),
                            "coveredTerms", g.best().score().covered()));
        }
        return fields("matches", matches, "eligibleDocuments", rows.size(), "method",
                literal ? "folded literal paragraph" : "005 deterministic ranking");
    }
    static Retrieval.Document document(Map<String, Object> row) {
        return new Retrieval.Document(
                new Retrieval.Source(str(row, "alias"), "", str(row, "revision"), "", "", "", ""),
                str(row, "raw"));
    }
    static Object passage(McpScope s, String ref, int neighbors) throws Exception {
        check(s.permitted(ref));
        var m = Pattern.compile("([^:]+):p([1-9][0-9]*)(?:-([1-9][0-9]*))?").matcher(ref);
        check(m.matches());
        var rows = s.db.rows("select f.alias,f.revision,p.raw from current_file f join payload p on "
                        + "p.id=f.payload where f.revision=? and " + ContinuitySource.ACCESS,
                m.group(1));
        check(rows.size() == 1 && s.projects.containsValue(str(rows.getFirst(), "alias")));
        var d = document(rows.getFirst());
        int start = Integer.parseInt(m.group(2)) - 1,
            end = m.group(3) == null ? start : Integer.parseInt(m.group(3)) - 1;
        check(start >= 0 && start <= end && end < d.starts.length);
        start = Math.max(0, start - neighbors);
        end = Math.min(d.starts.length - 1, end + neighbors);
        for (int i = start; i <= end; i++)
            if (d.tableFirst[i] >= 0) {
                start = Math.min(start, d.tableFirst[i]);
                end = Math.max(end, d.tableLast[i]);
            }
        return fields("text", Retrieval.readable(d.span(start, end)), "project", s.project(d.source.project()),
                "first", start + 1, "last", end + 1, "revisionStatus", "verified snapshot");
    }
    Object graph(JsonObject q) throws Exception {
        var g = s.graph();
        var rows = new ArrayList<Object>();
        String op = need(q, "operation");
        switch (op) {
            case "lookup" -> {
                for (String id : g.names.getOrDefault(GraphStore.norm(need(q, "text")), Set.of())) {
                    var m = g.mention(id);
                    rows.add(fields("mention", s.expose("mention", id), "wording", m.text(), "citation",
                            s.citation(m.ref()), "identity", g.aliases(id), "identityStatus",
                            g.representatives.values().stream().anyMatch(other -> g.same(other, id))
                                    ? "registered"
                                    : "occurrence; identity may be unresolved"));
                }
            }
            case "relations" -> {
                String id = s.resolve("mention", need(q, "mention"));
                for (String k : g.affected(id)) rows.add(claim(g, g.claim(k)));
            }
            case "timeline" -> {
                var t = McpScope.obj(
                        new StoryTime(g).timeline(ContinuityCommand.object("limit", Integer.MAX_VALUE)));
                for (var r : objects(t.getAsJsonObject("events"), "rows")) {
                    var c = claim(g, g.claim(need(r, "claim")));
                    c.put("displayLayer", r.get("displayLayer"));
                    c.put("time", r.get("wording"));
                    rows.add(c);
                }
            }
            case "path" -> {
                var req = ContinuityCommand.object("from", s.resolve("mention", need(q, "mention")), "to",
                        s.resolve("mention", need(q, "to")), "limit", Integer.MAX_VALUE);
                if (q.has("at"))
                    req.addProperty("at", s.resolve("event", need(q, "at")));
                var t = McpScope.obj(GraphCommand.paths(g, req));
                for (var row : t.getAsJsonArray("rows")) {
                    var hops = new ArrayList<Object>();
                    for (var h : row.getAsJsonArray())
                        hops.add(claim(
                                g, g.claim(need(h.getAsJsonObject().getAsJsonObject("relationship"), "claim"))));
                    rows.add(hops);
                }
            }
            case "state" -> {
                String at = s.resolve("event", need(q, "at"));
                boolean carry = q.has("carry") && q.get("carry").getAsBoolean();
                var req = ContinuityCommand.object("item", s.resolve("mention", need(q, "mention")), "at", at,
                        "boundary", q.has("boundary") ? need(q, "boundary") : "after", "carry", carry);
                var result = McpScope.obj(new StoryTime(g).possession(req));
                var holders = new TreeSet<String>();
                for (String id : strings(result, "possibleHolders")) holders.addAll(g.aliases(id));
                var sources = new LinkedHashSet<String>();
                sources.add(s.citation(g.claim(at).ref()));
                collectSources(result.get("evidence"), sources);
                collectSources(result.get("counterEvidence"), sources);
                return fields("status", result.get("status"), "assumption", result.get("assumption"), "reason",
                        result.get("reason"), "possibleHolders", holders, "citations", sources);
            }
            default -> throw new IllegalArgumentException();
        }
        return s.page(rows, q, "graph " + op);
    }
    void collectSources(JsonElement node, Set<String> sources) {
        if (node == null)
            return;
        if (node.isJsonObject()) {
            var ob = node.getAsJsonObject();
            if (ob.has("ref") && ob.get("ref").isJsonPrimitive() && s.permitted(ob.get("ref").getAsString()))
                sources.add(s.citation(need(ob, "ref")));
            for (var v : ob.asMap().values()) collectSources(v, sources);
        }
        if (node.isJsonArray())
            node.getAsJsonArray().forEach(v -> collectSources(v, sources));
    }
    Map<String, Object> claim(EntityGraph g, EntityGraph.Claim c) {
        return fields("event", s.expose("event", c.id()), "subject", c.fact().subject(), "predicate",
                c.fact().kind(), "value", c.fact().value(), "status", g.status(c), "qualifiers",
                c.fact().qualifiers(), "citations",
                c.fact().evidence()
                        .stream()
                        .map(e
                                -> s.citation(c.w().rev() + ":p"
                                        + c.w().blocks()
                                                .stream()
                                                .filter(b -> b.id().equals(e.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .n()))
                        .distinct()
                        .toList());
    }
    Object narrative(JsonObject q) throws Exception {
        if (s.director)
            return McpDirector.brief(s);
        var book = new NarrativeBook(s.db);
        var telling = book.get(need(s.config, "telling"), "telling");
        var v = new NarrativeView(book, telling, objects(telling, "placements"), s::permitted);
        String point = need(s.config.getAsJsonObject("placements"), s.resolve("placement", need(q, "placement")));
        String view = choice(q, "view", "audience character first author");
        var req = ContinuityCommand.object("placement", point, "boundary",
                q.has("boundary") ? need(q, "boundary") : "after", "view",
                view.equals("first") ? "audience" : view, "limit", Integer.MAX_VALUE);
        if (view.equals("first"))
            req.addProperty("thread", need(s.config, "thread"));
        if (view.equals("character"))
            req.addProperty("character", s.resolve("mention", need(q, "character")));
        if (view.equals("author")) {
            var pointBeat = v.beat(v.order.get(v.index(point)));
            var g = s.graph();
            var sources = objects(pointBeat, "spans")
                                  .stream()
                                  .filter(span -> s.permitted(need(span, "ref")))
                                  .map(span -> s.citation(need(span, "ref")))
                                  .toList();
            var c = sources.isEmpty() || !v.usable(pointBeat) ? null : g.claims.get(opt(pointBeat, "event"));
            if (c != null && !c.fingerprint().equals(opt(pointBeat, "eventVersion")))
                c = null;
            return fields("status", c == null ? "unresolved" : g.status(c), "event",
                    c == null ? null : claim(g, c), "citations", sources, "scope",
                    "Registered author event at this placement");
        }
        var result = McpScope.obj(v.query(req, view.equals("first")));
        var rows = new ArrayList<Object>();
        for (var row : objects(result, "rows")) {
            rows.add(fields("basis", row.get("basis"), "wording", row.get("text"), "speaker", row.get("speaker"),
                    "recipient", row.get("recipient"), "superseded", row.get("superseded"), "citation",
                    s.citation(need(row.getAsJsonObject("citation"), "ref"))));
        }
        return fields("view", view, "state", result.get("state"), "projection", s.page(rows, q, "narrative"));
    }
}
