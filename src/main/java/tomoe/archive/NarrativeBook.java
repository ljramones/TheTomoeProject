package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import com.google.gson.*;
import java.util.*;

/** Current author registrations projected from an append-only batch journal. */
final class NarrativeBook {
    final Database db;
    final SortedMap<String, JsonObject> records = new TreeMap<>();
    private EntityGraph author;
    final ContinuitySource overlay;
    NarrativeBook(Database db) throws Exception {
        this(db, null);
    }
    NarrativeBook(Database db, ContinuitySource overlay) throws Exception {
        this.db = db;
        this.overlay = overlay;
        if (overlay != null && !ContinuityRecords.exists(db, "narrative_change"))
            return;
        for (var row : db.rows("select n.body from narrative_change n join (select handle,max(batch) batch from "
                     + "narrative_change group by handle) head using(handle,batch) where n.body is not null")) {
            var r = JSON.fromJson(str(row, "body"), JsonObject.class);
            records.put(id(r), r);
        }
    }
    EntityGraph graph() throws Exception {
        if (author == null)
            author = new EntityGraph(db, new JsonObject(), false, this::allowFact, this::allowDecision);
        return author;
    }
    boolean allowFact(LoreFacts.Window w, LoreFacts.Fact f) {
        if (overlay == null)
            return true;
        return f.evidence().stream().allMatch(p
                -> w.blocks().stream().anyMatch(b
                        -> b.id().equals(p.id())
                                && overlay.eligible(w.rev() + ":p" + b.n(), p.offset(), p.quote())));
    }
    boolean allowDecision(EntityGraph.Decision d) {
        return overlay == null
                || overlay.eligibleRef(d.ref())
                && strings(d.detail(), "requires").stream().allMatch(overlay::eligibleRef);
    }
    static void init(Database db) throws Exception {
        GraphStore.init(db);
        db.execute("create table if not exists narrative_batch(id integer primary key, reverses integer "
                + "references narrative_batch)");
        db.execute("create table if not exists narrative_change(batch integer references narrative_batch, handle "
                + "text not null, body text, prior text, primary key(batch,handle))");
    }
    static void check(boolean ok, String why) {
        if (!ok)
            throw new IllegalArgumentException(why);
    }
    static String id(JsonObject r) {
        return need(r, "id");
    }
    static String opt(JsonObject r, String k) {
        return r.has(k) ? need(r, k) : "";
    }
    static JsonArray list(JsonObject r, String k) {
        return r.has(k) ? r.getAsJsonArray(k) : new JsonArray();
    }
    static List<JsonObject> objects(JsonObject r, String k) {
        return list(r, k).asList().stream().map(JsonElement::getAsJsonObject).toList();
    }
    static List<String> strings(JsonObject r, String k) {
        return list(r, k)
                .asList()
                .stream()
                .map(x -> {
                    check(x.isJsonPrimitive() && x.getAsJsonPrimitive().isString(), "Expected text list");
                    return x.getAsString();
                })
                .toList();
    }
    static void keys(JsonObject r, String allowed) {
        check(Set.of(allowed.split(" ")).containsAll(r.keySet()), "Unrecognized field");
    }
    static int integer(JsonObject r, String key) {
        check(r.has(key) && r.get(key).isJsonPrimitive() && r.getAsJsonPrimitive(key).isNumber(),
                "Expected integer");
        return r.get(key).getAsBigDecimal().intValueExact();
    }
    static void token(String s) {
        check(s.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,79}"), "Invalid local handle");
    }
    static String choice(JsonObject r, String key, String options) {
        String value = need(r, key);
        check(Set.of(options.split(" ")).contains(value), "Unknown " + key);
        return value;
    }
    JsonObject get(String key, String type) {
        var r = records.get(key);
        check(r != null && need(r, "type").equals(type), "Record unavailable");
        return r;
    }
    List<JsonObject> of(String type) {
        return records.values().stream().filter(r -> need(r, "type").equals(type)).toList();
    }
    String universe() throws Exception {
        return db.scalar("select uuid from archive").toString();
    }
    Object apply(JsonObject q) throws Exception {
        keys(q, "version universe records");
        check(integer(q, "version") == 1 && universe().equals(need(q, "universe")), "Unknown format or archive");
        var before = new TreeMap<>(records);
        var submitted = new LinkedHashSet<String>();
        for (var r : objects(q, "records")) {
            String key = id(r);
            token(key);
            check(submitted.add(key), "Duplicate handle in batch");
            var old = records.put(key, r);
            if (old != null)
                check(need(old, "type").equals(need(r, "type")), "Handle type is fixed");
        }
        for (String key : submitted) {
            var r = records.get(key);
            if (!r.equals(before.get(key)) && need(r, "type").equals("beat"))
                validateBeat(r, before.get(key));
        }
        // Validate the resulting references, including unchanged records pointing into this batch.
        for (var r : records.values()) switch (need(r, "type")) {
                case "beat" -> {
                }
                case "thread" -> {
                    keys(r, "type id name disposition");
                    need(r, "name");
                    choice(r, "disposition", "planned open resolved intentionally-unanswered abandoned");
                }
                case "intent" -> validateIntent(r, !r.equals(before.get(id(r))));
                case "telling" -> validateTelling(r, before.get(id(r)));
                default -> throw new IllegalArgumentException("Unknown record type");
            }
        submitted.removeIf(k -> records.get(k).equals(before.get(k)));
        if (submitted.isEmpty())
            return fields("changed", 0);
        db.update("insert into narrative_batch default values");
        int batch = db.number("select last_insert_rowid()");
        for (String k : submitted)
            db.update("insert into narrative_change values(?,?,?,?)", batch, k, JSON.toJson(records.get(k)),
                    before.containsKey(k) ? JSON.toJson(before.get(k)) : null);
        return fields("changed", submitted.size(), "batch", batch);
    }
    Object undo(JsonObject q) throws Exception {
        int target = integer(q, "batch");
        var batches = db.rows("select id,reverses from narrative_batch order by id desc");
        Set<Integer> reversed = new HashSet<>();
        int active = 0;
        for (var row : batches) {
            int id = ((Number) row.get("id")).intValue();
            if (reversed.contains(id))
                continue;
            if (row.get("reverses") instanceof Number previous)
                reversed.add(previous.intValue());
            else {
                active = id;
                break;
            }
        }
        check(target > 0 && !batches.isEmpty()
                        && (target == active || target == ((Number) batches.getFirst().get("id")).intValue()),
                "Undo requires the latest active registration or latest reversal");
        db.update("insert into narrative_batch(reverses) values(?)", target);
        int next = db.number("select last_insert_rowid()");
        db.update("insert into narrative_change select ?, handle, prior, body from narrative_change where batch=?",
                next, target);
        return fields("batch", next, "reversed", target);
    }
    static JsonObject roles(JsonObject b) {
        return b.has("roles") ? b.getAsJsonObject("roles") : new JsonObject();
    }
    void validateBeat(JsonObject r, JsonObject old) throws Exception {
        keys(r, "type id name description planned spans roles event eventVersion");
        need(r, "name");
        need(r, "description");
        var spans = objects(r, "spans");
        check(r.has("planned") && r.getAsJsonPrimitive("planned").isBoolean(), "Declare planned status");
        check(!spans.isEmpty() || r.get("planned").getAsBoolean(), "Uncited beat must be planned");
        var previous = old == null ? List.<JsonObject>of() : objects(old, "spans");
        check(spans.size() >= previous.size(), "Existing evidence must be preserved");
        for (int i = 0; i < spans.size(); i++) {
            var s = spans.get(i);
            keys(s, "ref offset quote occurrence");
            String ref = need(s, "ref"), quote = need(s, "quote");
            var m = REF.matcher(ref);
            check(m.matches() && visible(db, ref, null), "Current citation required");
            var row = db.rows("select f.occurrence,p.raw from current_file f join paragraph p on "
                                        + "p.payload=f.payload where f.revision=? and p.n=?",
                                m.group(1), m.group(2))
                              .getFirst();
            String occ = str(row, "occurrence"), text = Retrieval.readable(str(row, "raw"));
            int at = integer(s, "offset");
            check(at >= 0 && text.startsWith(quote, at), "Span does not match cited position");
            check(!s.has("occurrence") || need(s, "occurrence").equals(occ), "Occurrence mismatch");
            s.addProperty("occurrence", occ);
            if (i < previous.size())
                check(s.equals(previous.get(i)), "Existing evidence must be preserved");
        }
        for (var entry : roles(r).entrySet()) {
            token(entry.getKey());
            var m = graph().mention(entry.getValue().getAsString());
            check(m.id().equals(entry.getValue().getAsString()) && spans.stream().anyMatch(s -> contains(s, m)),
                    "Role needs an exact cited mention");
        }
        if (r.has("event")) {
            var c = graph().claim(need(r, "event"));
            check(!r.has("eventVersion") || need(r, "eventVersion").equals(c.fingerprint()),
                    "Story event needs review");
            r.addProperty("eventVersion", c.fingerprint());
        } else
            check(!r.has("eventVersion"), "Story event required");
    }
    static boolean contains(JsonObject s, EntityGraph.Mention m) {
        int at = integer(s, "offset");
        return need(s, "ref").equals(m.ref()) && at <= m.offset()
                && m.offset() + m.text().length() <= at + need(s, "quote").length();
    }
    void validateTelling(JsonObject t, JsonObject old) throws Exception {
        keys(t, "type id name policy placements boundaries characterLinks");
        need(t, "name");
        var root = get(need(t, "policy"), "telling");
        check(need(root, "policy").equals(id(root)), "Policy needs a root telling");
        for (var e : list(t, "characterLinks")) {
            check(e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber(), "Expected a reviewed graph decision");
            int decision = e.getAsBigDecimal().intValueExact();
            if (old == null || !list(old, "characterLinks").contains(e))
                check(graph().active.stream().anyMatch(
                              d -> d.id() == decision && Set.of("link", "reanchor").contains(d.action())),
                        "Character link is unavailable");
        }
        Set<String> places = new HashSet<>();
        for (var p : objects(t, "placements")) {
            keys(p, "id beat scene");
            token(id(p));
            if (p.has("scene"))
                token(need(p, "scene"));
            check(places.add(id(p)), "Duplicate placement");
            get(need(p, "beat"), "beat");
        }
        if (t.has("boundaries"))
            for (var entry : t.getAsJsonObject("boundaries").entrySet()) {
                String key = entry.getKey();
                boolean registered = of("thread").stream().anyMatch(r -> id(r).equals(key))
                        || of("intent")
                                   .stream()
                                   .flatMap(d -> objects(d, "signals").stream())
                                   .anyMatch(s -> opt(s, "proposition").equals(key));
                check(registered, "Unknown boundary proposition");
                String milestone = entry.getValue().getAsString();
                token(milestone);
                // An omitted milestone in an edit keeps its original identity and closes the gate.
                check(objects(root, "placements").stream().anyMatch(p -> id(p).equals(milestone)),
                        "Unknown policy milestone");
            }
        if (!id(root).equals(id(t)))
            check(!t.has("characterLinks"), "Edit character grants on the policy root");
        if (!id(root).equals(id(t)))
            check(!t.has("boundaries"), "Alternative must use its policy boundaries");
    }
    void validateIntent(JsonObject d, boolean changed) throws Exception {
        keys(d, "type id beat thread role status purpose rationale emotion withhold scope dependencies signals");
        var b = get(need(d, "beat"), "beat");
        get(need(d, "thread"), "thread");
        choice(d, "role", "setup clue misdirection promise reveal payoff");
        choice(d, "status", "accepted suggested");
        need(d, "purpose");
        for (String k : List.of("rationale", "emotion", "withhold")) opt(d, k);
        var scopes = strings(d, "scope");
        for (String scope : scopes)
            check(need(get(scope, "telling"), "policy").equals(scope), "Intent scope needs a policy root");
        for (var dep : objects(d, "dependencies")) {
            keys(dep, "any strength reason actor");
            choice(dep, "strength", "required preferred exception");
            need(dep, "reason");
            var options = strings(dep, "any");
            check(!options.isEmpty(), "Dependency needs a setup");
            for (String option : options) get(option, "beat");
            if (dep.has("actor"))
                check(roles(b).has(need(dep, "actor")), "Actor requires a bound role");
        }
        for (var s : objects(d, "signals")) {
            keys(s, "view basis span text proposition");
            if (s.has("proposition"))
                token(need(s, "proposition"));
            String v = choice(s, "view", "audience character director");
            choice(s, "basis", switch (v) {
                case "audience" -> "observation clue report suggestion confirm";
                case "director" -> "instruction visible confirm";
                default -> "heard observed belief correction";
            });
            need(s, "text");
            int i = integer(s, "span");
            var spans = objects(b, "spans");
            check(i >= 0 && i < spans.size(), "Signal needs cited evidence");
            if (changed)
                check(visible(db, need(spans.get(i), "ref"), grants(db, "author")), "Grant signal evidence first");
            check(!scopes.isEmpty(), "Signals need explicit scope");
        }
    }
    boolean current(JsonObject b) throws Exception {
        for (var s : objects(b, "spans"))
            if (overlay != null && !overlay.eligible(need(s, "ref"), integer(s, "offset"), need(s, "quote")))
                return false;
        return currentWithoutOverlay(b);
    }
    boolean currentWithoutOverlay(JsonObject b) throws Exception {
        for (var s : objects(b, "spans"))
            if (!visible(db, need(s, "ref"), null))
                return false;
        return true;
    }
    static String proposition(JsonObject d, JsonObject s) {
        return s.has("proposition") ? need(s, "proposition") : need(d, "thread");
    }
    static boolean active(JsonObject d, JsonObject telling) {
        return need(d, "status").equals("accepted") && strings(d, "scope").contains(need(telling, "policy"));
    }
    Object export() throws Exception {
        return fields("version", 1, "universe", universe(), "records", records.values());
    }
    Object save(JsonObject base, List<JsonObject> placements, JsonObject q) throws Exception {
        String handle = need(q, "saveAs");
        check(!records.containsKey(handle), "Alternative handle already exists");
        var t = base.deepCopy();
        t.remove("boundaries");
        t.remove("characterLinks"); // Alternatives read the current grants from their policy root.
        t.addProperty("id", handle);
        t.addProperty("name", need(q, "name"));
        t.add("placements", JSON.toJsonTree(placements));
        return apply(JSON.toJsonTree(fields("version", 1, "universe", universe(), "records", List.of(t)))
                        .getAsJsonObject());
    }
}
