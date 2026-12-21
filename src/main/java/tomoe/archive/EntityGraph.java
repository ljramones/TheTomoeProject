package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.util.*;

/** Disposable, disclosure-scoped projection. No entity membership is inferred from a name. */
final class EntityGraph {
    record Mention(String id, String text, String ref, Integer offset, String project) {}
    record Claim(String id, Window w, Fact fact, String arm, String review, Map<String, String> roles) {
        String ref() {
            return w.rev() + ":p" + w.first();
        }
        String fingerprint() {
            return LoreStore.hash(JSON.toJson(fact));
        }
    }
    record Decision(int id, String action, String a, String b, String ref, JsonObject detail) {}
    final Database db;
    final String arm;
    final Set<String> scope;
    final Map<String, Mention> mentions = new TreeMap<>();
    final Map<String, Set<String>> origins = new TreeMap<>(), names = new TreeMap<>();
    final Map<String, Claim> claims = new LinkedHashMap<>();
    final Map<String, String> parents = new HashMap<>();
    final List<Decision> history = new ArrayList<>(), active = new ArrayList<>();
    final Map<String, String> representatives = new LinkedHashMap<>();
    final Map<String, Decision> established = new HashMap<>();
    int stale, staleDecisions, ambiguousArguments;

    EntityGraph(Database db, JsonObject q) throws Exception {
        this(db, q, false);
    }
    EntityGraph(Database db, JsonObject q, boolean sealedAssessment) throws Exception {
        this(db, q, sealedAssessment, (window, fact) -> true, decision -> true);
    }
    EntityGraph(Database db, JsonObject q, boolean sealedAssessment,
            java.util.function.BiPredicate<Window, Fact> allowFact,
            java.util.function.Predicate<Decision> allowDecision) throws Exception {
        this.db = db;
        arm = q.has("arm") ? need(q, "arm") : "author";
        if (!Set.of("author", "java", "inkling", "mistral", "qwen").contains(arm))
            throw new IllegalArgumentException("Unknown arm");
        scope = q.has("scope") ? new HashSet<>() : null;
        if (scope != null)
            q.getAsJsonArray("scope").forEach(e -> scope.add(e.getAsString()));
        if (scope != null && !grants(db, arm).containsAll(scope))
            throw new IllegalArgumentException("Scope needs author disclosure grants");
        String claimPrefix = claimPrefix(db);
        for (var r : db.rows(LoreCommand.CLAIMS + LoreCommand.LATEST
                             + (sealedAssessment
                                             ? ""
                                             : " and (w.split!='pilot' or exists(select 1 from graph_expectation "
                                                     + "e where e.window=w.id and e.source_key=w.source_key))")
                             + " and r.arm in (?,'author') order by c.id",
                     arm)) {
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (scope != null && (!scope.contains(w.rev()) || r.get("reveal") != null))
                continue;
            if (!LoreStore.current(db, w)) {
                if (scope == null)
                    stale++;
                continue;
            }
            if ("reject".equals(r.get("review")))
                continue;
            Fact f = JSON.fromJson(str(r, r.get("correction") == null ? "fact" : "correction"), Fact.class);
            if (!allowFact.test(w, f))
                continue;
            var roles = new LinkedHashMap<String, String>();
            var surfaces = new LinkedHashMap<String, String>();
            surfaces.put("subject", f.subject());
            if (!f.value().isEmpty() && !Set.of("appearance", "visible_state", "observation").contains(f.kind()))
                surfaces.put("value", f.value());
            for (String role : List.of("recipient", "observer", "holder", "audience", "owner", "place"))
                if (f.qualifiers().containsKey(role))
                    surfaces.put(role, f.qualifiers().get(role));
            for (var pair : surfaces.entrySet()) {
                String text = pair.getValue(), id = LoreViews.mentionHandle(w, f, text);
                var positions = new TreeMap<String, Mention>();
                for (var proof : f.evidence()) {
                    var block =
                            w.blocks().stream().filter(b -> b.id().equals(proof.id())).findFirst().orElseThrow();
                    for (int pos = proof.quote().indexOf(text); pos >= 0;
                            pos = proof.quote().indexOf(text, pos + 1)) {
                        int at = proof.offset() + pos;
                        String ref = w.rev() + ":p" + block.n();
                        positions.put(ref + "/" + at, new Mention(id, text, ref, at, w.project()));
                    }
                }
                if (positions.size() != 1) {
                    ambiguousArguments++;
                    continue;
                }
                mentions.put(id, positions.firstEntry().getValue());
                roles.put(pair.getKey(), id);
                names.computeIfAbsent(norm(text), k -> new TreeSet<>()).add(id);
                String origin = MENTIONS.contains(f.kind()) && pair.getKey().equals("subject")
                        ? str(r, "arm").equals("java")           ? "java-pattern"
                                : str(r, "arm").equals("author") ? "author-entered"
                                                                 : "model"
                        : "argument-derived";
                origins.computeIfAbsent(id, k -> new TreeSet<>()).add(origin);
            }
            String id = claimPrefix + r.get("id");
            claims.put(id, new Claim(id, w, f, str(r, "arm"), str(r, "review"), roles));
        }
        for (var r : db.rows("select * from graph_decision where arm=? order by id", arm)) {
            var d = new Decision((int) r.get("id"), str(r, "action"), str(r, "a"), str(r, "b"), str(r, "ref"),
                    JSON.fromJson(str(r, "detail"), JsonObject.class));
            if (!allowDecision.test(d))
                continue;
            boolean permitted = visible(db, d.ref, scope);
            if (permitted && d.detail.has("requires"))
                for (var ref : d.detail.getAsJsonArray("requires"))
                    permitted &= visible(db, ref.getAsString(), scope);
            if (!permitted) {
                if (scope == null)
                    staleDecisions++;
                continue;
            }
            if (!exists(d.a) || !exists(d.b)) {
                if (scope == null)
                    staleDecisions++;
                continue;
            }
            if (d.a.startsWith("c-")
                    && !claims.get(d.a).fingerprint().equals(d.detail.get("fingerprint").getAsString())) {
                staleDecisions++;
                continue;
            }
            if (d.b.startsWith("c-")
                    && !claims.get(d.b).fingerprint().equals(d.detail.get("otherFingerprint").getAsString())) {
                staleDecisions++;
                continue;
            }
            if (d.action.equals("undo")
                    && history.stream().noneMatch(h -> h.id == d.detail.get("target").getAsInt()))
                continue;
            if (scope != null)
                d.detail.remove("reason");
            history.add(d);
        }
        Set<Integer> undone = new HashSet<>();
        for (var d : history.reversed()) {
            if (undone.contains(d.id))
                continue;
            if (d.action.equals("undo"))
                undone.add(d.detail.get("target").getAsInt());
            else
                active.add(d);
        }
        Collections.reverse(active);
        for (var d : active) {
            if (d.action.equals("link")) {
                String a = root(d.a), b = root(d.b);
                if (!a.equals(b))
                    parents.put(a.compareTo(b) > 0 ? a : b, a.compareTo(b) > 0 ? b : a);
            }
            if (d.action.equals("create"))
                representatives.putIfAbsent(d.a, d.a);
            if (d.action.equals("reanchor") && representatives.containsKey(d.a))
                representatives.put(d.a, d.b);
            if (d.action.equals("establish"))
                established.put(d.a, d);
        }
    }
    boolean exists(String s) {
        return s.isEmpty() || mentions.containsKey(s) || claims.containsKey(s);
    }
    String root(String id) {
        while (parents.containsKey(id)) id = parents.get(id);
        return id;
    }
    boolean same(String a, String b) {
        return a != null && b != null && root(a).equals(root(b));
    }
    Claim claim(String id) {
        var c = claims.get(id);
        if (c == null)
            throw new IllegalArgumentException("Claim unavailable");
        return c;
    }
    Mention mention(String id) {
        if (id.matches("[me]-[a-f0-9]{8,23}")) {
            String prefix = "m-" + id.substring(2);
            var keys = id.startsWith("e-") ? representatives.keySet() : mentions.keySet();
            var hits = keys.stream().filter(k -> k.startsWith(prefix)).limit(2).toList();
            if (hits.size() != 1)
                throw new IllegalArgumentException("Short handle absent or ambiguous");
            id = id.substring(0, 2) + hits.getFirst().substring(2);
        }
        if (id.startsWith("e-")) {
            String anchor = id.replaceFirst("^e-", "m-");
            if (!representatives.containsKey(anchor))
                throw new IllegalArgumentException("Entity unavailable");
            id = representatives.get(anchor);
        }
        var m = mentions.get(id);
        if (m == null)
            throw new IllegalArgumentException("Mention unavailable");
        return m;
    }
    String status(Claim c) {
        var q = c.fact.qualifiers();
        if ("plan".equals(q.get("account")) || c.w.labels().contains("\"planning\""))
            return "plan";
        if (Set.of("belief", "speech", "reference").contains(q.getOrDefault("account", "unknown")))
            return "attributed";
        if (world(c))
            return opposed(c).isEmpty() ? "established" : "disputed";
        return "unresolved";
    }
    boolean world(Claim c) {
        return established.containsKey(c.id) && Set.of("accept", "correct").contains(c.review) && canEstablish(c);
    }
    List<String> opposed(Claim c) {
        if (!world(c))
            return List.of();
        return established.keySet()
                .stream()
                .map(claims::get)
                .filter(o
                        -> world(o) && o.fact.kind().equals(c.fact.kind())
                                && !o.fact.qualifiers().get("polarity").equals(c.fact.qualifiers().get("polarity"))
                                && o.roles.keySet().equals(c.roles.keySet())
                                && c.roles.entrySet().stream().allMatch(
                                        r -> same(r.getValue(), o.roles.get(r.getKey())))
                                && (c.roles.containsKey("value") || c.fact.value().equals(o.fact.value())))
                .sorted(Comparator.comparing(Claim::id))
                .map(Claim::id)
                .toList();
    }
    boolean canEstablish(Claim c) {
        var q = c.fact.qualifiers();
        if (!c.roles.containsKey("subject")
                || c.fact.kind().equals("transfer")
                        && (!c.roles.containsKey("recipient") || !c.roles.containsKey("value")))
            return false;
        return "narration".equals(q.get("account")) && "asserted".equals(q.get("modality"))
                && Set.of("positive", "negative").contains(q.getOrDefault("polarity", "unknown"))
                && !c.w.labels().contains("\"planning\"");
    }
    List<String> aliases(String m) {
        return mentions.values()
                .stream()
                .filter(x -> same(x.id, m))
                .map(Mention::text)
                .distinct()
                .sorted()
                .toList();
    }
    Object card(String id) {
        var m = mention(id);
        var ds = active.stream()
                         .filter(d
                                 -> d.action.equals("link") && same(d.a, id)
                                         || Set.of("create", "reanchor").contains(d.action)
                                                 && same(representatives.get(d.a), id))
                         .toList();
        var entity = representatives.entrySet()
                             .stream()
                             .filter(e -> same(e.getValue(), id))
                             .map(e -> "e-" + e.getKey().substring(2))
                             .findFirst()
                             .orElse(null);
        String shortId = id.substring(0, 12);
        return fields("mention", m, "shortHandle",
                mentions.keySet().stream().filter(k -> k.startsWith(shortId)).limit(2).count() == 1 ? shortId : id,
                "entity", entity, "origins", origins.get(id), "names", aliases(id), "sourceKinds",
                claims.values()
                        .stream()
                        .filter(c -> MENTIONS.contains(c.fact.kind()) && id.equals(c.roles.get("subject")))
                        .map(c -> c.fact.kind())
                        .distinct()
                        .toList(),
                "timeAndRoleClues", clues(id), "identityDecisions", ds, "claims", affected(id));
    }
    List<String> affected(String id) {
        return claims.values()
                .stream()
                .filter(c -> c.roles.values().stream().anyMatch(m -> same(m, id)))
                .map(Claim::id)
                .toList();
    }
    Decision conflict(String a, String b) {
        return active.stream()
                .filter(d
                        -> d.action.equals("distinct")
                                && ((same(a, d.a) && same(b, d.b)) || (same(a, d.b) && same(b, d.a))))
                .findFirst()
                .orElse(null);
    }
    static String pair(String a, String b) {
        return a.compareTo(b) < 0 ? a + "/" + b : b + "/" + a;
    }
    List<Map<String, Object>> queue() {
        var reasons = new TreeMap<String, Set<String>>();
        for (var bucket : names.values()) {
            var seen = new ArrayList<String>();
            for (String id : bucket) {
                for (String prev : seen)
                    reasons.computeIfAbsent(pair(prev, id), k -> new TreeSet<>()).add("same normalized spelling");
                seen.add(id);
            }
        }
        for (var c : claims.values())
            if (c.fact.kind().equals("alias") && c.roles.containsKey("subject") && c.roles.containsKey("value"))
                reasons.computeIfAbsent(pair(c.roles.get("subject"), c.roles.get("value")), k -> new TreeSet<>())
                        .add("alias in " + c.id);
        var compatible = new TreeMap<String, List<String>>();
        for (var m : mentions.values()) {
            String full = norm(m.text), bare = full.replaceFirst("^(?:dr|mr|mrs|ms|sir|dame|lady|lord)\\.? +", "");
            compatible.computeIfAbsent(bare, k -> new ArrayList<>()).add(m.id);
        }
        for (var bucket : compatible.values())
            for (int i = 0; i < bucket.size(); i++)
                for (int j = i + 1; j < bucket.size(); j++) {
                    String a = bucket.get(i), b = bucket.get(j);
                    if (!norm(mentions.get(a).text).equals(norm(mentions.get(b).text)))
                        reasons.computeIfAbsent(pair(a, b), k -> new TreeSet<>())
                                .add("compatible spelling after honorific");
                }
        var result = new ArrayList<Map<String, Object>>();
        for (var item : reasons.entrySet()) {
            var ends = item.getKey().split("/");
            String a = ends[0], b = ends[1];
            if (same(a, b))
                continue;
            var blocking = conflict(a, b);
            if (active.stream().anyMatch(d -> d.action.equals("create") && (same(a, d.a) || same(b, d.a))))
                item.getValue().add("reviewed entity spelling");
            var dispositions = active.stream()
                                       .filter(d
                                               -> Set.of("defer", "reject").contains(d.action)
                                                       && pair(d.a, d.b).equals(item.getKey()))
                                       .toList();
            var clues = new TreeSet<String>();
            var contextA = clues(a);
            contextA.retainAll(clues(b));
            clues.addAll(contextA);
            result.add(fields("left", mentions.get(a), "right", mentions.get(b), "reasons", item.getValue(),
                    "sharedClues", clues, "leftClues", clues(a), "rightClues", clues(b), "contrary", blocking,
                    "priorDecisions", dispositions, "impact", List.of(affected(a), affected(b))));
        }
        return result;
    }
    Set<String> clues(String id) {
        var clues = new TreeSet<String>();
        for (String cid : affected(id)) {
            var c = claims.get(cid);
            clues.add("predicate " + c.fact.kind());
            for (String k : List.of("place", "time"))
                if (c.fact.qualifiers().containsKey(k))
                    clues.add(k + " " + c.fact.qualifiers().get(k));
            c.roles.forEach((role, m) -> {
                if (!same(m, id))
                    clues.add("associate " + mentions.get(m).text);
            });
        }
        return clues;
    }
    Map<String, Object> relation(Claim c, String perspective) {
        var roles = new TreeMap<String, Object>();
        c.roles.forEach((r, m)
                                -> roles.put(r,
                                        fields("mention", m, "names", aliases(m), "identityEvidence",
                                                active.stream()
                                                        .filter(d
                                                                -> Set.of("link", "create").contains(d.action)
                                                                        && same(m, d.a))
                                                        .toList())));
        boolean incoming = perspective != null && !same(c.roles.get("subject"), perspective);
        String inverse = switch (c.fact.kind()) {
            case "parent_of" -> "child_of";
            case "raised" -> "raised_by";
            case "member_of" -> "has_member";
            case "located_in" -> "contains";
            case "participated_in" -> "had_participant";
            default -> "incoming " + c.fact.kind();
        };
        return fields("claim", c.id, "predicate", c.fact.kind(), "display", incoming ? inverse : c.fact.kind(),
                "status", status(c), "roles", roles, "original", c.fact, "opposingClaims", opposed(c), "arm",
                c.arm, "labels", JSON.fromJson(c.w.labels(), List.class), "review", c.review, "ref", c.ref(),
                "evidence",
                c.fact.evidence()
                        .stream()
                        .map(p
                                -> c.w.rev() + ":p"
                                        + c.w.blocks()
                                                .stream()
                                                .filter(b -> b.id().equals(p.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .n())
                        .toList(),
                "decision", established.get(c.id));
    }
}
