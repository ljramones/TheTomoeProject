package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.util.*;

/** Editorial effects of declared rules only. The baseline and proposal use the same archive snapshot. */
final class NarrativeImpact {
    static List<JsonObject> edit(List<JsonObject> original, JsonObject q) {
        if (!q.has("edit"))
            return original;
        var e = q.getAsJsonObject("edit");
        keys(e, "action placement scene before");
        String action = choice(e, "action", "cut move");
        check(e.has("placement") != e.has("scene"), "Choose one placement or scene");
        String key = e.has("scene") ? "scene" : "id", value = need(e, e.has("scene") ? "scene" : "placement");
        var selected = original.stream().filter(p -> opt(p, key).equals(value)).toList();
        check(!selected.isEmpty(), "Edit selection unavailable");
        var result = new ArrayList<>(original);
        result.removeAll(selected);
        if (action.equals("move")) {
            int at = result.size();
            if (e.has("before")) {
                at = 0;
                while (at < result.size() && !id(result.get(at)).equals(need(e, "before"))) at++;
                check(at < result.size(), "Move destination unavailable");
            }
            result.addAll(at, selected);
        } else
            check(!e.has("before"), "Cut takes no destination");
        return result;
    }
    record Effect(String kind, String where, String thread, String decision, String reason, List<String> chain,
            Object evidence, String repair, Object characterBasis) {}
    final NarrativeView view;
    final Map<String, Effect> effects = new TreeMap<>();
    final Map<String, List<String>> valid = new HashMap<>(), impaired = new HashMap<>();
    final Map<String, String> coverage = new TreeMap<>();
    NarrativeImpact(NarrativeView view) throws Exception {
        this.view = view;
        var payoffs = new HashSet<String>();
        for (int i = 0; i < view.order.size(); i++) {
            var p = view.order.get(i);
            var b = view.beat(p);
            String beat = id(b);
            boolean current = view.usable(b);
            List<String> shortest = null;
            var decisions = view.decisions.stream().filter(d -> need(d, "beat").equals(beat)).toList();
            if (!current)
                add("source/" + id(p), b.get("planned").getAsBoolean() ? "planned" : "review", p, null,
                        "Placement needs current literary evidence", List.of(beat),
                        "Review the original span or place a written beat.", null);
            if (decisions.stream().allMatch(d -> objects(d, "dependencies").isEmpty()))
                add("gap/" + id(p), "unassessed", p, null, "No dependencies assessed for this placement",
                        List.of(beat), "Record a dependency if one matters here.", null);
            for (var d : decisions) {
                String thread = need(d, "thread");
                if (!current)
                    add("review/" + id(d) + "/" + id(p), "review", p, d,
                            "Decision relies on planned or changed evidence", List.of(beat),
                            "Review the decision against its cited revision.", null);
                boolean hasConfirmation = false, permittedConfirmation = false;
                for (var s : objects(d, "signals")) {
                    if (!need(s, "basis").equals("confirm"))
                        continue;
                    hasConfirmation = true;
                    if (view.allowedAt(proposition(d, s), i)) {
                        var span = objects(b, "spans").get(integer(s, "span"));
                        permittedConfirmation |= view.permitted(span);
                    } else {
                        add("boundary/" + id(d) + "/" + id(p) + "/" + need(s, "view"), "required", p, d,
                                "Annotated confirmation precedes the fixed disclosure boundary", List.of(beat),
                                need(s, "view").equals("director") ? "Protect the face in silhouette."
                                                                   : "Place the confirmation after the milestone.",
                                null);
                    }
                }
                if (current && (!hasConfirmation || permittedConfirmation)
                        && Set.of("payoff", "reveal").contains(need(d, "role")))
                    payoffs.add(thread);
                int n = 0;
                for (var dep : objects(d, "dependencies")) {
                    int depIndex = n++;
                    var alternatives = strings(dep, "any");
                    if (alternatives.stream().anyMatch(valid::containsKey))
                        continue;
                    String severity = need(dep, "strength");
                    var chain = alternatives.stream()
                                        .map(k -> impaired.getOrDefault(k, List.of(k)))
                                        .min(Comparator.comparingInt(List::size))
                                        .orElseThrow();
                    var steps = new ArrayList<>(chain);
                    steps.add(beat);
                    Object experience = null;
                    if (dep.has("actor") && roles(b).has(need(dep, "actor"))) {
                        var request = JSON.toJsonTree(fields("character", need(roles(b), need(dep, "actor"))))
                                              .getAsJsonObject();
                        experience = view.character(request, i, false, thread);
                    }
                    add("dependency/" + id(d) + "/" + depIndex + "/" + id(p), severity, p, d, need(dep, "reason"),
                            steps,
                            severity.equals("exception")
                                    ? "Keep the declared exception under review."
                                    : "Restore or relocate a supporting beat before this placement.",
                            experience);
                    if (severity.equals("required") && (shortest == null || steps.size() < shortest.size()))
                        shortest = steps;
                }
            }
            if (current && shortest == null)
                valid.put(beat, List.of(beat));
            else if (!valid.containsKey(beat)) {
                var chain = shortest == null ? List.of(beat) : shortest;
                impaired.merge(beat, chain, (a, c) -> a.size() <= c.size() ? a : c);
            }
        }
        for (var thread : view.book.of("thread")) {
            String key = id(thread), declared = need(thread, "disposition");
            var choices = view.decisions.stream().filter(d -> need(d, "thread").equals(key)).toList();
            if (choices.isEmpty())
                continue;
            boolean intentional = Set.of("intentionally-unanswered", "abandoned").contains(declared);
            String status = intentional ? declared : payoffs.contains(key) ? "resolved" : "open";
            coverage.put(key, status);
            if (status.equals("open")
                    && choices.stream().anyMatch(
                            d -> Set.of("promise", "payoff", "reveal").contains(need(d, "role")))) {
                var d = choices.stream()
                                .filter(x -> Set.of("payoff", "reveal").contains(need(x, "role")))
                                .findFirst()
                                .orElse(choices.getFirst());
                add("promise/" + key, "open promise", null, d, "This telling has no current eligible payoff",
                        List.of(need(d, "beat")),
                        "Place a payoff or declare the question intentionally unanswered.", null);
            }
        }
        cycles();
    }
    // Shortest return path through unconditional requirements. Alternatives can break a cycle.
    void cycles() {
        var adjacency = new TreeMap<String, List<JsonObject>>();
        for (var d : view.decisions)
            for (var dep : objects(d, "dependencies"))
                if (need(dep, "strength").equals("required") && strings(dep, "any").size() == 1)
                    adjacency.computeIfAbsent(strings(dep, "any").getFirst(), k -> new ArrayList<>()).add(d);
        for (String start : adjacency.keySet()) {
            var todo = new ArrayDeque<String>();
            var prev = new HashMap<String, String>();
            todo.add(start);
            prev.put(start, null);
        search:
            while (!todo.isEmpty()) {
                String x = todo.remove();
                for (var d : adjacency.getOrDefault(x, List.of())) {
                    String next = need(d, "beat");
                    if (next.equals(start)) {
                        var steps = new ArrayList<String>();
                        for (String cur = x; cur != null; cur = prev.get(cur)) steps.add(cur);
                        Collections.reverse(steps);
                        steps.add(start);
                        add("cycle/" + start, "cycle", null, d, "Required beat dependencies form a cycle", steps,
                                "Review one of the cited requirements.", null);
                        break search;
                    }
                    if (!prev.containsKey(next)) {
                        prev.put(next, x);
                        todo.add(next);
                    }
                }
            }
        }
    }
    void add(String key, String kind, JsonObject p, JsonObject d, String reason, List<String> chain, String repair,
            Object experience) {
        var evidence = new LinkedHashMap<String, Object>();
        for (String b : chain)
            evidence.put(
                    b, objects(view.book.get(b, "beat"), "spans").stream().map(NarrativeView::citation).toList());
        effects.put(key,
                new Effect(kind, p == null ? null : id(p), d == null ? null : need(d, "thread"),
                        d == null ? null : id(d), reason, chain, evidence, repair, experience));
    }
    static Object compare(NarrativeView base, NarrativeView proposal, JsonObject q) throws Exception {
        var a = new NarrativeImpact(base);
        var b = new NarrativeImpact(proposal);
        var keys = new TreeSet<>(a.effects.keySet());
        keys.addAll(b.effects.keySet());
        var rows = new ArrayList<Object>();
        for (String kind : List.of("new", "resolved", "persistent"))
            for (String k : keys) {
                var old = a.effects.get(k);
                var now = b.effects.get(k);
                String change = old == null ? "new" : now == null ? "resolved" : "persistent";
                if (change.equals(kind))
                    rows.add(fields("change", change, "finding", now == null ? old : now, "prior",
                            old != null && now != null && !old.equals(now) ? old : null));
            }
        return fields("baseline", base.order.stream().map(NarrativeBook::id).toList(), "proposed",
                proposal.order.stream().map(NarrativeBook::id).toList(), "baselineCoverage", a.coverage,
                "proposedCoverage", b.coverage, "findings", page(rows, q));
    }
}
