package tomoe.archive;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.McpScope.check;
import static tomoe.archive.NarrativeBook.*;

/** Inspect operator-pinned existing reviews. Never run continuity checks or prepare a new review. */
final class McpReview {
    final McpScope scope;
    final JsonObject spec, review, request;
    final String label;
    final Map<Path, Map<String, Object>> baseFiles = new HashMap<>(), companionFiles = new HashMap<>();
    final Map<String, ContinuitySource.Passage> passages = new HashMap<>();
    final List<ContinuitySource.Passage> draft;
    final int eligible;
    JsonObject companion;
    record Reading(String status, String reader, EditorialPacket.Manifest manifest,
            List<EditorialAnswer.Lead> leads, Map<Path, Map<String, Object>> files, int rejected) {}
    final Map<String, Reading> readings = new LinkedHashMap<>();
    final Set<String> invalid = new HashSet<>();
    Path pinned(Path path, Map<Path, Map<String, Object>> files) throws Exception {
        path = Database.safePath(path);
        check(path.startsWith(scope.root));
        String relative = scope.root.relativize(path).toString();
        var pins = spec.getAsJsonObject("pins");
        var stamp = McpScope.stamp(path);
        check(need(pins, relative).equals(EditorialPacket.fileHash(path)));
        files.put(path, stamp);
        return path;
    }
    Path pin(String key, Map<Path, Map<String, Object>> files) throws Exception {
        return pinned(scope.path(need(spec, key)), files);
    }
    static boolean unchanged(Map<Path, Map<String, Object>> files) {
        try {
            for (var e : files.entrySet())
                if (!e.getValue().equals(McpScope.stamp(e.getKey())))
                    return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    McpReview(McpScope scope, JsonObject spec) throws Exception {
        this.scope = scope;
        this.spec = spec;
        label = need(spec, "label");
        keys(spec, "label snapshot request review companion bundle readings pins");
        check(scope.digest.equals(need(spec, "snapshot")));
        Path req = pin("request", baseFiles);
        request = McpScope.read(req);
        check("author".equals(need(request, "audience"))
                && scope.config.get("universe").equals(request.get("universe")));
        check(scope.projects.containsValue(need(request, "project"))
                && scope.projects.values().containsAll(strings(request, "evidenceProjects")));
        Path external =
                request.has("draft") ? pinned(req.getParent().resolve(need(request, "draft")), baseFiles) : null;
        var source = new ContinuitySource(scope.db, request, req.getParent(), false);
        eligible = source.available.size();
        draft = source.draft;
        review = McpScope.read(pin("review", baseFiles));
        check("author".equals(need(review, "audience")) && source.scope.equals(need(review, "scope")));
        for (var d : draft) {
            check(d.revision().isEmpty() || scope.permitted(d.ref()));
            passages.put(d.ref(), d);
        }
        for (var e : review.getAsJsonObject("passages").entrySet()) {
            String ref = e.getKey();
            var p = passages.get(ref);
            if (p == null) {
                check(scope.permitted(ref));
                p = source.available.get(ref);
            }
            check(p != null && JSON.toJsonTree(p).equals(e.getValue()));
            passages.put(ref, p);
        }
        for (var f : objects(review, "findings")) {
            validateQuote(f.getAsJsonObject("anchor"));
            for (var e : objects(f, "evidence")) validateQuote(e);
        }
        if (spec.has("companion"))
            try {
                var c = McpScope.read(pin("companion", companionFiles));
                check("009a-1".equals(need(c, "version")) && integer(c, "draftParagraphs") == draft.size()
                        && integer(c, "javaFindings") == objects(review, "findings").size()
                        && integer(c, "javaNormalEvidenceParagraphs") == eligible
                        && c.get("modelCoverage").isJsonNull());
                int compared = review.getAsJsonObject("coverage")
                                       .asMap()
                                       .values()
                                       .stream()
                                       .mapToInt(v -> integer(v.getAsJsonObject(), "compared"))
                                       .sum();
                check(integer(c, "javaCompared") == compared && integer(c, "internalCompared") <= compared
                        && integer(c, "independentlyComparableClaims") <= compared);
                companion = c;
            } catch (Exception ignored) {
                companion = null;
            }
        if (companion != null)
            try {
                // Bind counts to the primary export even when an individual reader's answer is unavailable.
                var bundle = scope.path(need(spec, "bundle"));
                var m = manifest(bundle, companionFiles);
                check(m.run().equals(need(companion, "run")) && m.archiveDigest().equals(scope.digest)
                        && m.requestDigest().equals(EditorialPacket.fileHash(req))
                        && m.baselineDigest().equals(
                                EditorialPacket.hash(Files.readString(pin("review", baseFiles)).stripTrailing()))
                        && m.universe().equals(need(request, "universe")) && m.draft().size() == draft.size()
                        && m.references().size() == integer(companion, "independentReferenceParagraphs"));
            } catch (Exception invalidCompanion) {
                companion = null;
            }
        if (spec.has("readings"))
            for (var e : spec.getAsJsonObject("readings").entrySet()) {
                String arm = e.getKey();
                check(Set.of("P", "F", "draft").contains(arm));
                try {
                    readings.put(arm, load(arm, e.getValue().getAsJsonObject(), req, external));
                } catch (Exception unavailable) {
                    invalid.add(arm);
                }
            }
        check(unchanged(baseFiles));
    }
    void validateQuote(JsonObject quote) {
        var p = passages.get(need(quote, "ref"));
        check(p != null
                && p.text()
                        .substring(integer(quote, "start"), integer(quote, "end"))
                        .equals(need(quote, "text")));
    }
    EditorialPacket.Manifest manifest(Path bundle, Map<Path, Map<String, Object>> files) throws Exception {
        return JSON.fromJson(
                Files.readString(pinned(bundle.resolve("manifest.json"), files)), EditorialPacket.Manifest.class);
    }
    Reading load(String arm, JsonObject entry, Path req, Path external) throws Exception {
        check(companion != null);
        var files = new HashMap<Path, Map<String, Object>>();
        Path bundle = scope.path(need(entry, "bundle")), folder = scope.path(need(entry, "result"));
        var manifest = manifest(bundle, files);
        String id = arm.equals("draft") ? "F" : arm;
        check(manifest.packets().containsKey(id) && (!arm.equals("draft") || manifest.references().isEmpty()));
        check(!arm.equals("draft") ? manifest.run().equals(need(companion, "run")) : true);
        for (String k : manifest.packets().keySet()) {
            check(Set.of("F", "P").contains(k));
            pinned(bundle.resolve(k + ".md"), files);
        }
        check(review.equals(McpScope.read(pinned(bundle.resolve("review.json"), files))));
        EditorialPacket.verifyBound(scope.db, bundle, manifest, req, external);
        pinned(folder.resolve("response.md"), files);
        pinned(folder.resolve("result.json"), files);
        String name = arm.equals("draft") ? "Draft-only reading"
                : arm.equals("P")         ? "Compact reading"
                                          : "Full reading";
        var arms = companion.getAsJsonObject("arms");
        if (!arms.has(name) && manifest.packets().size() == 1)
            name = "Single reading";
        var saved = arms.getAsJsonObject(name);
        var v = new EditorialReport.View(manifest);
        v.boundResult(folder, manifest, id, name);
        var now = McpScope.obj(v.runs.get(name));
        check(now.equals(saved) && unchanged(files));
        var leads = Arrays.asList(JSON.fromJson(now.get("proposals"), EditorialAnswer.Lead[].class));
        return new Reading(need(now, "status"), need(now, "reader"), manifest, leads, files,
                now.getAsJsonArray("quarantine").size());
    }
    boolean hasCompanion() {
        return companion != null && unchanged(companionFiles);
    }
    String state(String arm) {
        var r = readings.get(arm);
        if (invalid.contains(arm) || r != null && (!hasCompanion() || !unchanged(r.files)))
            return "invalid or stale";
        if (r == null)
            return "missing reading";
        return switch (r.status) {
            case "abstained" -> "explicit abstention";
            case "leads" -> "citation-valid suggestions";
            case "quarantined" -> "no citation-valid leads";
            case "unavailable" -> "unavailable";
            default -> "invalid or stale";
        };
    }
    String ref(String ref) {
        check(passages.containsKey(ref) || scope.permitted(ref));
        return scope.expose("review passage", label + "\n" + ref);
    }
    Object passage(String ref) throws Exception {
        check(unchanged(baseFiles));
        var p = passages.get(ref);
        if (p == null || !p.revision().isEmpty())
            return McpTools.passage(scope, ref, 0);
        return fields("source", label, "paragraph", p.paragraph(), "text", p.text(), "status", "verified external draft");
    }
    List<String> refs(List<String> ids, Reading r) {
        var v = new EditorialReport.View(r.manifest);
        return ids.stream().map(i -> ref(v.pieces.get(i).ref())).distinct().toList();
    }
    Object call(JsonObject q) throws Exception {
        check(unchanged(baseFiles));
        String view = q.has("view") ? need(q, "view") : "summary";
        if (view.equals("summary")) {
            boolean c = hasCompanion();
            int issues = objects(review, "findings").size();
            var findings = new ArrayList<Object>();
            int idx = 0;
            for (var f : objects(review, "findings"))
                findings.add(fields("handle", scope.expose("finding", label + "\n" + idx++), "family",
                        need(f, "family"), "title", need(f, "title")));
            var coverage = review.getAsJsonObject("coverage");
            boolean compared = coverage.asMap()
                            .values()
                            .stream()
                            .anyMatch(e -> integer(e.getAsJsonObject(), "compared") > 0);
            String status = c    ? need(companion, "javaStatus")
                    : issues > 0 ? "findings"
                    : !compared  ? "no eligible comparison"
                                 : "checked without findings";
            var states = new TreeMap<String, String>();
            for (String arm : List.of("P", "F", "draft")) states.put(arm, state(arm));
            return fields("summary",
                    "Java recorded " + issues + " supported " + (issues == 1 ? "issue" : "issues") + " across "
                            + draft.size() + " draft " + (draft.size() == 1 ? "paragraph. " : "paragraphs. ")
                            + (compared ? "See comparison counts by family." : "Continuity remains unassessed.")
                            + (c ? " Independent: " + companion.get("independentlyComparableClaims")
                                                    + ". Internal: " + companion.get("internalCompared") + "."
                                 : " Independent and internal counts unavailable."),
                    "issues", issues, "coverage", coverage, "javaStatus", status, "independentlyComparableClaims",
                    c ? companion.get("independentlyComparableClaims") : null, "internalCompared",
                    c ? companion.get("internalCompared") : null, "modelCoverage", null, "modelCoverageReason",
                    "Not independently measured", "scope",
                    fields("unit", review.get("scope"), "paragraphs", draft.size(), "eligibleSearchParagraphs",
                            eligible, "firstDraftPassage",
                            scope.caps.contains("passage") && request.has("draft") && !draft.isEmpty()
                                    ? ref(draft.getFirst().ref()) : null,
                            "independentReferenceParagraphs",
                            c ? companion.get("independentReferenceParagraphs") : null, "readingTypes", states),
                    "findings", scope.page(findings, q, "review " + label));
        }
        if (view.equals("finding")) {
            int idx = index("finding", need(q, "handle"), label);
            var f = objects(review, "findings").get(idx);
            return fields("family", f.get("family"), "question", f.get("question"), "interpretation",
                    f.get("reading"), "assumption", f.get("assumption"), "affected",
                    ref(need(f.getAsJsonObject("anchor"), "ref")), "evidence",
                    objects(f, "evidence").stream().map(e -> ref(need(e, "ref"))).toList());
        }
        String arm = choice(q, "reading", "P F draft");
        String status = state(arm);
        if (!status.equals("citation-valid suggestions"))
            return fields("status", status, "rows", List.of(), "withheld",
                    status.equals("no citation-valid leads") ? readings.get(arm).rejected : null);
        var r = readings.get(arm);
        var list = new ArrayList<Object>();
        if (view.equals("leads")) {
            String filter = opt(q, "filter").toLowerCase(Locale.ROOT);
            for (int i = 0; i < r.leads.size(); i++) {
                var l = r.leads.get(i);
                if (!(l.question() + " " + l.tension() + " " + EditorialReport.family(l))
                                .toLowerCase(Locale.ROOT)
                                .contains(filter))
                    continue;
                list.add(fields("handle", scope.expose("lead", label + "\n" + arm + "\n" + i), "question",
                        l.question(), "family", EditorialReport.family(l)));
            }
            return fields("reading", arm, "reader", r.reader, "status", status, "authority",
                    "Proposed interpretation; citation validity establishes location only.", "citationValid",
                    r.leads.size(), "quarantined", r.rejected, "suppliedReferenceParagraphs",
                    r.manifest.packets().get(arm.equals("draft") ? "F" : arm).ids().size(), "matches",
                    scope.page(list, q, "leads " + label), "filterApplied", !filter.isEmpty());
        }
        check(view.equals("evidence"));
        var l = r.leads.get(index("lead", need(q, "handle"), label + "\n" + arm));
        var internal = l.evidence().stream().filter(id -> id.startsWith("D")).toList();
        var independent = l.evidence().stream().filter(id -> !id.startsWith("D")).toList();
        var only = new ArrayList<String>();
        var p = readings.get("P");
        boolean paired =
                arm.equals("F") && p != null && unchanged(p.files) && r.manifest.run().equals(p.manifest.run());
        if (paired)
            for (var id : independent)
                if (id.startsWith("R") && !p.manifest.packets().get("P").ids().contains(id))
                    only.add(id);
        var qualifications = new ArrayList<Object>();
        for (var context : r.manifest.context())
            if (l.evidence().contains(context.id())) {
                qualifications.add(
                        fields("citation", ref(context.ref()), "subject", context.subject(), "relation",
                                context.relation(), "value", context.value(), "qualifiers", context.qualifiers(),
                                "authority", context.status(), "worldFactEstablished", context.established()));
            }
        boolean overlap =
                objects(companion, "cards")
                        .stream()
                        .anyMatch(c
                                -> c.get("possibleOverlap").getAsBoolean()
                                        && new HashSet<>(strings(c, "affected"))
                                                .equals(new HashSet<>(l.affected()))
                                        && new HashSet<>(strings(c, "evidence"))
                                                .equals(new HashSet<>(l.evidence()))
                                        && objects(c, "readings")
                                                .stream()
                                                .anyMatch(x -> need(x, "question").equals(l.question())));
        return fields("reading", arm, "reader", r.reader, "sourceScope",
                arm.equals("draft")       ? "Complete draft only"
                        : arm.equals("F") ? "Full selected references"
                                          : "Compact selected references",
                "status", "Proposed interpretation", "question", l.question(), "interpretation", l.tension(),
                "alternative", l.alternative(), "affected", refs(l.affected(), r), "internalEvidence",
                refs(internal, r), "independentlyEligibleEvidence", refs(independent, r),
                "reviewedQualifications", qualifications, "fullEvidenceOmittedFromCompact",
                paired ? refs(only, r) : null, "possibleOverlap", overlap, "authority",
                "Location verified; literary conclusion unverified.");
    }
    int index(String kind, String handle, String owner) {
        String key = scope.resolve(kind, handle);
        check(key.startsWith(owner + "\n"));
        return Integer.parseInt(key.substring(owner.length() + 1));
    }
}
