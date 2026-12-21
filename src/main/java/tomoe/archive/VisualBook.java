package tomoe.archive;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;

/** An operator's editable catalog and a separate local history of exact revisions and releases. */
final class VisualBook implements AutoCloseable {
    final Path root;
    final McpScope scope;
    final JsonObject catalog, history;
    final JsonObject versions, approvals, releases;
    final Map<String, JsonObject> sheets, scenes;
    final String universe;
    static void require(boolean ok, String why) {
        if (!ok)
            throw new IllegalArgumentException(why);
    }
    static String key(String s) {
        require(s.matches("[a-z][a-z0-9-]{0,47}"), "Use a short lowercase key.");
        return s;
    }
    static String opt(JsonObject j, String k) {
        return j.has(k) ? need(j, k) : "";
    }
    static List<String> strings(JsonObject j, String k) {
        return NarrativeBook.strings(j, k);
    }
    static String hash(Object o) {
        return LoreStore.hash(JSON.toJson(o));
    }
    static JsonObject obj(Object o) {
        return JSON.toJsonTree(o).getAsJsonObject();
    }
    static JsonObject read(Path p) throws Exception {
        return McpScope.read(Database.safePath(p));
    }
    static void save(Path file, JsonObject value) throws Exception {
        Database.safePath(file);
        Path tmp = Files.createTempFile(file.getParent(), ".visual-", ".tmp");
        try {
            Files.writeString(tmp,
                    new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(value) + "\n");
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
    static Map<String, JsonObject> index(JsonObject c, String name) {
        var m = new LinkedHashMap<String, JsonObject>();
        for (JsonObject r : NarrativeBook.objects(c, name))
            require(m.put(key(need(r, "id")), r) == null, "Duplicate catalog key.");
        return m;
    }
    VisualBook(Path dir) throws Exception {
        this(dir, null);
    }
    VisualBook(Path dir, JsonObject replay) throws Exception {
        root = Database.safePath(dir.toAbsolutePath());
        catalog = replay == null ? read(root.resolve("book.json")) : replay.getAsJsonObject("catalog");
        require(catalog.get("version").getAsInt() == 1, "Unknown book version.");
        universe = need(catalog, "universe");
        sheets = index(catalog, "sheets");
        scenes = index(catalog, "scenes");
        Path h = root.resolve("history.json");
        history = replay != null  ? replay.getAsJsonObject("history")
                : Files.exists(h) ? read(h)
                                  : obj(fields("version", 1, "universe", universe, "versions", Map.of(),
                                            "approvals", Map.of(), "releases", Map.of(), "actions", List.of()));
        require(history.get("version").getAsInt() == 1 && universe.equals(need(history, "universe")),
                "Wrong history.");
        versions = history.getAsJsonObject("versions");
        approvals = history.getAsJsonObject("approvals");
        releases = history.getAsJsonObject("releases");
        scope = new McpScope(root.resolve("scope.json"));
        try {
            require(!scope.director && universe.equals(need(scope.config, "universe")),
                    "Wrong author universe.");
            if (replay != null)
                require(scope.digest.equals(need(replay, "snapshot"))
                                && obj(scope.projects).equals(replay.get("projects")),
                        "Original archive and project scope required.");
            for (var s : sheets.values()) checkSheet(s);
            for (var s : scenes.values()) {
                need(s, "name");
                need(s, "telling");
                need(s, "placement");
                need(s, "period");
                for (String id : strings(s, "uses")) key(id);
            }
        } catch (Exception e) {
            scope.close();
            throw e;
        }
    }
    void checkSheet(JsonObject s) {
        key(need(s, "id"));
        need(s, "name");
        require(universe.equals(need(s, "universe")), "Wrong sheet universe.");
        require(Set.of("character", "prop", "location", "direction").contains(need(s, "kind")),
                "Unknown sheet kind.");
    }
    void commit(String action, String target) throws Exception {
        scope.current();
        history.getAsJsonArray("actions").add(obj(fields("action", action, "target", target)));
        save(root.resolve("history.json"), history);
    }
    public void close() throws Exception {
        scope.close();
    }
    record Citation(String universe, String snapshot, String occurrence, String ref, String project,
            String branch, String role, String title, String location, List<String> labels, String quote) {}
    static final String SOURCE = "select f.*, p.n,p.raw,coalesce((select json_group_array(name) from "
            + "(select name from label where occurrence=f.occurrence order by name)),'[]') tags from "
              + "current_file f "
            + "join paragraph p on p.payload=f.payload where f.access='readable' and f.status='extracted' and "
              + "f.branch!='trash' "
            + "and f.alias in(select value from json_each(?)) ";
    Citation citation(Map<String, Object> row) {
        var labels = List.of(JSON.fromJson(str(row, "tags"), String[].class));
        return new Citation(universe, scope.digest, str(row, "occurrence"),
                str(row, "revision") + ":p" + row.get("n"), str(row, "alias"), str(row, "branch"),
                str(row, "role"), str(row, "title"), str(row, "location"), labels, str(row, "raw"));
    }
    List<JsonObject> find(String term) throws Exception {
        require(!term.isBlank() && term.length() <= 512, "Choose a short phrase.");
        return scope.db
                .rows(SOURCE + "and instr(p.folded,?)>0 order by f.alias,f.occurrence,p.n limit 6",
                        JSON.toJson(scope.projects.values()), Importer.fold(term))
                .stream()
                .map(this::citation)
                .map(c -> {
                    var match = obj(c);
                    if (c.quote().length() > 512) {
                        int found = c.quote().toLowerCase(Locale.ROOT).indexOf(term.toLowerCase(Locale.ROOT));
                        int start = Math.max(0, Math.min(found - 80, c.quote().length() - 512));
                        if (Character.isLowSurrogate(c.quote().charAt(start)))
                            start--;
                        int end = Math.min(c.quote().length(), start + 512);
                        if (end < c.quote().length() && Character.isLowSurrogate(c.quote().charAt(end)))
                            end--;
                        match.remove("quote");
                        match.addProperty("excerpt", c.quote().substring(start, end));
                    }
                    return match;
                })
                .toList();
    }
    Citation resolve(String ref) throws Exception {
        var m = GraphStore.REF.matcher(ref);
        require(m.matches(), "Invalid durable passage locator.");
        var rows = scope.db.rows(SOURCE + "and f.revision=? and p.n=?", JSON.toJson(scope.projects.values()),
                m.group(1), m.group(2));
        require(rows.size() == 1, "Original occurrence unavailable.");
        return citation(rows.getFirst());
    }
    void recheck(Citation c) throws Exception {
        require(c.snapshot() != null && c.snapshot().matches("[0-9a-f]{64}"), "Missing source snapshot.");
        var now = obj(resolve(c.ref()));
        var old = obj(c);
        now.remove("snapshot");
        old.remove("snapshot");
        require(old.equals(now), "Original wording or provenance changed.");
    }
    String propose(JsonObject d) throws Exception {
        NarrativeBook.keys(d,
                "id sheet universe feature layer value rationale event period telling placement evidence "
                + "depends "
                        + "hex art asset visibility identity identityDecision before after adaptation reason "
                          + "thread");
        String id = key(need(d, "id"));
        String sheet = key(need(d, "sheet"));
        key(need(d, "feature"));
        require(sheets.containsKey(sheet) && universe.equals(need(d, "universe")),
                "Unknown sheet or universe.");
        require(Set.of("evidence", "interpretation", "choice", "state", "permission")
                        .contains(need(d, "layer")),
                "Unknown authority.");
        require(need(d, "value").length() <= 1200 && need(d, "rationale").length() <= 2400,
                "Shorten the design entry.");
        for (var evidence : NarrativeBook.objects(d, "evidence")) {
            var c = JSON.fromJson(evidence, Citation.class);
            require(scope.digest.equals(c.snapshot()), "Attach a citation from the selected snapshot.");
            recheck(c);
        }
        if (d.has("identity"))
            scope.graph().mention(need(d, "identity"));
        if (d.has("identityDecision"))
            need(d, "identity");
        if (d.has("event"))
            require(scope.graph().claims.containsKey(need(d, "event")), "Unknown event.");
        if (d.has("hex"))
            require(need(d, "hex").matches("#[0-9a-fA-F]{6}"), "Expected an RGB swatch.");
        if (d.has("art"))
            require(VisualArt.TYPES.contains(need(d, "art")), "Unknown diagram.");
        if (d.has("visibility"))
            require(Set.of("visible", "reflected", "covered", "face", "voice", "neutral")
                            .contains(need(d, "visibility")),
                    "Unknown visibility.");
        if (d.has("asset"))
            VisualArt.checkRecord(d.getAsJsonObject("asset"));
        if (d.has("placement"))
            need(d, "telling");
        if (d.has("adaptation"))
            require(d.get("adaptation").isJsonPrimitive() && d.getAsJsonPrimitive("adaptation").isBoolean(),
                    "Invalid adaptation decision.");
        if (d.has("before") || d.has("after")) {
            need(d, "before");
            need(d, "after");
        }
        for (String dep : strings(d, "depends")) require(!key(dep).equals(id), "Cyclic dependency.");
        if (need(d, "layer").equals("evidence"))
            require(!NarrativeBook.objects(d, "evidence").isEmpty(), "Attach exact evidence.");
        var list = versions.has(id) ? versions.getAsJsonArray(id) : new JsonArray();
        if (!list.isEmpty()) {
            var prev = list.get(0).getAsJsonObject();
            require(sheet.equals(need(prev, "sheet")) && need(d, "feature").equals(need(prev, "feature")),
                    "A design retains its sheet and feature.");
        }
        if (!list.contains(d)) {
            list.add(d.deepCopy());
            versions.add(id, list);
            commit("propose", id);
        }
        for (int i = 0; i < list.size(); i++)
            if (list.get(i).equals(d))
                return id + "@" + (i + 1);
        throw new IllegalStateException();
    }
    JsonObject revision(String ref) {
        require(ref.matches("[a-z][a-z0-9-]{0,47}@[1-9][0-9]{0,6}"), "Select an exact design@revision.");
        String[] parts = ref.split("@");
        var a = versions.getAsJsonArray(parts[0]);
        int n = Integer.parseInt(parts[1]);
        require(a != null && n <= a.size(), "Unknown revision.");
        return a.get(n - 1).getAsJsonObject();
    }
    String active(String id) {
        return approvals.has(id) ? need(approvals.getAsJsonObject(id), "revision") : "";
    }
    String fingerprint(String rev, Set<String> visited) throws Exception {
        var d = revision(rev);
        String id = need(d, "id");
        require(visited.add(id), "Cyclic dependency.");
        var proof = new ArrayList<Object>();
        proof.add(d);
        proof.add(need(sheets.get(need(d, "sheet")), "kind"));
        for (var json : NarrativeBook.objects(d, "evidence")) recheck(JSON.fromJson(json, Citation.class));
        if (d.has("asset"))
            VisualArt.image(root, catalog, d.getAsJsonObject("asset"));
        if (d.has("identity")) {
            var g = scope.graph();
            String mention = g.mention(need(d, "identity")).id();
            proof.add(g.card(mention));
        }
        if (d.has("identityDecision")) {
            int target = d.get("identityDecision").getAsBigDecimal().intValueExact();
            var decision = privateGraph()
                                   .active.stream()
                                   .filter(item
                                           -> item.id() == target && item.action().equals("link")
                                                   && (item.a().equals(need(d, "identity"))
                                                           || item.b().equals(need(d, "identity"))))
                                   .findFirst();
            require(decision.isPresent(), "Identity decision reversed or unavailable.");
            proof.add(decision.get());
        }
        if (d.has("event"))
            proof.add(scope.graph().claim(need(d, "event")).fingerprint());
        if (d.has("before"))
            require(new StoryTime(scope.graph()).before(need(d, "before"), need(d, "after")),
                    "Event ordering needs review.");
        for (String dep : strings(d, "depends")) {
            String r = active(dep);
            require(!r.isEmpty(), "Dependent decision needs approval.");
            String f = fingerprint(r, new HashSet<>(visited));
            require(f.equals(need(approvals.getAsJsonObject(dep), "binding")),
                    "Dependent decision needs review.");
            proof.add(List.of(r, f));
        }
        return hash(proof);
    }
    private EntityGraph privateGraph;
    private EntityGraph privateGraph() throws Exception {
        if (privateGraph == null) {
            var revisions = new HashSet<String>();
            for (var row : scope.db.rows(
                         "select revision from current_file where access='readable' and status='extracted' and "
                         + "branch!='trash' and alias in(select value from json_each(?))",
                         JSON.toJson(scope.projects.values())))
                revisions.add(str(row, "revision"));
            java.util.function.Predicate<String> allowed = ref -> revisions.contains(ref.split(":", 2)[0]);
            privateGraph = new EntityGraph(scope.db, new JsonObject(), false,
                    (w, f)
                            -> revisions.contains(w.rev()),
                    decision
                    -> allowed.test(decision.ref())
                            && strings(decision.detail(), "requires").stream().allMatch(allowed));
        }
        return privateGraph;
    }
    String problem(String rev) {
        try {
            var d = revision(rev);
            String f = fingerprint(rev, new HashSet<>());
            if (rev.equals(active(need(d, "id")))
                    && !f.equals(need(approvals.getAsJsonObject(need(d, "id")), "binding")))
                return "Evidence, identity or dependency changed.";
            if ("visible".equals(opt(d, "visibility")) || "reflected".equals(opt(d, "visibility")))
                return "An identifying mark is visible. Review the direct or reflected view.";
            if (d.has("hex") && conflictsWithRed(d)
                    && !(d.has("adaptation") && d.get("adaptation").getAsBoolean()
                            && !opt(d, "reason").isEmpty()))
                return "Conflict with source colour. Record an explicit adaptation decision.";
            return "";
        } catch (Exception e) {
            return "Original reference, artwork, identity or dependent decision needs review.";
        }
    }
    boolean conflictsWithRed(JsonObject d) {
        for (String dep : strings(d, "depends")) {
            if (active(dep).isEmpty())
                continue;
            var family = revision(active(dep));
            if ("colour-family".equals(opt(family, "feature"))
                    && "red".equalsIgnoreCase(opt(family, "value"))) {
                var rgb = java.awt.Color.decode(need(d, "hex"));
                return rgb.getRed() <= Math.max(rgb.getBlue(), rgb.getGreen());
            }
        }
        return false;
    }
    void approve(String rev) throws Exception {
        var d = revision(rev);
        require(problem(rev).isEmpty(), "Resolve the private review warning first.");
        String id = need(d, "id");
        approvals.add(id, obj(fields("revision", rev, "binding", fingerprint(rev, new HashSet<>()))));
        clearGrants(id);
        commit("approve", rev);
    }
    void clearGrants(String id) {
        for (var v : releases.asMap().values()) v.getAsJsonObject().remove(id);
    }
    JsonObject scene(String id) {
        var s = scenes.get(id);
        require(s != null, "Unknown scene.");
        return s;
    }
    JsonObject beat(JsonObject s) throws Exception {
        var rows = scope.db.rows(McpDirector.HEADS + """
            select b.handle as id, b.body ->> '$.event' as event,b.body ->> '$.eventVersion' as eventVersion,
                   b.body ->> '$.planned' as planned,t.body ->> '$.policy' as policy,j.key as position
            from current t,json_each(t.body,'$.placements') j join current b on b.handle=j.value ->> '$.beat'
            where t.handle=? and t.body ->> '$.type'='telling' and j.value ->> '$.id'=? and b.body ->> '$.type'='beat'
            """, need(s, "telling"), need(s, "placement"));
        require(rows.size() == 1, "Placement absent from this telling.");
        var result = obj(rows.getFirst());
        result.entrySet().removeIf(e -> e.getValue().isJsonNull());
        return result;
    }
    List<String> directions(JsonObject s) throws Exception {
        var r = obj(McpDirector.brief(scope, need(s, "telling"), need(s, "placement")));
        return strings(r, "approved");
    }
    int specificity(JsonObject d, JsonObject s, JsonObject beat) {
        for (String k : List.of("period", "telling", "placement"))
            if (d.has(k) && !need(d, k).equals(opt(s, k)))
                return -1;
        if (d.has("event") && !need(d, "event").equals(opt(beat, "event")))
            return -1;
        return (d.has("event") ? 8 : 0) + (d.has("period") ? 4 : 0) + (d.has("placement") ? 2 : 0)
                + (d.has("telling") ? 1 : 0);
    }
    List<String> variants(JsonObject s, String sheet, String feature, JsonObject beat) {
        int best = -1;
        var matches = new ArrayList<String>();
        for (String id : strings(s, "uses")) {
            String r = active(id);
            if (r.isEmpty())
                continue;
            var d = revision(r);
            if (!need(d, "sheet").equals(sheet) || !need(d, "feature").equals(feature))
                continue;
            int score = specificity(d, s, beat);
            if (score < 0 || score < best)
                continue;
            if (score > best) {
                matches.clear();
                best = score;
            }
            matches.add(r);
        }
        return matches;
    }
    String permission(String rev, JsonObject s) throws Exception {
        var d = revision(rev);
        String id = need(d, "id");
        var b = beat(s);
        require(b.get("planned").getAsInt() == 0, "Planned scene.");
        var spans = scope.db.rows(McpDirector.HEADS
                        + ("select j.value ->> '$.ref' as ref from current b,json_each(b.body,'$.spans') j "
                           + "where b.handle=?"),
                need(b, "id"));
        require(!spans.isEmpty(), "Unverified placement.");
        for (var span : spans)
            require(scope.permitted(str(span, "ref")) && GraphStore.visible(scope.db, str(span, "ref"), null),
                    "Unverified placement.");
        require(rev.equals(active(id)) && strings(s, "uses").contains(id) && problem(rev).isEmpty(),
                "Design requires review.");
        require(variants(s, need(d, "sheet"), need(d, "feature"), b).equals(List.of(rev)),
                "Ambiguous or inapplicable variant.");
        require("choice".equals(need(d, "layer")) || "permission".equals(need(d, "layer")),
                "Only reviewed adaptation details may be released.");
        var lines = directions(s);
        require(!lines.isEmpty() || !confirmation(s).isEmpty(),
                "No approved direction or confirmation at this placement.");
        if (Set.of("face", "voice").contains(opt(d, "visibility")))
            require(need(d, "thread").equals(opt(s, "thread")) && !confirmation(s).isEmpty(),
                    "No current confirmation of this identity at this cutoff.");
        if (d.has("asset"))
            require(d.has("visibility") && strings(d.getAsJsonObject("asset"), "uses").contains("screen"),
                    "Asset lacks permission for screen use.");
        // Bind to the actual placement, story beat and currently approved screen wording.
        return hash(List.of(need(s, "telling"), need(s, "placement"), need(s, "period"), need(b, "id"),
                need(b, "policy"), opt(b, "event"), opt(b, "eventVersion"), lines, fingerprint(rev, new HashSet<>()),
                Set.of("face", "voice").contains(opt(d, "visibility")) ? confirmation(s) : ""));
    }
    String confirmation(JsonObject s) throws Exception {
        if (!s.has("thread"))
            return "";
        var b = beat(s);
        if (b.get("planned").getAsInt() != 0)
            return "";
        String thread = need(s, "thread"), policy = need(b, "policy");
        var rows = scope.db.rows(McpDirector.HEADS + """
            select j.value ->> '$.text' as wording,span.value ->> '$.ref' as ref
            from current d,json_each(d.body,'$.signals') j,current b,json_each(b.body,'$.spans') span
            where b.handle=? and d.body ->> '$.type'='intent' and d.body ->> '$.status'='accepted'
            and d.body ->> '$.beat'=b.handle and ? in(select value from json_each(d.body,'$.scope'))
            and j.value ->> '$.view'='audience' and j.value ->> '$.basis'='confirm'
            and coalesce(j.value ->> '$.proposition',d.body ->> '$.thread')=? and span.key=j.value ->> '$.span'
            """, need(b, "id"), policy, thread);
        if (rows.isEmpty())
            return "";
        var bounds = scope.db.rows(McpDirector.HEADS
                        + ("select j.value as boundary from current t,json_each(t.body,'$.boundaries') j where "
                           + "t.handle=? and j.key=?"),
                policy, thread);
        if (!bounds.isEmpty()
                && scope.db.number(McpDirector.HEADS
                                   + ("select count(*) from current t,json_each(t.body,'$.placements') j where "
                                      + "t.handle=? and j.value ->> '$.id'=? and j.key<?"),
                           need(s, "telling"), bounds.getFirst().get("boundary"), b.get("position").getAsInt())
                        != 1)
            return "";
        var grants = GraphStore.grants(scope.db, "author");
        var permitted = new ArrayList<Object>();
        for (var row : rows)
            if (scope.permitted(str(row, "ref")) && GraphStore.visible(scope.db, str(row, "ref"), grants))
                permitted.add(row);
        return permitted.isEmpty() ? "" : hash(List.of(thread, permitted));
    }
    boolean grantCurrent(JsonObject grant, JsonObject scene) {
        try {
            return need(grant, "binding").equals(permission(need(grant, "revision"), scene));
        } catch (Exception stale) {
            return false;
        }
    }
    Map<String, List<String>> staleGrants() {
        var result = new TreeMap<String, List<String>>();
        for (String sceneId : releases.keySet()) {
            var grants = releases.getAsJsonObject(sceneId);
            for (String id : grants.keySet())
                if (!grantCurrent(grants.getAsJsonObject(id), scenes.get(sceneId)))
                    result.computeIfAbsent(sceneId, k -> new ArrayList<>()).add(id);
        }
        return result;
    }
    void release(String rev, String sceneId) throws Exception {
        var binding = permission(rev, scene(sceneId));
        if (!releases.has(sceneId))
            releases.add(sceneId, new JsonObject());
        releases.getAsJsonObject(sceneId).add(
                need(revision(rev), "id"), obj(fields("revision", rev, "binding", binding)));
        commit("release " + sceneId, rev);
    }
    JsonObject impact(String rev) {
        var d = revision(rev);
        String id = need(d, "id");
        var affected = new LinkedHashSet<>(List.of(id));
        boolean grew;
        do {
            grew = false;
            for (String k : approvals.keySet())
                if (!Collections.disjoint(strings(revision(active(k)), "depends"), affected))
                    grew |= affected.add(k);
        } while (grew);
        var pages = new TreeSet<String>();
        var uses = new ArrayList<String>();
        for (String k : affected)
            pages.add(need(sheets.get(need(k.equals(id) ? d : revision(active(k)), "sheet")), "name"));
        for (var s : scenes.values())
            if (!Collections.disjoint(strings(s, "uses"), affected))
                uses.add(need(s, "name"));
        String before = active(id);
        return obj(fields("before", before.isEmpty() ? null : revision(before), "after", d, "sheets", pages,
                "scenes", uses, "reason", "Registered use or dependency on this design.", "warning",
                problem(rev)));
    }
}
