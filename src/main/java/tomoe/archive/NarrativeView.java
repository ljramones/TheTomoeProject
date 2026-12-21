package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.util.*;
import java.util.function.Predicate;

/** Two independent clocks. Restricted renderers receive only these deliberately small projections. */
final class NarrativeView {
    final NarrativeBook book;
    final JsonObject telling;
    final List<JsonObject> order, decisions;
    final Set<String> grants;
    final Predicate<String> scope;
    NarrativeView(NarrativeBook book, JsonObject telling, List<JsonObject> order) throws Exception {
        this(book, telling, order, ref -> true);
    }
    NarrativeView(NarrativeBook book, JsonObject telling, List<JsonObject> order, Predicate<String> scope)
            throws Exception {
        this.scope = scope;
        this.book = book;
        this.telling = telling;
        this.order = order;
        decisions = book.of("intent").stream().filter(d -> active(d, telling)).toList();
        grants = GraphStore.grants(book.db, "author");
    }
    JsonObject beat(JsonObject p) {
        return book.get(need(p, "beat"), "beat");
    }
    int index(String placement) {
        for (int i = 0; i < order.size(); i++)
            if (id(order.get(i)).equals(placement))
                return i;
        return -1;
    }
    boolean allowedAt(String thread, int pos) {
        var policy = book.get(need(telling, "policy"), "telling");
        if (!policy.has("boundaries") || !policy.getAsJsonObject("boundaries").has(thread))
            return true;
        int after = index(policy.getAsJsonObject("boundaries").get(thread).getAsString());
        return after >= 0 && pos > after;
    }
    boolean usable(JsonObject b) throws Exception {
        return !b.get("planned").getAsBoolean() && book.current(b);
    }
    String event(JsonObject b, EntityGraph g) {
        var c = g.claims.get(opt(b, "event"));
        return c != null && c.fingerprint().equals(opt(b, "eventVersion")) && "established".equals(g.status(c))
                ? c.id()
                : "";
    }
    static Map<String, Object> citation(JsonObject s) {
        return fields("ref", need(s, "ref"), "offset", integer(s, "offset"), "length", need(s, "quote").length());
    }
    static String placeKey(JsonObject p) {
        return "p-" + LoreStore.hash(id(p)).substring(0, 24);
    }
    // Bind attribution and experience to the exact, independently visible occurrence, never a nearby name.
    static EntityGraph.Mention role(JsonObject b, String name, JsonObject span, EntityGraph g) {
        var m = g.mentions.get(opt(roles(b), name));
        return m != null && contains(span, m) ? m : null;
    }
    EntityGraph scoped(Collection<JsonObject> spans) throws Exception {
        var revisions = new TreeSet<String>();
        var refs = new TreeSet<String>();
        for (var s : spans) {
            revisions.add(revision(s));
            refs.add(need(s, "ref"));
        }
        var links = new HashSet<Integer>();
        for (var e : list(book.get(need(telling, "policy"), "telling"), "characterLinks")) links.add(e.getAsInt());
        return new EntityGraph(book.db, JSON.toJsonTree(fields("scope", revisions)).getAsJsonObject(), false,
                (w, f)
                        -> book.allowFact(w, f) && f.evidence().stream().allMatch(proof -> {
                    var block =
                            w.blocks().stream().filter(b -> b.id().equals(proof.id())).findFirst().orElseThrow();
                    String ref = w.rev() + ":p" + block.n();
                    return spans.stream().anyMatch(s
                            -> need(s, "ref").equals(ref) && integer(s, "offset") <= proof.offset()
                                    && proof.offset() + proof.quote().length()
                                            <= integer(s, "offset") + need(s, "quote").length());
                }),
                d
                -> book.allowDecision(d) && refs.contains(d.ref())
                        && (!Set.of("link", "reanchor").contains(d.action()) || links.contains(d.id()))
                        && (!d.detail().has("requires") || refs.containsAll(strings(d.detail(), "requires"))));
    }
    boolean permitted(JsonObject span) throws Exception {
        return scope.test(need(span, "ref")) && visible(book.db, need(span, "ref"), grants);
    }
    String revision(JsonObject span) {
        return need(span, "ref").split(":")[0];
    }
    Map<String, Object> restricted(JsonObject q, int pos, boolean after, String view, boolean first)
            throws Exception {
        String thread = opt(q, "thread"), target = opt(q, "proposition");
        if (first && target.isEmpty())
            target = need(q, "thread");
        if (view.equals("character"))
            return character(q, pos, after, thread);
        var rows = new ArrayList<Map<String, Object>>();
        var seen = new HashSet<String>();
        for (int i = view.equals("director") ? pos : 0; i <= pos; i++) {
            if (i == pos && !after)
                break;
            var p = order.get(i);
            var b = beat(p);
            if (!usable(b))
                continue;
            for (var d : decisions) {
                String tid = need(d, "thread");
                if (!need(d, "beat").equals(id(b)) || !thread.isEmpty() && !thread.equals(tid))
                    continue;
                for (var s : objects(d, "signals")) {
                    if (!need(s, "view").equals(view))
                        continue;
                    String basis = need(s, "basis");
                    String proposition = proposition(d, s);
                    if (!target.isEmpty() && !target.equals(proposition))
                        continue;
                    if (basis.equals("confirm") && !allowedAt(proposition, i))
                        continue;
                    if (first && !Set.of("clue", "report", "confirm").contains(basis))
                        continue;
                    var span = objects(b, "spans").get(integer(s, "span"));
                    if (!permitted(span) || first && !seen.add(basis))
                        continue;
                    var row = fields("placement", placeKey(p), "basis", basis, "text", need(s, "text"), "citation",
                            citation(span));
                    if (basis.equals("report")) {
                        var g = scoped(List.of(span));
                        var source = role(b, "speaker", span, g);
                        row.put("speaker", source == null ? null : source.text());
                        var listener = role(b, "listener", span, g);
                        row.put("recipient", listener == null ? null : listener.text());
                    }
                    rows.add(row);
                }
            }
        }
        return page(rows, q);
    }
    static String channel(String basis) {
        return switch (basis) {
            case "heard" -> "listener";
            case "observed" -> "observer";
            default -> "believer";
        };
    }
    Map<String, Object> character(JsonObject q, int pos, boolean after, String thread) throws Exception {
        var point = beat(order.get(pos));
        String actor = need(q, "character");
        // Only revisions explicitly annotated for this experience, plus the permitted point, can
        // participate in character identity resolution or chronological traversal.
        Set<JsonObject> scope = new LinkedHashSet<>();
        for (var s : objects(point, "spans"))
            if (permitted(s))
                scope.add(s);
        for (var d : decisions) {
            var b = book.get(need(d, "beat"), "beat");
            if (!usable(b))
                continue;
            for (var signal : objects(d, "signals"))
                if (need(signal, "view").equals("character")) {
                    var span = objects(b, "spans").get(integer(signal, "span"));
                    if (permitted(span))
                        scope.add(span);
                }
        }
        var g = scoped(scope);
        var clock = new StoryTime(g);
        String at = event(point, g);
        boolean known = usable(point) && clock.edges.containsKey(at) && !clock.inconsistent.contains(at);
        record Experience(String event, String thread, Map<String, Object> row) {}
        var found = new ArrayList<Experience>();
        String who = "";
        try {
            who = g.mention(actor).id();
        } catch (IllegalArgumentException unavailable) { /* uniform empty projection */
        }
        if (known && !who.isEmpty())
            for (var d : decisions) {
                if (!thread.isEmpty() && !thread.equals(need(d, "thread")))
                    continue;
                var b = book.get(need(d, "beat"), "beat");
                if (!usable(b))
                    continue;
                String when = event(b, g);
                if (!(when.equals(at) && after || clock.before(when, at)))
                    continue;
                for (var s : objects(d, "signals")) {
                    if (!need(s, "view").equals("character"))
                        continue;
                    var span = objects(b, "spans").get(integer(s, "span"));
                    if (!permitted(span))
                        continue;
                    if (q.has("proposition") && !proposition(d, s).equals(need(q, "proposition")))
                        continue;
                    String basis = need(s, "basis");
                    var holder = role(b, channel(basis), span, g);
                    if (holder == null || !g.same(holder.id(), who))
                        continue;
                    var row = fields("basis", basis, "text", need(s, "text"), "citation", citation(span),
                            "recipient", holder.text());
                    if (basis.equals("heard")) {
                        var speaker = role(b, "speaker", span, g);
                        row.put("speaker", speaker == null ? null : speaker.text());
                    }
                    found.add(new Experience(when, proposition(d, s), row));
                }
            }
        for (var x : found)
            if (Set.of("belief", "correction").contains(x.row.get("basis")))
                x.row.put("superseded",
                        found.stream().anyMatch(y
                                -> x.thread.equals(y.thread) && y.row.get("basis").equals("correction")
                                        && clock.before(x.event, y.event)));
        var result = page(found.stream().map(Experience::row).toList(), q);
        result.put("state", found.isEmpty() ? "unknown" : "supported experience");
        return result;
    }
    Object author(JsonObject q, int pos, boolean after) throws Exception {
        var p = order.get(pos);
        var b = beat(p);
        var g = book.graph();
        var bindings = new TreeMap<String, Object>();
        for (var e : roles(b).entrySet()) {
            String m = e.getValue().getAsString();
            bindings.put(
                    e.getKey(), g.mentions.containsKey(m) ? g.card(m) : fields("mention", m, "status", "review"));
        }
        var intents = book.of("intent").stream().filter(d -> need(d, "beat").equals(id(b))).toList();
        var result = fields("placement", p, "beat", b, "current", book.current(b), "bindings", bindings,
                "decisions", page(intents, q), "storyEvent", event(b, g), "threads",
                intents.stream().map(d -> book.get(need(d, "thread"), "thread")).distinct().toList());
        var event = g.claims.get(opt(b, "event"));
        if (event != null)
            result.put("eventEvidence", g.relation(event, null));
        result.put("audienceAtCutoff", restricted(q, pos, after, "audience", false));
        if (q.has("item")) {
            var req = JSON.toJsonTree(fields("at", event(b, g), "item", need(q, "item"), "boundary",
                                              after ? "after" : "before", "carry", true))
                              .getAsJsonObject();
            result.put("possession", new StoryTime(g).possession(req));
        }
        return result;
    }
    static Map<String, Object> unavailable(JsonObject q) {
        var answer = page(List.of(), q);
        if ("character".equals(opt(q, "view")))
            answer.put("state", "unknown");
        return answer;
    }
    boolean releasedPoint(JsonObject beat) throws Exception {
        if (!usable(beat))
            return false;
        for (var d : decisions)
            if (need(d, "beat").equals(id(beat)))
                for (var s : objects(d, "signals"))
                    if (permitted(objects(beat, "spans").get(integer(s, "span"))))
                        return true;
        return false;
    }
    Object query(JsonObject q, boolean first) throws Exception {
        String perspective = choice(q, "view", first ? "audience" : "author audience character director");
        boolean after = choice(q, "boundary", "before after").equals("after");
        String selector = need(q, "placement");
        int pos = index(selector);
        if (pos < 0)
            for (int i = 0; i < order.size(); i++)
                if (placeKey(order.get(i)).equals(selector)) {
                    pos = i;
                    break;
                }
        if (!perspective.equals("author") && (pos < 0 || !releasedPoint(beat(order.get(pos)))))
            return unavailable(q);
        check(pos >= 0, "Placement unavailable");
        return perspective.equals("author") ? author(q, pos, after)
                                            : restricted(q, pos, after, perspective, first);
    }
}
