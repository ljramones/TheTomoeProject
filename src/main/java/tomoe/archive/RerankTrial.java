package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.Retrieval.*;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

/** Read-only paired evaluation. The console carries only counts; reference-level traces stay in a private file. */
final class RerankTrial {
    record Question(String family, String query, String task, List<List<String>> required, List<String> misleading,
            List<String> anchors, List<String> wording, boolean unjudged, boolean sample, boolean repeat,
            boolean heldOut, boolean production, Set<String> disclosed) {}
    record Frozen(Question question, Ranked ranked, RerankPool pool, String original, String shuffled) {}
    static final List<Integer> BUDGETS = List.of(512, 2000, 8000);
    private static final Pattern REF = Pattern.compile("(r-[a-f0-9-]+):p([1-9][0-9]*)(?:-([1-9][0-9]*))?");
    record Range(String revision, int first, int last) {
        static Range of(String ref) {
            var m = REF.matcher(ref);
            if (!m.matches()) throw new IllegalArgumentException("Invalid reference in case file.");
            int first = Integer.parseInt(m.group(2)),
                last = m.group(3) == null ? first : Integer.parseInt(m.group(3));
            if (last < first) throw new IllegalArgumentException("Invalid reference range.");
            return new Range(m.group(1), first, last);
        }
        boolean includes(Range b) {
            return revision.equals(b.revision) && first <= b.first && last >= b.last;
        }
    }
    static List<String> citations(List<Group> groups) {
        return groups.stream().flatMap(g -> g.sources().stream()).map(Span::ref).toList();
    }
    static boolean found(List<String> candidates, List<String> alternatives) {
        for (String ref : candidates) {
            Range range = Range.of(ref);
            for (String alt : alternatives)
                if (range.includes(Range.of(alt))) return true;
        }
        return false;
    }
    static List<Integer> matches(List<String> candidates, List<List<String>> required) {
        var indices = new ArrayList<Integer>();
        for (int i = 0; i < required.size(); i++)
            if (found(candidates, required.get(i))) indices.add(i + 1);
        return indices;
    }
    private static String hash(String s) {
        return tomoe.ArchiveSource.hash(s.getBytes(StandardCharsets.UTF_8));
    }
    private static void validate(Question q) {
        if (!Set.of("research", "continuity", "anime").contains(q.family) || q.query == null || q.task == null
                || q.task.isBlank() || q.task.length() > 700 || q.query.length() > 350 || q.required == null
                || q.misleading == null)
            throw new IllegalArgumentException("Invalid trial question.");
        for (var alternatives : q.required) {
            if (alternatives.isEmpty()) throw new IllegalArgumentException("Empty alternatives.");
            alternatives.forEach(Range::of);
        }
        if (q.wording != null && q.wording.size() != q.required.size())
            throw new IllegalArgumentException("Invalid evidence rubric.");
        q.misleading.forEach(Range::of);
    }
    private static boolean allowed(Question q, String revision) {
        return !q.production || (q.disclosed != null && q.disclosed.contains(revision));
    }
    private static Map<String, Object> breadth(List<Group> groups) {
        var sources = groups.stream().flatMap(g -> g.sources().stream()).map(s -> s.document().source).toList();
        return fields("projects", sources.stream().map(Source::project).distinct().count(), "branches",
                sources.stream().map(Source::branch).distinct().count(), "documents",
                sources.stream().map(Source::revision).distinct().count());
    }
    private static void verifyPool(Database db, Question q, RerankPool pool) throws Exception {
        var revisions = new HashSet<String>();
        for (var entry : pool.entries)
            for (var copy : entry.group().sources()) {
                String revision = copy.document().source.revision();
                if (!allowed(q, revision)) throw new IllegalStateException("Shortlist disclosure check failed.");
                revisions.add(revision);
            }
        int eligible = db.number("""
                SELECT count(*) FROM current_file f WHERE revision IN (SELECT value FROM json_each(?))
                AND status='extracted' AND branch!='trash'
                AND NOT EXISTS (SELECT 1 FROM label l WHERE l.occurrence=f.occurrence AND l.name='authorial-knowledge')
                """, JSON.toJson(revisions));
        if (eligible != revisions.size()) throw new IllegalStateException("Shortlist visibility check failed.");
    }

    // Strict when no literal rubric was supplied: require the complete target range in the excerpt.
    private static List<Integer> visibleFacts(Database db, Frozen f) throws Exception {
        var visible = new ArrayList<Integer>();
        var q = f.question;
        for (int i = 0; i < q.required.size(); i++) {
            boolean seen = false;
            for (var e : f.pool.entries)
                for (String ref : q.required.get(i)) {
                    if (!found(citations(List.of(e.group())), List.of(ref))) continue;
                    String fact = q.wording == null ? readable(resolve(db, q, ref)) : q.wording.get(i);
                    if (e.excerpt().contains(fact)) seen = true;
                }
            if (seen) visible.add(i + 1);
        }
        return visible;
    }
    private static Map<String, Object> diagnose(Database db, Frozen f, TokenCounter counter,
            Map<String, Map<String, Integer>> totals) throws Exception {
        var q = f.question;
        var ranked = f.ranked;
        var checks = new ArrayList<Object>();
        var varied = new RerankPool(ranked.groups(), true);
        for (String variant : List.of("005-full", "lexical-12", "diverse-12", "distinct-documents")) {
            var order = switch (variant) {
                case "005-full", "distinct-documents" -> ranked.groups();
                case "diverse-12" -> varied.groups(varied.ids());
                default -> ranked.groups().stream().limit(12).toList();
            };
            var decisions = new ArrayList<String>();
            var packet = EvidencePacket.select(
                    ranked, order, counter, 2000, false, variant.equals("distinct-documents"), decisions);
            var scored = score(db, f, packet, counter, order);
            var details = new ArrayList<Object>();
            var anchors = q.anchors != null ? q.anchors : q.required.stream().map(List::getFirst).toList();
            for (String anchor : anchors) {
                var t = Range.of(anchor);
                var state = db.rows("SELECT f.status,f.branch,f.payload,EXISTS(SELECT 1 FROM label l WHERE "
                                + "l.occurrence=f.occurrence AND l.name='authorial-knowledge') AS restricted "
                                + "FROM current_file f WHERE revision=?",
                        t.revision);
                boolean eligible = !state.isEmpty() && state.getFirst().get("status").equals("extracted")
                        && !state.getFirst().get("branch").equals("trash")
                        && ((Number) state.getFirst().get("restricted")).intValue() == 0 && allowed(q, t.revision);
                int rank = 0, shortRank = 0;
                boolean core = false, grouped = false;
                for (int i = 0; i < ranked.groups().size(); i++) {
                    var g = ranked.groups().get(i);
                    if (found(citations(List.of(g)), List.of(anchor))) {
                        rank = i + 1;
                        shortRank = order.indexOf(g) + 1;
                        core = Range.of(g.best().core().ref()).includes(t);
                        grouped = g.sources().size() > 1;
                        break;
                    }
                }
                String firstLoss = !eligible ? "eligibility"
                        : rank == 0          ? "lexical nomination or neighbor range"
                        : shortRank == 0     ? "shortlist cutoff"
                                             : decisions.get(shortRank - 1);
                details.add(fields("anchor", anchor, "eligible", eligible, "inRankedGroup", rank > 0, "fullRank",
                        rank, "copiesGrouped", grouped, "matchScore",
                        rank == 0 ? null : ranked.groups().get(rank - 1).best().score(),
                        "representativeCoreContainsAnchor", core, "shortRank", shortRank, "decision", firstLoss,
                        "inFinal", found(packetRefs(packet), List.of(anchor))));
            }
            var tally = totals.computeIfAbsent(variant, k -> new LinkedHashMap<>());
            tally.merge("expected", q.required.size(), Integer::sum);
            tally.merge("atInput", matches(citations(order), q.required).size(), Integer::sum);
            tally.merge("inPacket", ((List<?>) scored.get("requiredFound")).size(), Integer::sum);
            checks.add(fields("variant", variant, "groups", order.size(), "breadth", breadth(order),
                    "requiredAtInput", matches(citations(order), q.required), "score", scored, "anchors", details,
                    "omissions", packet.preview().get("omissions")));
        }
        return fields("family", q.family, "sample", q.sample, "unjudged", q.unjudged, "required",
                q.required.size(), "eligibleDocuments", ranked.eligibleDocuments(), "groups",
                ranked.groups().size(), "checks", checks);
    }
    private static List<String> packetRefs(EvidencePacket.Result packet) {
        return JSON.toJsonTree(packet.manifest().get("selected"))
                .getAsJsonArray()
                .asList()
                .stream()
                .flatMap(s -> s.getAsJsonObject().getAsJsonArray("sources").asList().stream())
                .map(s -> s.getAsJsonObject().get("reference").getAsString())
                .toList();
    }
    // Resolve all primary and alternate revision ranges independently against the current archive.
    private static String resolve(Database db, Question q, String ref) throws Exception {
        Range r = Range.of(ref);
        if (!allowed(q, r.revision)) throw new IllegalStateException("Disclosure check failed.");
        var rows = db.rows("""
                SELECT p.raw FROM current_file f JOIN payload p ON p.id=f.payload WHERE f.revision=? AND f.status='extracted' AND f.branch!='trash'
                AND NOT EXISTS (SELECT 1 FROM label l WHERE l.occurrence=f.occurrence AND l.name='authorial-knowledge')
                """, r.revision);
        if (rows.size() != 1) throw new IllegalStateException("Citation visibility check failed.");
        String raw = (String) rows.getFirst().get("raw");
        var breaks = BREAK.matcher(raw);
        int start = 0, end = raw.length();
        for (int i = 1; i < r.first; i++) {
            if (!breaks.find()) throw new IllegalStateException("Bad citation.");
            start = breaks.end();
        }
        for (int i = r.first; i < r.last; i++)
            if (!breaks.find()) throw new IllegalStateException("Bad citation.");
        if (breaks.find()) end = breaks.start();
        return raw.substring(start, end);
    }
    private static Map<String, Object> score(Database db, Frozen f, EvidencePacket.Result packet,
            TokenCounter counter, List<Group> order) throws Exception {
        var q = f.question;
        var refs = packetRefs(packet);
        var items = JSON.toJsonTree(packet.manifest().get("selected")).getAsJsonArray();
        Set<String> documents = new HashSet<>(), projects = new HashSet<>(), branches = new HashSet<>();
        StringBuilder rendered = new StringBuilder("# Evidence\n\n")
                                         .append(q.query)
                                         .append("\n\nCoverage: ")
                                         .append(f.ranked.coverage().get("affectedFiles"))
                                         .append(" unresolved files, ")
                                         .append(f.ranked.coverage().get("inventoryWarnings"))
                                         .append(" inventory warnings.\n");
        for (var item : items) {
            var s = item.getAsJsonObject();
            String ref = s.get("reference").getAsString(), raw = resolve(db, q, ref);
            rendered.append("\n[").append(ref).append("]\n").append(readable(raw)).append('\n');
            for (var src : s.getAsJsonArray("sources")) {
                var obj = src.getAsJsonObject();
                var loc = obj.getAsJsonObject("location");
                if (!resolve(db, q, obj.get("reference").getAsString()).equals(raw))
                    throw new IllegalStateException("Citation text differs.");
                documents.add(loc.get("revision").getAsString());
                projects.add(loc.get("project").getAsString());
                branches.add(loc.get("branch").getAsString());
            }
        }
        String actual = packet.markdown() == null
                ? ""
                : new String(packet.markdown().getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        int tokens = counter.count(actual);
        if (!actual.equals(items.isEmpty() ? "" : rendered.toString())
                || tokens != (int) packet.preview().get("tokens"))
            throw new IllegalStateException("Packet fidelity check failed.");
        return fields("documents", documents.size(), "projects", projects.size(), "branches", branches.size(),
                "tokens", tokens, "packetHash", hash(actual), "requiredFound", matches(refs, q.required), "atFive",
                matches(citations(order.stream().limit(5).toList()), q.required), "misleading",
                q.misleading.stream().filter(r -> found(refs, List.of(r))).count(), "citations", refs.size(),
                "selected", items.size(), "references", refs);
    }
    static Object run(Database db, Path cases, Path output, TokenCounter counter, String arm, boolean diagnostic,
            boolean diverse, boolean distinct) throws Exception {
        Path root = Path.of("workfiles/reports").toAbsolutePath().normalize();
        if (!Database.safePath(output).startsWith(root))
            throw new IllegalArgumentException("Store private trial reports under workfiles/reports/.");
        if (Files.exists(output)) throw new IllegalArgumentException("Choose a new trial report filename.");
        var questions = JSON.fromJson(Files.readString(cases), Question[].class);
        if (questions == null || questions.length == 0 || questions.length > 100)
            throw new IllegalArgumentException("Supply 1–100 questions.");
        var frozen = new ArrayList<Frozen>();
        var diagnostics = new ArrayList<Object>();
        var totals = new LinkedHashMap<String, Map<String, Integer>>();
        var visible = new ArrayList<List<Integer>>();
        for (var q : questions) {
            validate(q);
            var r = Retrieval.rank(db, Query.of(q.query), new Discovery.Filters(null, null, null, null), true,
                    q.production ? Objects.requireNonNullElse(q.disclosed, Set.of()) : null);
            var p = new RerankPool(r.groups(), diverse);
            verifyPool(db, q, p);
            if (!diagnostic) r = new Ranked(r.query(), p.groups(p.ids()), r.eligibleDocuments(), r.coverage());
            var f = new Frozen(q, r, p, p.input(q.query, q.task, false), p.input(q.query, q.task, true));
            frozen.add(f);
            visible.add(visibleFacts(db, f));
            if (diagnostic) diagnostics.add(diagnose(db, f, counter, totals));
        }
        var arms = arm.equals("all") ? List.of("java", "inkling", "mistral", "qwen") : List.of(arm);
        var runs = new ArrayList<Object>();
        var installations = new LinkedHashMap<String, Object>();
        if (!diagnostic)
            for (var a : arms) evaluateArm(db, counter, a, distinct, frozen, visible, installations, runs);
        var report = fields("control", "77da56d", "tokenizer", counter.identity(), "numCtx", LocalOllama.CONTEXT,
                "instructionHash", hash(LocalOllama.INSTRUCTION), "schemaVersion", 1, "outputLimit",
                LocalOllama.OUTPUT, "temperature", 0, "seed", 17, "think", false, "retries", 0, "shortlist",
                diverse ? "diverse" : "lexical", "packing", distinct ? "distinct documents" : "005",
                "installations", installations, "diagnosis", diagnostics, "runs", runs);
        Path dest = db.output(output);
        try {
            Files.writeString(dest, JSON.toJson(report) + "\n");
        } catch (Exception e) {
            Files.deleteIfExists(dest);
            throw e;
        }
        return fields("questions", questions.length, "diagnosed", diagnostics.size(), "rankings", runs.size(),
                "ceilings", BUDGETS, "diagnosticCounts", totals, "privateReportWritten", true);
    }

    static Map<Integer, Object> measureOrder(
            Database db, Frozen f, TokenCounter counter, List<Group> order, boolean distinct) throws Exception {
        var budgets = new LinkedHashMap<Integer, Object>();
        for (int budget : BUDGETS) {
            var selection = EvidencePacket.select(f.ranked, order, counter, budget, false, distinct, null);
            budgets.put(budget, score(db, f, selection, counter, order));
        }
        return budgets;
    }

    private static void evaluateArm(Database db, TokenCounter counter, String a, boolean distinct,
            List<Frozen> frozen, List<List<Integer>> visible, Map<String, Object> installations, List<Object> runs)
            throws Exception {
        LocalOllama.Model model = a.equals("java") ? null : LocalOllama.Model.valueOf(a);
        try (var local = model == null ? null : new LocalOllama()) {
            LocalOllama.Installation install = null;
            String unavailable = null;
            if (local != null) try {
                    install = local.verify(model);
                    installations.put(a, install);
                } catch (Exception e) {
                    unavailable = LocalOllama.reason(e);
                    installations.put(a, fields("unavailable", unavailable));
                }
            boolean attempted = false;
            try {
                for (int i = 0; i < frozen.size(); i++) {
                    var f = frozen.get(i);
                    var q = f.question;
                    var ids = f.pool.ids();
                    for (String pass : q.repeat ? List.of("original", "repeat", "shuffle") : List.of("original")) {
                        String input = pass.equals("shuffle") ? f.shuffled : f.original;
                        var response = (local == null || unavailable != null)
                                ? new LocalOllama.Run(
                                          ids, local == null ? "control" : unavailable, false, 0, 0, 0, 0)
                                : local.rank(model, install, ids, input);
                        attempted |= response.called();
                        var order = f.pool.groups(response.order());
                        var budgets = measureOrder(db, f, counter, order, distinct);
                        runs.add(fields("case", i + 1, "family", q.family, "sample", q.sample, "unjudged",
                                q.unjudged, "heldOut", q.heldOut, "production", q.production, "arm", a, "pass",
                                pass, "inputHash", hash(input), "pool",
                                f.pool.entries.stream()
                                        .map(e
                                                -> fields("id", e.id(), "reference", e.group().best().span().ref(),
                                                        "shortened", e.shortened()))
                                        .toList(),
                                "required", q.required.size(), "atInput", matches(citations(order), q.required),
                                "visibleAtInput", visible.get(i), "response", response, "budgets", budgets));
                    }
                }
            } finally {
                if (local != null && install != null && !install.resident() && attempted) try {
                        local.release(model);
                    } catch (Exception e) {
                        installations.put(a + "Release", "unconfirmed");
                    }
            }
        }
    }
}
