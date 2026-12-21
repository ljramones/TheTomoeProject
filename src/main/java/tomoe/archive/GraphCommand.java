package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class GraphCommand {
    static final Set<String> WRITES = Set.of("init", "anchor", "claim", "decision", "move", "lock");
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length < 3 || args.length > 4 || args.length == 4 && !args[3].equals("--summary"))
                throw new IllegalArgumentException(
                        "Usage: graph DATABASE OPERATION [--summary], with a JSON request on stdin");
            Path file = Database.safePath(Path.of(args[1]));
            String op = args[2];
            if (!file.startsWith(Path.of("workfiles/reports").toAbsolutePath()))
                throw new IllegalArgumentException("Use a restored report database");
            JsonObject q =
                    JSON.fromJson(new InputStreamReader(System.in, StandardCharsets.UTF_8), JsonObject.class);
            if (q == null)
                q = new JsonObject();
            final JsonObject request = q;
            boolean write = WRITES.contains(op);
            if (write && q.has("scope"))
                throw new IllegalArgumentException("Scoped projections are read-only");
            try (var db = Database.open(file, write)) {
                Object result = db.transaction(write, () -> execute(db, op, request));
                if(args.length==4 && result instanceof Map<?,?> map){
                    var compact = new LinkedHashMap<String, Object>();
                    for (String key : List.of("ready", "status", "total", "remaining", "decision", "reused",
                                 "applied", "eligibleSpans", "unresolved", "queuePairs", "staleClaims"))
                        if (map.containsKey(key))
                            compact.put(key, map.get(key));
                    if(map.get("events") instanceof Map<?,?> events)
                        compact.put("events", events.get("total"));
                    for (String key : List.of("issues", "affectedClaims", "identityDecisions", "possibleHolders"))
                        if (map.get(key) instanceof Collection<?> values)
                            compact.put(key, values.size());
                    result = compact;
                }
                out.println(JSON.toJson(result));
            }
            return 0;
        } catch (IllegalArgumentException e) {
            err.println(e.getClass() == IllegalArgumentException.class && e.getMessage() != null
                            ? e.getMessage()
                            : "Invalid request");
            return 2;
        } catch (Exception e) {
            err.println("Graph request failed. Check the restored archive, operation and cited input.");
            return 2;
        }
    }
    static Object execute(Database db, String op, JsonObject q) throws Exception {
        if (op.equals("init")) {
            init(db);
            return fields("ready", true);
        }
        if (op.equals("anchor") || op.equals("claim"))
            return register(db, q, op.equals("anchor"));
        if (op.equals("blind-source") && q.has("scope"))
            throw new IllegalArgumentException("Author review only");
        if (op.equals("blind-source") || op.equals("lock"))
            return blindWindow(db, q, op.equals("lock"));
        var g = new EntityGraph(db, q, Set.of("assess", "seal").contains(op));
        return switch (op) {
            case "search" -> search(db, q, g.scope);
            case "lookup" -> {
                var found = new TreeSet<String>();
                for (String id : g.names.getOrDefault(norm(need(q, "text")), Set.of())) found.add(id);
                yield page(found.stream().map(g::card).toList(), q);
            }
            case "show" -> {
                String ref = need(q, "ref");
                if (!visible(db, ref, g.scope))
                    throw new IllegalArgumentException("Source unavailable");
                // The generic archive show includes neighboring paragraphs. A scoped query returns only its
                // citation.
                yield g.scope == null ? new Discovery(db).show(ref)
                                      : fields("ref", ref, "text", window(db, ref).blocks().getFirst().text());
            }
            case "inspect" -> {
                String id = need(q, "id");
                if (id.startsWith("c-"))
                    yield g.relation(g.claim(id), null);
                if (id.matches("[me]-[a-f0-9]{8,23}"))
                    yield g.card(g.mention(id).id());
                String mention = id.replaceFirst("^e-", "m-");
                yield id.startsWith("e-") && g.representatives.containsKey(mention) ? g.card(g.mention(id).id())
                        : g.mentions.containsKey(mention) ? g.card(mention)
                                                          : historical(db, id, g.scope, g.arm);
            }
            case "history" -> page(g.history, q);
            case "queue" ->
                page(g.queue().stream()
                                .filter(r
                                        -> q.has("history") && q.get("history").getAsBoolean()
                                                || r.get("contrary") == null
                                                        && ((List<?>) r.get("priorDecisions")).isEmpty())
                                .toList(),
                        q);
            case "assess" -> assessment(g);
            case "seal" -> LoreCommand.export(db, need(q, "output"), JSON.toJson(g.queue()));
            case "preview", "move" -> move(g, q, op.equals("move"));
            case "decision" -> decide(g, q);
            case "relations" -> {
                String m = g.mention(need(q, "id")).id();
                yield page(g.affected(m)
                                   .stream()
                                   .map(g::claim)
                                   .filter(c
                                           -> !MENTIONS.contains(c.fact().kind())
                                                   && (q.has("accounts") && q.get("accounts").getAsBoolean()
                                                           || g.status(c).equals("established")))
                                   .map(c -> g.relation(c, m))
                                   .toList(),
                        q);
            }
            case "path" -> paths(g, q);
            case "timeline" -> new StoryTime(g).timeline(q);
            case "state" -> new StoryTime(g).possession(q);
            default -> throw new IllegalArgumentException("Unknown graph operation");
        };
    }
    static Object assessment(EntityGraph g) {
        long t = System.nanoTime();
        var queue = g.queue();
        long end = System.nanoTime();
        var types = new TreeMap<String, Integer>();
        var reasons = new TreeMap<String, Integer>();
        var origins = new TreeMap<String, Integer>();
        for (var c : g.claims.values()) types.merge(c.fact().kind(), 1, Integer::sum);
        for (var x : queue)
            for (Object s : (Set<?>) x.get("reasons"))
                reasons.merge(
                        s.toString().startsWith("alias in ") ? "explicit alias" : s.toString(), 1, Integer::sum);
        g.origins.values().forEach(set -> set.forEach(s -> origins.merge(s, 1, Integer::sum)));
        return fields("eligibleSpans", g.mentions.size(), "origins", origins, "claimsByType", types, "unresolved",
                g.mentions.keySet()
                        .stream()
                        .filter(id
                                -> g.active.stream().noneMatch(
                                        d -> Set.of("link", "create").contains(d.action()) && g.same(d.a(), id)))
                        .count(),
                "multiPositionArguments", g.ambiguousArguments, "queuePairs", queue.size(), "reasons", reasons,
                "literalTime",
                g.claims.values().stream().filter(c -> c.fact().qualifiers().containsKey("time")).count(),
                "established", g.established.size(), "staleClaims", g.stale, "staleDecisions", g.staleDecisions,
                "queueMicros", (end - t) / 1000);
    }
    static Object move(EntityGraph g, JsonObject q, boolean apply) throws Exception {
        String id = g.mention(need(q, "id")).id();
        var links = g.active.stream()
                            .filter(d -> d.action().equals("link") && (d.a().equals(id) || d.b().equals(id)))
                            .toList();
        var impact = new LinkedHashSet<>(g.affected(id));
        if (q.has("to"))
            impact.addAll(g.affected(g.mention(need(q, "to")).id()));
        var direct = g.claims.values()
                             .stream()
                             .filter(c -> c.roles().containsValue(id))
                             .map(EntityGraph.Claim::id)
                             .toList();
        var remaining = new TreeSet<String>();
        g.mentions.keySet().stream().filter(m -> !m.equals(id) && g.same(id, m)).forEach(remaining::add);
        var adjacency = new HashMap<String, List<String>>();
        var required = new TreeSet<String>();
        for (var d : g.active)
            if (d.action().equals("link") && g.same(d.a(), id)) {
                required.add(d.ref());
                required.add(g.mention(d.a()).ref());
                required.add(g.mention(d.b()).ref());
                if (d.detail().has("requires"))
                    d.detail().getAsJsonArray("requires").forEach(r -> required.add(r.getAsString()));
                if (!links.contains(d)) {
                    adjacency.computeIfAbsent(d.a(), k -> new ArrayList<>()).add(d.b());
                    adjacency.computeIfAbsent(d.b(), k -> new ArrayList<>()).add(d.a());
                }
            }
        var groups = new ArrayList<String>();
        while (!remaining.isEmpty()) {
            String first = remaining.first();
            groups.add(first);
            var todo = new ArrayDeque<String>();
            todo.add(first);
            while (!todo.isEmpty()) {
                String m = todo.remove();
                if (remaining.remove(m))
                    todo.addAll(adjacency.getOrDefault(m, List.of()));
            }
        }
        if (apply) {
            boolean confirm = q.has("confirmRemaining") && q.get("confirmRemaining").getAsBoolean();
            if (groups.size() > 1 && !confirm && !(q.has("allowSplit") && q.get("allowSplit").getAsBoolean()))
                throw new IllegalArgumentException("Other mentions lose their sole linking path; review the "
                        + "preview and choose confirmRemaining or allowSplit");
            for (var d : links) undo(g, d, d.ref());
            var evidence = JSON.toJsonTree(fields("requires", required)).getAsJsonObject();
            if (confirm)
                for (int i = 1; i < groups.size(); i++)
                    append(g, "link", groups.getFirst(), groups.get(i), g.mention(groups.getFirst()).ref(),
                            evidence);
            if (!groups.isEmpty())
                for (var e : g.representatives.entrySet())
                    if (e.getValue().equals(id))
                        append(g, "reanchor", e.getKey(), groups.getFirst(), g.mention(groups.getFirst()).ref(),
                                evidence);
            if (q.has("to")) {
                var next = new EntityGraph(g.db, q);
                var req = q.deepCopy();
                req.addProperty("action", "link");
                req.addProperty("a", id);
                req.addProperty("b", need(q, "to"));
                decide(next, req);
            }
        }
        return fields("applied", apply, "mentionClaims", direct, "affectedClaims", impact, "datedDecisions",
                g.active.stream().filter(d -> impact.contains(d.a()) || impact.contains(d.b())).toList(),
                "incidentLinks", links, "survivingComponentRepresentatives", groups);
    }
    static Object decide(EntityGraph g, JsonObject q) throws Exception {
        String action = need(q, "action");
        if (action.equals("undo")) {
            int target = q.get("target").getAsInt();
            var d = g.active.stream()
                            .filter(x -> x.id() == target)
                            .findFirst()
                            .orElseThrow(
                                    () -> new IllegalArgumentException("Decision unavailable or already undone"));
            return undo(g, d, d.ref());
        }
        if (action.equals("permit")) {
            String ref = need(q, "ref");
            var w = window(g.db, ref);
            if (!visible(g.db, ref, Set.of(w.rev())))
                throw new IllegalArgumentException("Restricted source");
            for (var d : g.active)
                if (d.action().equals(action) && d.ref().equals(ref))
                    return fields("decision", d.id(), "reused", true);
            return append(g, action, "", "", ref, new JsonObject());
        }
        String a = need(q, "a"), b = q.has("b") ? need(q, "b") : "";
        String ref;
        var detail = new JsonObject();
        switch (action) {
            case "create", "link", "reject", "distinct", "defer" -> {
                a = g.mention(a).id();
                if (action.equals("create")) {
                    if (!b.isEmpty())
                        throw new IllegalArgumentException("Create takes one mention");
                } else {
                    b = g.mention(b).id();
                    if (a.equals(b))
                        throw new IllegalArgumentException("Choose distinct mentions");
                    if (action.equals("link") && g.conflict(a, b) != null)
                        throw new IllegalArgumentException(
                                "Blocked by distinct decision " + g.conflict(a, b).id());
                    if (action.equals("distinct") && g.same(a, b))
                        throw new IllegalArgumentException("Separate linked mentions first");
                }
                ref = g.mention(a).ref();
            }
            case "establish", "date", "disclose", "before", "starts", "ends" -> {
                var c = g.claim(a);
                ref = c.ref();
                detail.addProperty("fingerprint", c.fingerprint());
                if (action.equals("establish")
                        && (!Set.of("accept", "correct").contains(c.review()) || !g.canEstablish(c)
                                || MENTIONS.contains(c.fact().kind()) && !c.fact().kind().equals("event")))
                    throw new IllegalArgumentException(
                            "World state requires explicit author-reviewed asserted narration");
                if (Set.of("before", "starts", "ends").contains(action)) {
                    detail.addProperty("otherFingerprint", g.claim(b).fingerprint());
                    if (a.equals(b))
                        throw new IllegalArgumentException("Choose two different events");
                } else if (!b.isEmpty())
                    throw new IllegalArgumentException("Unexpected second endpoint");
                if (action.equals("date")) {
                    String precision = need(q, "precision");
                    if (!Set.of("exact", "interval", "approximate", "unknown").contains(precision))
                        throw new IllegalArgumentException("Unknown precision");
                    detail.addProperty("precision", precision);
                    if (q.has("calendar"))
                        detail.addProperty("calendar", need(q, "calendar"));
                    if (q.has("wording"))
                        detail.addProperty("wording", need(q, "wording"));
                    if (Set.of("exact", "interval").contains(precision)) {
                        detail.addProperty("calendar", need(q, "calendar"));
                        long lo = ordinal(q, "lo"), hi = ordinal(q, "hi");
                        detail.add("originalLo", q.get("lo"));
                        detail.add("originalHi", q.get("hi"));
                        if (lo > hi || precision.equals("exact") && lo != hi)
                            throw new IllegalArgumentException("Invalid date interval");
                        detail.addProperty("lo", lo);
                        detail.addProperty("hi", hi);
                    }
                }
                if (action.equals("disclose"))
                    detail.addProperty("sourceOrder", q.get("sourceOrder").getAsBigDecimal().intValueExact());
            }
            default -> throw new IllegalArgumentException("Unknown decision");
        }
        if (q.has("ref"))
            ref = need(q, "ref");
        if (!visible(g.db, ref, null))
            throw new IllegalArgumentException("Decision citation unavailable");
        if (q.has("reason"))
            detail.addProperty("reason", need(q, "reason"));
        for (var d : g.active)
            if (d.action().equals(action) && d.a().equals(a) && d.b().equals(b) && d.ref().equals(ref)
                    && d.detail().equals(detail))
                return fields("decision", d.id(), "reused", true);
        return append(g, action, a, b, ref, detail);
    }
    static long ordinal(JsonObject q, String key) {
        if (need(q, "calendar").equals("iso-gregorian"))
            return java.time.LocalDate.parse(need(q, key)).toEpochDay();
        if (!q.getAsJsonPrimitive(key).isNumber())
            throw new IllegalArgumentException("Use integer ordinals in the supplied calendar");
        return q.get(key).getAsBigDecimal().longValueExact();
    }
    static Object undo(EntityGraph g, EntityGraph.Decision d, String ref) throws Exception {
        var j = d.detail().deepCopy();
        j.addProperty("target", d.id());
        return append(g, "undo", d.a(), d.b(), ref, j);
    }
    static Object append(EntityGraph g, String act, String a, String b, String ref, JsonObject detail)
            throws Exception {
        g.db.update("insert into graph_decision(action,a,b,ref,detail,arm) values(?,?,?,?,?,?)", act, a, b, ref,
                JSON.toJson(detail), g.arm);
        return fields("decision", g.db.number("select last_insert_rowid()"));
    }
    static Object paths(EntityGraph g, JsonObject q) {
        String from = g.mention(need(q, "from")).id(), to = g.mention(need(q, "to")).id();
        var clock = new StoryTime(g);
        String point = q.has("at") ? need(q, "at") : null;
        if (point != null)
            g.claim(point);
        record Hop(EntityGraph.Claim claim, String start, String end) {}
        var adjacency = new HashMap<String, List<Hop>>();
        for (var c : g.claims.values()) {
            if (!g.status(c).equals("established") || !"positive".equals(c.fact().qualifiers().get("polarity"))
                    || point != null && !clock.validAt(c.id(), point))
                continue;
            // One hop is a literal role pair in a single cited proposition.
            for (String a : new TreeSet<>(c.roles().values()))
                for (String b : new TreeSet<>(c.roles().values()))
                    if (!g.same(a, b))
                        adjacency.computeIfAbsent(g.root(a), k -> new ArrayList<>()).add(new Hop(c, a, b));
        }
        var result = new ArrayList<Object>();
        for (var first : adjacency.getOrDefault(g.root(from), List.of())) {
            Object one = fields("from", first.start, "to", first.end, "relationship",
                    g.relation(first.claim, first.start), "at", point, "validity",
                    point == null ? null : clock.validity(first.claim.id(), point));
            if (g.same(first.end, to))
                result.add(List.of(one));
            else
                for (var second : adjacency.getOrDefault(g.root(first.end), List.of()))
                    if (!first.claim.equals(second.claim) && g.same(second.end, to))
                        result.add(List.of(one,
                                fields("from", second.start, "to", second.end, "relationship",
                                        g.relation(second.claim, second.start), "at", point, "validity",
                                        point == null ? null : clock.validity(second.claim.id(), point))));
        }
        var answer = page(result, q);
        answer.put("status",
                result.isEmpty() ? (point == null ? "no path within two hops" : "no path established at point")
                                 : "cited path");
        return answer;
    }
}
