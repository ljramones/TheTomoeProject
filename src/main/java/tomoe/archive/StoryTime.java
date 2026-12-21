package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import com.google.gson.*;
import java.util.*;

/** Strict partial order on explicitly established events. Ordinals compare only within one named calendar. */
final class StoryTime {
    record Bound(String calendar, long lo, long hi, EntityGraph.Decision source) {}
    record Step(String from, String to, List<EntityGraph.Decision> evidence) {}
    final EntityGraph g;
    final Map<String, List<Step>> edges = new TreeMap<>();
    final Map<String, List<Bound>> bounds = new TreeMap<>();
    final List<Object> issues = new ArrayList<>();
    final Set<String> inconsistent = new TreeSet<>();
    StoryTime(EntityGraph graph) {
        g = graph;
        for (var c : g.claims.values())
            if (g.status(c).equals("established"))
                edges.put(c.id(), new ArrayList<>());
        for (var d : g.active) {
            if (!edges.containsKey(d.a()))
                continue;
            if (d.action().equals("before") && edges.containsKey(d.b()))
                edges.get(d.a()).add(new Step(d.a(), d.b(), List.of(d)));
            if (d.action().equals("date") && Set.of("exact", "interval").contains(need(d.detail(), "precision")))
                bounds.computeIfAbsent(d.a(), k -> new ArrayList<>())
                        .add(new Bound(need(d.detail(), "calendar"), d.detail().get("lo").getAsLong(),
                                d.detail().get("hi").getAsLong(), d));
        }
        for (var steps : edges.values())
            for (var step : steps) {
                var back = path(step.to, step.from);
                if (back != null) {
                    var chain = new ArrayList<>(back);
                    chain.add(step);
                    issue("strict cycle", step.from, step.to, chain);
                }
            }
        for (var a : bounds.entrySet())
            for (var b : bounds.entrySet())
                for (var x : a.getValue())
                    for (var y : b.getValue()) {
                        if (!x.calendar.equals(y.calendar) || x.lo <= y.hi)
                            continue;
                        var chain = path(a.getKey(), b.getKey());
                        if (chain != null)
                            issue("incompatible bounds", a.getKey(), b.getKey(),
                                    fields("anchors", List.of(x.source, y.source), "chain", chain));
                    }
        // Quarantine the entire incident explicit-order component before adding calendar comparisons.
        boolean changed;
        do {
            changed = false;
            for (var steps : edges.values())
                for (var s : steps)
                    if (inconsistent.contains(s.from) || inconsistent.contains(s.to)) {
                        changed |= inconsistent.add(s.from);
                        changed |= inconsistent.add(s.to);
                    }
        } while (changed);
        for (var a : bounds.entrySet())
            for (var b : bounds.entrySet()) {
                if (a == b || inconsistent.contains(a.getKey()) || inconsistent.contains(b.getKey()))
                    continue;
                for (var x : a.getValue())
                    for (var y : b.getValue())
                        if (x.calendar.equals(y.calendar) && x.hi < y.lo)
                            edges.get(a.getKey())
                                    .add(new Step(a.getKey(), b.getKey(), List.of(x.source, y.source)));
            }
        // Cross-calendar events can expose further cycles even when individual calendar bounds agree.
        var bad = new HashSet<String>();
        for (var steps : edges.values())
            for (var step : steps) {
                if (inconsistent.contains(step.from))
                    continue;
                var back = path(step.to, step.from);
                if (back != null) {
                    var chain = new ArrayList<>(back);
                    chain.add(step);
                    issues.add(fields("issue", "inconsistent order", "chain", chain));
                    for (var s : chain) {
                        bad.add(s.from);
                        bad.add(s.to);
                    }
                }
            }
        inconsistent.addAll(bad);
    }
    void issue(String kind, String a, String b, Object chain) {
        issues.add(fields("issue", kind, "chain", chain));
        inconsistent.add(a);
        inconsistent.add(b);
    }
    List<Step> path(String a, String b) {
        if (!edges.containsKey(a) || !edges.containsKey(b))
            return null;
        var todo = new ArrayDeque<String>();
        var via = new HashMap<String, Step>();
        todo.add(a);
        via.put(a, null);
        while (!todo.isEmpty()) {
            String n = todo.remove();
            if (n.equals(b)) {
                var p = new ArrayList<Step>();
                while (via.get(n) != null) {
                    var s = via.get(n);
                    p.add(s);
                    n = s.from;
                }
                Collections.reverse(p);
                return p;
            }
            for (var s : edges.get(n))
                if (!via.containsKey(s.to)) {
                    todo.add(s.to);
                    via.put(s.to, s);
                }
        }
        return null;
    }
    boolean before(String a, String b) {
        if (a.equals(b) || inconsistent.contains(a) || inconsistent.contains(b))
            return false;
        var p = path(a, b);
        return p != null
                && p.stream().noneMatch(s -> inconsistent.contains(s.from) || inconsistent.contains(s.to));
    }
    Object timeline(JsonObject q) {
        var rows = new ArrayList<Object>();
        var pending = new TreeSet<>(edges.keySet());
        pending.removeAll(inconsistent);
        int layer = 0;
        while (!pending.isEmpty()) {
            var open = pending.stream().filter(x -> pending.stream().noneMatch(y -> before(y, x))).toList();
            if (open.isEmpty())
                break;
            for (String id : open) rows.add(timeRow(id, layer));
            pending.removeAll(open);
            layer++;
        }
        for (String id : inconsistent) rows.add(timeRow(id, null));
        for (var c : g.claims.values())
            if (!edges.containsKey(c.id()) && !MENTIONS.contains(c.fact().kind()))
                rows.add(timeRow(c.id(), null));
        return fields("events", page(rows, q), "issues", issues, "ordering",
                "layers give a display order only; predecessor chains establish strict order");
    }
    Object timeRow(String id, Integer layer) {
        var c = g.claim(id);
        var ds = g.active.stream()
                         .filter(d
                                 -> d.a().equals(id)
                                         && Set.of("date", "disclose", "starts", "ends").contains(d.action()))
                         .toList();
        var disclosure = ds.stream()
                                 .filter(d -> d.action().equals("disclose"))
                                 .min(Comparator.comparingInt(d -> d.detail().get("sourceOrder").getAsInt()))
                                 .orElse(null);
        return fields("claim", id, "predicate", c.fact().kind(), "subject", c.fact().subject(), "value",
                c.fact().value(), "firstRecordedDisclosure", disclosure, "project", c.w().project(), "source",
                c.ref(), "status", g.status(c), "wording", c.fact().qualifiers().get("time"), "beforeWording",
                c.fact().qualifiers().get("before"), "afterWording", c.fact().qualifiers().get("after"),
                "displayLayer", layer, "inconsistent", inconsistent.contains(id), "authorAnchors", ds,
                "predecessors",
                edges.values().stream().flatMap(List::stream).filter(s -> s.to.equals(id)).toList());
    }
    boolean validAt(String id, String point) {
        if (inconsistent.contains(id) || inconsistent.contains(point) || !edges.containsKey(point))
            return false;
        if (id.equals(point))
            return true;
        var starts = g.active.stream().filter(d -> d.a().equals(id) && d.action().equals("starts")).toList();
        var ends = g.active.stream().filter(d -> d.a().equals(id) && d.action().equals("ends")).toList();
        // Both endpoints are required; an undated membership cannot persist by default.
        return !starts.isEmpty() && !ends.isEmpty()
                && starts.stream().allMatch(d -> d.b().equals(point) || before(d.b(), point))
                && ends.stream().allMatch(d -> before(point, d.b()));
    }
    Object validity(String claim, String point) {
        var evidence = new ArrayList<Object>();
        for (var d : g.active)
            if (d.a().equals(claim) && Set.of("starts", "ends").contains(d.action()))
                evidence.add(fields("decision", d, "chain",
                        d.action().equals("starts") ? path(d.b(), point) : path(point, d.b())));
        return evidence;
    }
    Object possession(JsonObject q) {
        String at = need(q, "at"), boundary = need(q, "boundary"), item = g.mention(need(q, "item")).id();
        if (!Set.of("before", "after").contains(boundary))
            throw new IllegalArgumentException("Choose before or after");
        if (edges.containsKey(at) && !inconsistent.contains(at) && boundary.equals("after")) {
            var c = g.claim(at);
            if (c.fact().kind().equals("transfer") && "positive".equals(c.fact().qualifiers().get("polarity"))
                    && g.same(item, c.roles().get("value")) && c.roles().containsKey("recipient"))
                return fields("status", "established", "boundary", boundary, "possibleHolders",
                        List.of(g.root(c.roles().get("recipient"))), "evidence", g.relation(c, null));
        }
        if (!q.has("carry") || !q.get("carry").getAsBoolean() || !edges.containsKey(at)
                || inconsistent.contains(at))
            return fields("status", "unknown", "reason", "missing assumption or consistent established event");
        var contested =
                g.claims.values()
                        .stream()
                        .filter(c
                                -> c.fact().kind().equals("transfer") && g.same(item, c.roles().get("value"))
                                        && g.status(c).equals("disputed"))
                        .map(c -> g.relation(c, null))
                        .toList();
        if (!contested.isEmpty())
            return fields("status", "disputed", "counterEvidence", contested);
        var past = new ArrayList<String>();
        var possible = new ArrayList<String>();
        for (var c : g.claims.values()) {
            if (!c.fact().kind().equals("transfer") || !g.same(item, c.roles().get("value"))
                    || !edges.containsKey(c.id()) || !"positive".equals(c.fact().qualifiers().get("polarity")))
                continue;
            if (c.id().equals(at)) {
                if (boundary.equals("after"))
                    past.add(at);
            } else if (before(c.id(), at))
                past.add(c.id());
            else if (!before(at, c.id()))
                possible.add(c.id());
        }
        var latest = past.stream().filter(x -> past.stream().noneMatch(y -> before(x, y))).toList();
        var candidates = new ArrayList<>(latest);
        candidates.addAll(possible);
        var holders = new TreeSet<String>();
        var evidence = new ArrayList<Object>();
        boolean unresolved = false;
        for (String id : candidates) {
            var c = g.claim(id);
            String recipient = c.roles().get("recipient");
            if (recipient != null)
                holders.add(g.root(recipient));
            else
                unresolved = true;
            evidence.add(fields("transfer", g.relation(c, null), "order", before(id, at) ? path(id, at) : null));
        }
        String status = latest.isEmpty() || unresolved ? "unknown"
                : holders.size() > 1                   ? "disputed"
                : possible.isEmpty()                   ? "derived"
                                                       : "unknown";
        return fields("status", status, "assumption", "possession persists until a counter-transfer", "boundary",
                boundary, "at", at, "possibleHolders", holders, "evidence", evidence);
    }
}
