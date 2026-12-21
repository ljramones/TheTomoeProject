package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.McpScope.check;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import tomoe.ArchiveSource;

/** Read-only MCP over an explicitly approved projection. No archive query or draft editor. */
public final class CreativeStudio implements AutoCloseable {
    record Source(String label, String text) {}
    record Block(String key, String cue, String text, String mode, String basis, String recipient,
        List<String> origins) {}
    record Design(String appearance, int revision, String designRevision, String swatch) {}
    record Visual(String period, List<String> framing, List<Design> current, List<Design> historical,
        List<String> questions) {}
    record Row(String key, String title, String purpose, String heading, String revision, String kind,
        List<Block> blocks, List<List<Integer>> intervals, List<String> beats, Visual visual) {}
    record Clock(Map<String, List<Integer>> totals, List<Integer> known, List<Integer> balance,
        List<Integer> unknown, int target) {}
    record Episode(String label, List<Row> rows, Clock clock) {}
    record Dependency(String at, List<String> requires, String warning, boolean unmet) {}
    record ThreadArc(String setup, String payoff) {}
    record Cut(String label, List<Episode> episodes, List<Dependency> dependencies, List<ThreadArc> threads) {
    }
    record Edition(int version, String project, List<Cut> cuts, Map<String, Source> sources) {}
    record Location(Cut cut, Episode ep, Row row) {}
    final Path grant, file;
    final byte[] receipt;
    final String editionHash;
    final Edition edition;
    final BurrCounter counter;
    record Condition(String file, List<String> keys, String proof) {}
    static final class Watch {
        final Map<String, Watch> keys = new TreeMap<>();
        String proof;
        void verify(com.google.gson.stream.JsonReader reader) throws Exception {
            if (proof != null) {
                var value = JsonParser.parseReader(reader);
                check(ArchiveSource
                        .hash(JSON.toJson(sorted(value)).getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .equals(proof));
                return;
            }
            reader.beginObject();
            var found = new HashSet<String>();
            while (reader.hasNext()) {
                String k = reader.nextName();
                if (keys.containsKey(k)) {
                    check(found.add(k));
                    keys.get(k).verify(reader);
                } else
                    reader.skipValue();
            }
            reader.endObject();
            check(found.size() == keys.size());
        }
        static JsonElement sorted(JsonElement v) {
            if (v.isJsonObject()) {
                var result = new JsonObject();
                for (String k : new TreeSet<>(v.getAsJsonObject().keySet()))
                    result.add(k, sorted(v.getAsJsonObject().get(k)));
                return result;
            }
            if (v.isJsonArray()) {
                var result = new JsonArray();
                for (var item : v.getAsJsonArray()) result.add(sorted(item));
                return result;
            }
            return v;
        }
    }
    final Map<Path, Watch> watches = new HashMap<>();
    final Map<Path, String> pins = new LinkedHashMap<>();
    final Map<String, Object> handles = new HashMap<>();
    final IdentityHashMap<Object, String> ids = new IdentityHashMap<>();
    final IdentityHashMap<Object, Location> locations = new IdentityHashMap<>();
    final Map<String, Location> placements = new HashMap<>();

    CreativeStudio(Path config) throws Exception {
        grant = config.toAbsolutePath().normalize();
        check(grant.getFileName().toString().equals("grant.json"));
        file = grant.resolveSibling("edition.json");
        receipt = Files.readAllBytes(grant);
        var g = JsonParser.parseString(new String(receipt, java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        check(need(g, "profile").equals("creative-studio") && need(g, "nonce").length() >= 16);
        editionHash = need(g, "edition");
        var bytes = Files.readAllBytes(file);
        check(ArchiveSource.hash(bytes).equals(editionHash));
        edition = JSON.fromJson(new String(bytes, java.nio.charset.StandardCharsets.UTF_8), Edition.class);
        check(edition.version == 1 && edition.cuts.size() <= 12 && !edition.cuts.isEmpty());
        for (var entry : g.getAsJsonObject("pins").entrySet())
            pins.put(Path.of(entry.getKey()), entry.getValue().getAsString());
        for (var condition : JSON.fromJson(g.getAsJsonArray("conditions"), Condition[].class)) {
            var watch = watches.computeIfAbsent(Path.of(condition.file), k -> new Watch());
            for (String key : condition.keys) watch = watch.keys.computeIfAbsent(key, k -> new Watch());
            watch.proof = condition.proof;
        }
        current();
        for (var cut : edition.cuts) {
            index(cut, new Location(cut, null, null));
            for (var ep : cut.episodes) {
                index(ep, new Location(cut, ep, null));
                for (var row : ep.rows) {
                    var loc = new Location(cut, ep, row);
                    check(placements.put(cut.label + "/" + row.key, loc) == null);
                    index(row, loc);
                    for (var b : row.blocks) index(b, loc);
                    if (row.visual != null) {
                        for (var d : row.visual.current) index(d, loc);
                        for (var d : row.visual.historical) index(d, loc);
                    }
                }
            }
        }
        edition.sources.values().forEach(s -> index(s, null));
        counter = g.has("tokenizer") ? BurrCounter.open(Path.of(need(g, "tokenizer"))) : null;
    }
    void current() throws Exception {
        check(Arrays.equals(receipt, Files.readAllBytes(grant))
            && ArchiveSource.hash(Files.readAllBytes(file)).equals(editionHash));
        for (var watch : watches.entrySet()) {
            try (
                var reader = new com.google.gson.stream.JsonReader(Files.newBufferedReader(watch.getKey()))) {
                reader.setStrictness(Strictness.STRICT);
                watch.getValue().verify(reader);
            }
        }
        for (var e : pins.entrySet()) {
            check(Files.isRegularFile(e.getKey(), LinkOption.NOFOLLOW_LINKS));
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            try (var in = new java.security.DigestInputStream(Files.newInputStream(e.getKey()), digest)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            check(HexFormat.of().formatHex(digest.digest()).equals(e.getValue()));
        }
    }
    void index(Object item, Location loc) {
        String id = UUID.randomUUID().toString();
        ids.put(item, id);
        handles.put(id, item);
        locations.put(item, loc);
    }
    <T> T resolve(JsonObject args, String field, Class<T> type) {
        var value = handles.get(need(args, field));
        check(type.isInstance(value));
        return type.cast(value);
    }
    Set<String> capabilities() {
        var tools = new LinkedHashSet<>(List.of("status", "visual", "screenplay", "episode", "compare"));
        if (!edition.sources.isEmpty())
            tools.add("passage");
        return tools;
    }
    Map<String, Object> locator(Object item) {
        var loc = locations.get(item);
        var data = fields(
            "edition", "E-" + editionHash.substring(0, 12), "reference", ids.get(item), "cut", loc.cut.label);
        if (loc.ep != null)
            data.put("episode", loc.ep.label);
        if (loc.row != null) {
            data.put("placement", ids.get(loc.row));
            data.put("title", loc.row.title);
            data.put("revision", loc.row.revision);
        }
        return data;
    }
    Object call(String tool, JsonObject args) throws Exception {
        current();
        if (tool.equals("status")) {
            var cuts = edition.cuts.stream()
                           .map(c
                               -> fields("cut", c.label, "reference", ids.get(c), "episodes",
                                   c.episodes.stream().map(this::locator).toList()))
                           .toList();
            var operations = new TreeMap<>(McpCatalog.STUDIO);
            if (counter == null)
                operations.put("compare", "summary changes");
            return fields("project", edition.project, "edition", "E-" + editionHash.substring(0, 12),
                "editions", cuts, "operations", operations, "tools", capabilities(), "strictPacket",
                counter != null, "visualEvidence", "Text, swatches and revision metadata only.");
        }
        if (tool.equals("passage")) {
            var source = resolve(args, "reference", Source.class);
            return fields("source", source.label, "reference", ids.get(source), "text", source.text);
        }
        String op = need(args, "operation");
        if (tool.equals("compare"))
            return comparison(args, op);
        if (tool.equals("visual") && op.equals("sheet")) {
            var design = resolve(args, "reference", Design.class);
            return sheet(design);
        }
        if (tool.equals("screenplay") && op.equals("origin")) {
            var b = resolve(args, "reference", Block.class);
            var refs = b.origins.stream()
                           .map(edition.sources::get)
                           .filter(Objects::nonNull)
                           .map(s -> fields("source", s.label, "reference", ids.get(s)))
                           .toList();
            return fields("block", locator(b), "adaptation", b.mode, "citations", refs, "availability",
                refs.isEmpty() ? "unavailable in this scope" : "available", "recordedBasis", b.basis,
                "recipient", b.recipient);
        }
        if (tool.equals("screenplay") && op.equals("read")) {
            var value = handles.get(need(args, "reference"));
            if (value instanceof Block block) {
                check(!args.has("offset") && !args.has("limit"));
                return fields(
                    "scope", locator(block), "cue", block.cue, "text", block.text, "adaptation", block.mode);
            }
            var row = resolve(args, "reference", Row.class);
            if (row.blocks.isEmpty())
                return fields("scope", locator(row), "rows", List.of(), "availability",
                    "No approved screenplay blocks for this placement.");
            return page(args, row,
                row.blocks.stream()
                    .map(b
                        -> fields(
                            "reference", ids.get(b), "cue", b.cue, "text", b.text, "adaptation", b.mode))
                    .toList(),
                row.heading);
        }
        if (tool.equals("visual") && !op.equals("list")) {
            var row = resolve(args, "reference", Row.class);
            var v = row.visual;
            if (v == null)
                return fields(
                    "placement", locator(row), "availability", "No visual release for this placement.");
            var result = fields("placement", locator(row), "period", v.period, "framing", v.framing,
                "questions", v.questions, "current", v.current.stream().map(this::sheet).toList(), "evidence",
                "Text, intrinsic swatches and metadata; perceived colour under lighting is unassessed. No "
                + "illustration supplied.");
            if (op.equals("compare"))
                result.put("earlierRelease", v.historical.stream().map(this::sheet).toList());
            return result;
        }
        var ep = resolve(args, "reference", Episode.class);
        if (tool.equals("episode") && op.equals("clock"))
            return fields("episode", locator(ep), "estimatedSeconds", ep.clock, "provisional",
                !ep.clock.unknown.isEmpty(), "basis",
                "Known subtotals include only timed portions. Unknown durations remain pending.");
        if (tool.equals("episode") && op.equals("transition")) {
            var cut = locations.get(ep).cut;
            int i = cut.episodes.indexOf(ep);
            var next = i + 1 < cut.episodes.size() ? cut.episodes.get(i + 1) : null;
            return fields("episode", locator(ep), "closing", edge(ep, false), "followingOpening",
                next == null ? null : edge(next, true));
        }
        if (tool.equals("episode") && op.equals("dependencies")) {
            var results = logic(locations.get(ep).cut, ep);
            return page(args, ep, results,
                results.isEmpty() ? "No assessed dependencies in this scope."
                                  : "Recorded dependencies and setup/payoff");
        }
        var rows = ep.rows.stream()
                       .filter(r
                           -> tool.equals("episode")
                               || (tool.equals("visual") ? r.visual != null : !r.blocks.isEmpty()))
                       .map(r -> {
                           var v = locator(r);
                           v.put("kind", r.kind);
                           v.put("purpose", r.purpose);
                           return v;
                       })
                       .toList();
        return page(args, ep, rows, "Released placements in board order");
    }
    Object sheet(Design d) {
        var data = locator(d);
        data.putAll(fields("subject", d.appearance, "designRevision", d.designRevision, "revisionNumber",
            d.revision, "intrinsicSwatch", d.swatch, "period", locations.get(d).row.visual.period, "use",
            locations.get(d).row.visual.current.stream().anyMatch(x -> x == d)
                ? "current placement"
                : "historical comparison only"));
        return data;
    }
    Object edge(Episode ep, boolean first) {
        var rows = ep.rows.stream().filter(r -> !r.blocks.isEmpty()).toList();
        if (rows.isEmpty())
            return null;
        var row = first ? rows.getFirst() : rows.getLast();
        return fields("scene", locator(row), "offset", first ? 0 : Math.max(0, row.blocks.size() - 2));
    }
    List<Object> logic(Cut cut, Episode filter) {
        var out = new ArrayList<Object>();
        for (var d : cut.dependencies) {
            var at = placements.get(cut.label + "/" + d.at);
            if (at == null || (filter != null && at.ep != filter))
                continue;
            var prior = matching(cut, d.requires);
            out.add(fields("type", "recorded dependency", "state",
                d.unmet ? "motivation warning" : "satisfied in recorded order", "whenMissing", d.warning,
                "prerequisitePlacements", prior.stream().map(this::locator).toList(), "at", locator(at.row)));
        }
        for (var arc : cut.threads) {
            var setup = matching(cut, List.of(arc.setup));
            var payoff = matching(cut, List.of(arc.payoff));
            if (filter != null
                && java.util.stream.Stream.concat(setup.stream(), payoff.stream())
                    .noneMatch(r -> locations.get(r).ep == filter))
                continue;
            out.add(fields("type", "setup/payoff", "setup", setup.stream().map(this::locator).toList(),
                "payoff", payoff.stream().map(this::locator).toList(), "payoffState",
                payoff.isEmpty()                                        ? "unavailable"
                    : payoff.stream().allMatch(r -> r.blocks.isEmpty()) ? "outline only; pending"
                                                                        : "scripted"));
        }
        return out;
    }
    List<Row> matching(Cut cut, List<String> beats) {
        return cut.episodes.stream()
            .flatMap(e -> e.rows.stream())
            .filter(r -> !Collections.disjoint(r.beats, beats))
            .toList();
    }
    Map<String, Object> page(JsonObject args, Object owner, List<?> all, String summary) {
        int start = args.has("offset") ? args.get("offset").getAsInt() : 0;
        int limit = args.has("limit") ? args.get("limit").getAsInt() : 3;
        check(start >= 0 && start <= all.size() && limit >= 1 && limit <= 8);
        int end = Math.min(start + limit, all.size());
        return fields("scope", locator(owner), "summary", summary, "rows", all.subList(start, end),
            "nextOffset", end < all.size() ? end : null);
    }
    Object comparison(JsonObject q, String op) throws Exception {
        var a = resolve(q, "from", Cut.class);
        var b = resolve(q, "to", Cut.class);
        check(a != b);
        var clocks = new ArrayList<Object>();
        for (var ep : a.episodes) {
            var other = b.episodes.stream().filter(e -> e.label.equals(ep.label)).findFirst();
            if (other.isEmpty())
                continue;
            var right = other.get();
            clocks.add(fields("episode", ep.label, "from", locator(ep), "to", locator(right), "knownDelta",
                delta(ep.clock.known, right.clock.known), "scriptedDelta",
                delta(ep.clock.totals.get("scripted"), right.clock.totals.get("scripted")), "provisional",
                !ep.clock.unknown.isEmpty() || !right.clock.unknown.isEmpty()));
        }
        var result = fields("from", locator(a), "to", locator(b), "estimatedSeconds", clocks, "qualification",
            "Existing editions only. Known subtotals exclude untimed material.");
        if (op.equals("summary"))
            return result;
        var changes = new ArrayList<Object>();
        var quotes = new ArrayList<String>();
        var keys = new LinkedHashSet<String>();
        for (var c : List.of(a, b))
            for (var e : c.episodes)
                for (var r : e.rows) keys.add(r.key);
        for (String key : keys) {
            var l = placements.get(a.label + "/" + key);
            var r = placements.get(b.label + "/" + key);
            if (l == null || r == null) {
                changes.add(fields("type", "placement", "from", l == null ? null : locator(l.row), "to",
                    r == null ? null : locator(r.row)));
                continue;
            }
            if (!l.ep.label.equals(r.ep.label) || l.ep.rows.indexOf(l.row) != r.ep.rows.indexOf(r.row))
                changes.add(fields("type", "moved placement", "from", locator(l.row), "to", locator(r.row),
                    "fromTimedSeconds", duration(l.row), "toTimedSeconds", duration(r.row)));
            if (!duration(l.row).equals(duration(r.row)))
                changes.add(fields("type", "placement timing", "from", locator(l.row), "to", locator(r.row),
                    "fromTimedSeconds", duration(l.row), "toTimedSeconds", duration(r.row)));
            for (var sides : List.of(List.of(l, r), List.of(r, l))) {
                var left = sides.getFirst();
                var right = sides.getLast();
                for (var block : left.row.blocks) {
                    if (right.row.blocks.stream().anyMatch(v
                            -> v.key.equals(block.key) && v.text.equals(block.text)
                                && v.cue.equals(block.cue)))
                        continue;
                    changes.add(
                        fields("type", "changed block", "side", left.cut.label, "scene", locator(left.row),
                            "block", locator(block), "offset", left.row.blocks.indexOf(block)));
                    quotes.add("[" + left.cut.label + " · episode " + left.ep.label + " · " + ids.get(block)
                        + "] " + block.cue + ": " + block.text);
                }
            }
        }
        if (op.equals("changes")) {
            result.putAll(page(q, a, changes, "Changes within the two granted editions."));
            result.put("fromDependencies", logic(a, null));
            result.put("toDependencies", logic(b, null));
            return result;
        }
        check(op.equals("packet") && counter != null);
        int budget = q.has("tokens") ? q.get("tokens").getAsInt() : 2000;
        String header = a.label + " [" + ids.get(a) + "] to " + b.label + " [" + ids.get(b)
            + "]\nEstimated seconds. Known subtotals exclude untimed material. Existing editions only.\n"
            + JSON.toJson(clocks) + "\n";
        String packet = counter.count(header) <= budget ? header : "";
        int omittedDetails = 0;
        for (Object change : changes) {
            var json = McpScope.obj(change);
            if (!"moved placement".equals(need(json, "type")))
                continue;
            String detail = "Moved placement: " + JSON.toJson(change) + "\n";
            if (!packet.isEmpty() && counter.count(packet + detail) <= budget)
                packet += detail;
            else
                omittedDetails++;
        }
        for (var cut : List.of(a, b)) {
            for (Object dep : logic(cut, null)) {
                String detail = cut.label + " recorded story logic: " + JSON.toJson(dep) + "\n";
                if (!packet.isEmpty() && counter.count(packet + detail) <= budget)
                    packet += detail;
                else
                    omittedDetails++;
            }
        }
        int omitted = 0;
        for (String quote : quotes) {
            String proposed = packet + quote + "\n";
            if (packet.isEmpty() || counter.count(proposed) > budget)
                omitted++;
            else
                packet = proposed;
        }
        return fields("packet", packet, "packetTokens", counter.count(packet), "budget", budget, "vocabulary",
            counter.identity(), "omittedWholeBlocks", omitted, "omittedMovementOrLogicRecords",
            omittedDetails, "summary",
            packet.isEmpty()
                ? "Budget cannot fit qualifications and provenance."
                : "Count covers the packet including citations; transport and chat framing are separate.");
    }
    static Object duration(Row row) {
        int lo = 0, hi = 0;
        boolean unknown = false;
        for (var span : row.intervals) {
            if (span == null)
                unknown = true;
            else {
                lo += span.getFirst();
                hi += span.getLast();
            }
        }
        return fields("known", List.of(lo, hi), "provisional", unknown);
    }
    static List<Integer> delta(List<Integer> left, List<Integer> right) {
        return List.of(right.getFirst() - left.getLast(), right.getLast() - left.getFirst());
    }
    public void close() throws Exception {
        if (counter != null)
            counter.close();
    }
    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        try {
            check(args.length == 4 && args[1].equals("serve") && args[2].equals("--config"));
            try (var studio = new CreativeStudio(Path.of(args[3]))) {
                new McpStdio(studio, out).serve(in);
            }
            return 0;
        } catch (Exception ex) {
            err.println("Creative Studio unavailable. Check the local preview and current grant.");
            return 2;
        }
    }
}
