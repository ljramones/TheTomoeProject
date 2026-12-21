package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.ContinuityOutput.html;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

/** Consolidation works only on independently obtained reviews bound to their original request. */
final class EditorialReport {
    record Reading(String origin, String question, String tension, String alternative, String repair,
            String reportedType) {}
    static final class Card {
        String family, priority;
        final List<String> affected, evidence;
        final List<Reading> readings = new ArrayList<>();
        boolean possibleOverlap;
        Card(String family, String priority, List<String> affected, List<String> evidence, Reading r) {
            this.family = family;
            this.priority = priority;
            this.affected = affected;
            this.evidence = evidence;
            readings.add(r);
        }
        boolean java() {
            return readings.stream().anyMatch(r -> r.origin.equals("Java"));
        }
        boolean hybrid() {
            return java()
                    || readings.stream().anyMatch(
                            r -> r.origin.equals("Compact reading") || r.origin.equals("Single reading"));
        }
    }
    static String family(EditorialAnswer.Lead l) {
        String text = (l.question() + " " + l.tension()).toLowerCase(Locale.ROOT);
        if (text.matches("(?s).*\\b(count|stock|deplet\\w*|vials?|supply|replenish\\w*|inventor\\w*)\\b.*"))
            return ContinuityReview.QUANTITY;
        if (text.matches("(?s).*\\b(reveal\\w*|conceal\\w*|disclos\\w*|setup|payoff|camera|lesson)\\b.*"))
            return ContinuityReview.REVEAL;
        if (text.matches("(?s).*\\b(father|mother|sibling|kinship|parentage|family|upbringing)\\b.*"))
            return ContinuityReview.ID;
        if (text.matches("(?s).*\\b(heard|hear|hearing|witness\\w*|firsthand|testimony|know|knowledge)\\b.*"))
            return ContinuityReview.KNOW;
        if (text.matches("(?s).*\\b(handoff|holder|lent|lend|return\\w*|possess\\w*|transfer\\w*|carried|wore|"
                    + "access)\\b.*"))
            return ContinuityReview.PROP;
        if (text.matches("(?s).*\\b(timing|flashback|chronology|dates?|simultaneous\\w*)\\b.*"))
            return ContinuityReview.TIME;
        return "Other";
    }
    static final class View {
        final Map<String, EditorialPacket.Piece> pieces = new LinkedHashMap<>();
        final List<Card> cards = new ArrayList<>();
        final Map<String, Object> runs = new LinkedHashMap<>();

        String reader;
        View(EditorialPacket.Manifest m) {
            m.draft().forEach(p -> pieces.put(p.id(), p));
            m.references().forEach(p -> pieces.put(p.id(), p));
            for (var c : m.context()) {
                pieces.put(c.id(),
                        new EditorialPacket.Piece(c.id(), c.ref(), c.ref().split(":")[0],
                                Integer.parseInt(c.ref().split(":p")[1]), c.quote()));
            }
        }
        String javaId(JsonObject q, JsonObject baseline) {
            String ref = q.get("ref").getAsString();
            for (var p : pieces.values())
                if (p.ref().equals(ref))
                    return p.id();
            var p = baseline.getAsJsonObject("passages").getAsJsonObject(ref);
            String id = "J" + (pieces.size() + 1);
            pieces.put(id,
                    new EditorialPacket.Piece(id, ref, p.get("revision").getAsString(),
                            p.get("paragraph").getAsInt(), p.get("text").getAsString()));
            return id;
        }
        void java(JsonObject baseline) {
            for (var f : NarrativeBook.objects(baseline, "findings")) {
                var anchor = javaId(f.getAsJsonObject("anchor"), baseline);
                var evidence = NarrativeBook.objects(f, "evidence")
                                       .stream()
                                       .map(q -> javaId(q, baseline))
                                       .distinct()
                                       .toList();
                cards.add(new Card(str(f, "family"), str(f, "priority"), List.of(anchor), evidence,
                        new Reading("Java", str(f, "question"), str(f, "reading"), str(f, "assumption"), null,
                                str(f, "priority"))));
            }
        }
        void add(EditorialAnswer.Lead l, String origin) {
            String family = family(l);
            var r = new Reading(origin, l.question(), l.tension(), l.alternative(), l.repair(), l.type());
            var candidate = new Card(family, "Editorial question", l.affected(), l.evidence(), r);
            for (var c : cards) {
                if (Collections.disjoint(c.affected, candidate.affected))
                    continue;
                boolean sameAnchor = new HashSet<>(c.affected).equals(new HashSet<>(candidate.affected));
                boolean sameSources = new HashSet<>(c.evidence).equals(new HashSet<>(candidate.evidence));
                if (sameAnchor && sameSources
                        && (c.family.equals(family) && !family.equals("Other")
                                || c.readings.stream().anyMatch(old
                                        -> old.question.equals(l.question())
                                                && old.tension.equals(l.tension())))) {
                    if (!c.readings.contains(r))
                        c.readings.add(r);
                    return;
                }
                if (c.family.equals(family) || sameSources)
                    candidate.possibleOverlap = true;
            }
            cards.add(candidate);
        }
        void result(Path folder, EditorialPacket.Manifest m, String arm, String label) throws Exception {
            boundResult(ContinuityOutput.privatePath(folder), m, arm, label);
        }
        void boundResult(Path dir, EditorialPacket.Manifest m, String arm, String label) throws Exception {
            var pp = Objects.requireNonNull(m.packets().get(arm));
            var result = ContinuityCommand.read(dir.resolve("result.json"));
            if (!m.version().equals(str(result, "version")) || !m.run().equals(str(result, "run"))
                    || !arm.equals(str(result, "arm")) || !pp.hash().equals(str(result, "packetDigest"))
                    || !pp.key().equals(str(result, "request")))
                throw new IllegalArgumentException("Different request");
            String name = str(result, "reader");
            if (reader != null && !reader.equals(name))
                throw new IllegalArgumentException("Compare one reader at a time");
            reader = name;
            String saved = Files.readString(dir.resolve("response.md"));
            if (!saved.endsWith("\n"))
                throw new IllegalArgumentException();
            String raw = saved.substring(0, saved.length() - 1);
            if (!EditorialPacket.hash(raw).equals(str(result, "rawDigest")))
                throw new IllegalArgumentException("Changed answer");
            EditorialAnswer.Parsed parsed;
            if (!"complete".equals(str(result, "completion")))
                parsed = new EditorialAnswer.Parsed("unavailable", List.of(), List.of(str(result, "completion")));
            else
                try {
                    parsed = EditorialAnswer.parse(raw, m, arm, "local".equals(str(result, "operation")));
                } catch (IllegalArgumentException mismatch) {
                    parsed = new EditorialAnswer.Parsed(
                            "unparseable", List.of(), List.of("request identity mismatch"));
                }
            runs.put(label,
                    fields("reader", name, "completion", result.get("completion"), "status", parsed.status(),
                            "quarantine", parsed.quarantine(), "stats", result.get("stats"), "leads",
                            parsed.leads().size(), "request", pp.key(), "rawResponsePreserved", true, "proposals",
                            parsed.leads()));
            for (var l : parsed.leads()) add(l, label);
        }
    }
    static String str(JsonObject o, String k) {
        return o.get(k).getAsString();
    }
    static Object render(Database db, EditorialPacket.Manifest m, Path bundle, Path out, Map<String, String> opts)
            throws Exception {
        ContinuityCommand.options(opts, "bundle full compact single-bundle single out");
        var baseline = ContinuityCommand.read(bundle.resolve("review.json"));
        var request = Path.of(m.request());
        var src = new ContinuitySource(db, ContinuityCommand.read(request), request.getParent(), false);
        var j = ContinuityCommand.assess(src);
        var view = new View(m);
        view.java(baseline);
        boolean single = m.references().isEmpty(), tie = !single && !m.packets().containsKey("P");
        if (opts.containsKey("compact"))
            view.result(Path.of(opts.get("compact")), m, "P", "Compact reading");
        if (opts.containsKey("full"))
            view.result(Path.of(opts.get("full")), m, "F", single || tie ? "Single reading" : "Full reading");
        if (opts.containsKey("single") != opts.containsKey("single-bundle"))
            throw new IllegalArgumentException();
        if (opts.containsKey("single")) {
            var other = EditorialPacket.verify(db, Path.of(opts.get("single-bundle")));
            if (!other.draft().equals(m.draft()) || !other.references().isEmpty()
                    || !m.context().equals(other.context()) || !other.requestDigest().equals(m.requestDigest())
                    || other.run().equals(m.run()))
                throw new IllegalArgumentException();
            view.result(Path.of(opts.get("single")), other, "F", "Draft-only reading");
        }
        int independent = j.independentComparisons.size(), internal = j.internalComparisons.size();
        int count = baseline.getAsJsonArray("findings").size();
        String status = independent + internal == 0 ? "no eligible comparison"
                : count == 0                        ? "checked without findings"
                                                    : "findings";
        String explanation = m.draft().size() + " draft paragraphs reviewed. "
                + (independent == 0 ? "No independently comparable claim was established by Java."
                                    : independent + " claims compared with independent evidence by Java.")
                + " " + internal + " internal comparisons. "
                + (independent + internal == 0 ? "Continuity remains unassessed for the Java comparison."
                                               : count + " actionable Java findings.");
        view.cards.sort(Comparator
                        .comparingInt((Card c)
                                              -> c.priority.equals("Contradiction") ? 0
                                        : c.java()                                  ? 1
                                        : c.possibleOverlap                         ? 3
                                                                                    : 2)
                        .thenComparingInt(c -> Integer.parseInt(c.affected.getFirst().substring(1))));
        var page = new StringBuilder(ContinuityOutput.header("A second reading"));
        // Pick the five priority cards first, then present that short list in manuscript order.
        int visible = Math.min(5, view.cards.size());
        view.cards.subList(0, visible)
                .sort(Comparator.comparingInt(c -> Integer.parseInt(c.affected.getFirst().substring(1))));
        int i = 0;
        for (var c : view.cards) {
            var first = c.readings.getFirst();
            page.append(i++ < 5 ? "<details open>" : "<details>")
                    .append("<summary>")
                    .append(html(first.question))
                    .append("</summary><small>")
                    .append(html(c.java()               ? "Found by Java"
                                    : c.possibleOverlap ? "Possible overlap · author-only lead"
                                                        : "Additional editorial lead"))
                    .append(" · ")
                    .append(html(c.priority))
                    .append("</small>");
            page.append("<blockquote>")
                    .append(html(view.pieces.get(c.affected.getFirst()).text()))
                    .append("</blockquote>");
            for (var reading : c.readings) {
                page.append("<p><b>")
                        .append(html(reading.origin))
                        .append("</b> ")
                        .append(html(reading.tension))
                        .append("</p><p>")
                        .append(html(reading.alternative))
                        .append("</p>");
                if (reading.repair != null)
                    page.append("<p>Optional repair · ").append(html(reading.repair)).append("</p>");
            }
            page.append("<details><summary>Check the passages and their authority</summary>");
            var sources = new LinkedHashSet<>(c.affected);
            sources.addAll(c.evidence);
            for (var id : sources) {
                var p = view.pieces.get(id);
                String basis = id.startsWith("D") ? "Internal draft"
                        : id.startsWith("C")      ? "Reviewed source"
                                                  : "Reference wording";
                page.append("<small>")
                        .append(html(id))
                        .append(" · ")
                        .append(basis)
                        .append(" · paragraph ")
                        .append(p.paragraph())
                        .append("</small><blockquote>")
                        .append(html(p.text()))
                        .append("</blockquote>");
                if (id.startsWith("C")) {
                    var e = m.context().stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
                    page.append("<p>")
                            .append(html(e.status() + " · " + Objects.toString(e.subject(), "unknown subject")
                                    + " · " + e.relation() + " · " + Objects.toString(e.value(), "unknown value")
                                    + " · " + e.qualifiers()))
                            .append("</p>");
                }
            }
            page.append("<p>The citations locate the wording. A speaker’s account, an observation, a plan and an "
                    + "established event carry different authority. Unregistered identities, times and "
                    + "attributions remain unknown.</p></details></details>");
        }
        for (var c : m.context())
            for (var other : c.opposed())
                if (c.id().compareTo(other) < 0)
                    page.append("<h2>Check the supplied established records</h2><p>These records have opposite "
                                + "polarity for the same reviewed roles, state and stated time.</p><blockquote>")
                            .append(html(c.quote()))
                            .append("</blockquote><blockquote>")
                            .append(html(view.pieces.get(other).text()))
                            .append("</blockquote>");
        page.append("<h2>Scope of this reading</h2><p>")
                .append(html(explanation))
                .append("</p><p>")
                .append(html(m.scope()))
                .append(" The bounded reference selection contains ")
                .append(m.references().size())
                .append(" paragraphs. ");
        if (!single && !tie) {
            for (String arm : List.of("Compact reading", "Full reading"))
                if (!view.runs.containsKey(arm))
                    page.append(html(arm)).append(" unavailable. ");
        }
        if (view.runs.isEmpty())
            page.append("No second reading is available. ");
        for (var entry : view.runs.entrySet()) {
            String s = JSON.toJsonTree(entry.getValue()).getAsJsonObject().get("status").getAsString();
            page.append(html(entry.getKey()))
                    .append(" · ")
                    .append(switch (s) {
                        case "abstained" -> "reader explicitly abstained";
                        case "leads" -> "cited suggestions above";
                        case "quarantined" -> "no concern passed the citation check";
                        default -> "no usable reading available";
                    })
                    .append(". ");
        }
        page.append("The extent of model coverage is unknown.</p><p><a href=\"java.html\">Java reading and "
                + "optional wording matches</a></p></main></html>");
        int hybrid = (int) view.cards.stream().filter(Card::hybrid).count();
        var basis = new LinkedHashMap<String, Object>();
        for (var p : view.pieces.values()) {
            var entry = m.context().stream().filter(e -> e.id().equals(p.id())).findFirst().orElse(null);
            var q = entry == null ? Map.<String, String>of() : entry.qualifiers();
            basis.put(p.id(),
                    fields("revision", p.revision(), "ref", p.ref(), "subject",
                            entry == null ? null : entry.subject(), "relation",
                            entry == null ? null : entry.relation(), "value", entry == null ? null : entry.value(),
                            "time", q.get("time"), "polarity", q.get("polarity"), "account", q.get("account"),
                            "holder", q.get("holder"), "observer", q.get("observer"), "speaker", q.get("speaker"),
                            "modality", q.get("modality"), "disclosure",
                            entry != null && entry.relation().equals("narrative disclosure") ? entry.status()
                                                                                             : null,
                            "authority", entry == null ? "passage wording" : entry.status(),
                            "worldFactEstablished", entry != null && entry.established()));
        }
        var companion = fields("version", "009a-1", "run", m.run(), "draftParagraphs", m.draft().size(),
                "independentReferenceParagraphs", m.references().size(), "javaNormalEvidenceParagraphs",
                src.available.size(), "independentlyComparableClaims", independent, "internalCompared", internal,
                "javaCompared", j.coverage.values().stream().mapToInt(c -> c.compared).sum(), "javaFindings",
                count, "javaStatus", status, "modelCoverage", null, "fullCompactStatus",
                single ? "inapplicable"
                        : tie ? "context tie"
                              : "distinct packets",
                "arms", view.runs, "hybridCards", hybrid, "hybridAdditionalCards", hybrid - count,
                "uncertainMatches", view.cards.stream().filter(c -> c.possibleOverlap).count(), "cards",
                view.cards, "reviewedContext", m.context(), "evidenceBasis", basis, "evidence", view.pieces);
        var tech = new StringBuilder("# Technical reading\n\n")
                           .append(explanation)
                           .append("\n\n")
                           .append("| Request | Draft | Reference | Fixed and common | Serialized input (Burr) "
                                   + "|\n|---|---:|---:|---:|---:|\n");
        m.packets().forEach((arm, p)
                                    -> tech.append("| ")
                                            .append(arm)
                                            .append(" | ")
                                            .append(p.draftTokens())
                                            .append(" | ")
                                            .append(p.referenceTokens())
                                            .append(" | ")
                                            .append(p.fixedTokens())
                                            .append(" | ")
                                            .append(p.totalTokens())
                                            .append(" |\n"));
        tech.append("\nFull and compact status — ")
                .append(companion.get("fullCompactStatus"))
                .append(". Burr counts use the pinned Llama vocabulary. Native counters and first citation "
                        + "failures are in technical.json.\n");
        tech.append("\n| Reading | Status | Location-checked leads | Quarantined | Native input | Native output | "
                    + "Elapsed ms | Calls |\n")
                .append("|---|---|---:|---:|---:|---:|---:|---:|\n");
        for (var entry : view.runs.entrySet()) {
            var r = JSON.toJsonTree(entry.getValue()).getAsJsonObject();
            var stats = r.getAsJsonObject("stats");
            tech.append("| ")
                    .append(entry.getKey())
                    .append(" | ")
                    .append(str(r, "status"))
                    .append(" | ")
                    .append(r.get("leads"))
                    .append(" | ")
                    .append(r.getAsJsonArray("quarantine").size());
            for (String key : List.of("nativeInput", "nativeOutput", "elapsedMs", "calls"))
                tech.append(" | ").append(stats.has(key) ? stats.get(key).getAsString() : "unknown");
            tech.append(" |\n");
        }
        tech.append("\nJ + P adds ")
                .append(hybrid - count)
                .append(" cards to the Java reading. "
                        + "Citations verify locations. They do not measure accuracy or author time saved.\n");
        ContinuityOutput.write(out,
                Map.of("index.html", page.toString(), "java.html",
                        Files.readString(bundle.resolve("java.html")).stripTrailing(), "review.json",
                        Files.readString(bundle.resolve("review.json")).stripTrailing(), "comparison.json",
                        JSON.toJson(companion), "technical.md", tech.toString(), "technical.json",
                        JSON.toJson(fields("comparison", companion, "packets", m.packets(), "tokenizer",
                                m.tokenizer(), "retrieval", m.retrieval()))));
        return fields(
                "cards", view.cards.size(), "independentCompared", independent, "internalCompared", internal);
    }
}
