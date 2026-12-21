package tomoe.archive;

import static tomoe.archive.ContinuitySource.*;
import static tomoe.archive.ContinuityReview.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

final class ContinuityOutput {
    static final String EMPTY = "No supported issues found in the checks performed";
    static String html(String s) {
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
    static String header(String title) {
        return """
                <!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'">
                <style>
                :root{color-scheme:light;color:#272a27;background:#f8f6ef;font:17px/1.55 Georgia,serif}
                body{max-width:49rem;margin:3rem auto;padding:0 1.4rem}h1,h2,h3,summary,small{font-family:system-ui,sans-serif}
                h1{font-size:2.2rem;letter-spacing:-.04em}h2{font-size:1.2rem;margin-top:2rem}h3{font-size:1rem}
                details{margin:.8rem 0;border-top:1px solid #bfb9ab;padding:.7rem 0}summary{cursor:pointer;font-weight:600}
                blockquote{margin:.7rem 0;padding:.4rem 1rem;border-left:3px solid #536956;white-space:pre-wrap}
                small{color:#49564d}code{overflow-wrap:anywhere}mark{background:#efe0af}a{color:#365743}
                </style><title>""" + html(title) + "</title><main><h1>" + html(title) + "</h1>";
    }
    static String loc(Quote s) {
        return s.ref().startsWith("draft:") ? "Draft · paragraph " + s.paragraph() + ", line " + s.line()
                                            : "Archive · paragraph " + s.paragraph();
    }
    static Object restricted(ContinuitySource src, Path out) throws Exception {
        var q = src.request;
        var approved = new ArrayList<String>();
        if (q.has("telling") && q.has("placement") && ContinuityRecords.exists(src.db, "narrative_change")) {
            // Director text alone has been released. The raw draft, full citations and author graph never enter
            // this result.
            var req = ContinuityCommand.object("placement", need(q, "placement"), "view", "director", "boundary",
                    q.has("boundary") ? need(q, "boundary") : "after", "limit", Integer.MAX_VALUE);
            var book = new NarrativeBook(src.db, src);
            var telling = book.records.get(need(q, "telling"));
            var rows = ContinuityCommand.object("rows", List.of());
            if (telling != null && need(telling, "type").equals("telling")) {
                var v = new NarrativeView(book, telling, objects(telling, "placements"));
                int pos = v.index(need(q, "placement"));
                if (pos >= 0) {
                    for (var span : objects(v.beat(v.order.get(pos)), "spans")) {
                        if (!v.permitted(span))
                            continue;
                        String ref = need(span, "ref");
                        if (src.derived.contains(ref))
                            continue;
                        var meta = src.db.rows("select alias,occurrence from current_file f where revision=? and "
                                        + ContinuitySource.ACCESS,
                                ref.split(":")[0]);
                        if (meta.size() != 1 || !src.projects.contains(str(meta.getFirst(), "alias"))
                                || src.withheld.contains(str(meta.getFirst(), "occurrence")))
                            continue;
                        var w = GraphStore.window(src.db, ref);
                        var b = w.blocks().getFirst();
                        var p = new Passage(ref, w.rev(), b.n(), b.n(), 0, b.text());
                        src.available.put(ref, p);
                        src.independent.put(ref,
                                sentences(p, "Approved source")
                                        .stream()
                                        .filter(s -> src.overlap(norm(s.text())).isEmpty())
                                        .toList());
                    }
                    rows = JSON.toJsonTree(v.query(req, false)).getAsJsonObject();
                }
            }
            for (var row : objects(rows, "rows")) {
                approved.add(need(row, "text"));
            }
        }
        String summary = approved.isEmpty() ? "No approved screen detail is available at this cutoff."
                                            : "Approved screen direction at the selected cutoff.";
        var data = fields("audience", "director", "summary", summary, "approved", approved);
        StringBuilder page =
                new StringBuilder(header("Director’s reading")).append("<p>").append(summary).append("</p>");
        approved.forEach(s -> page.append("<blockquote>").append(html(s)).append("</blockquote>"));
        write(out, Map.of("index.html", page + "</main></html>", "review.json", JSON.toJson(data)));
        return fields("audience", "director", "approved", approved.size());
    }
    static Object author(ContinuityReview review, Path out, Map<String, JsonObject> decisions, long started)
            throws Exception {
        var src = review.src;
        var active = new ArrayList<Card>();
        var filed = new ArrayList<Object>();
        var reopened = new LinkedHashMap<String, String>();
        for (var c : review.cards) {
            var d = decisions.get(c.key());
            if (d == null || need(d, "action").equals("undo")) {
                active.add(c);
                continue;
            }
            if (!need(d, "version").equals(c.version())) {
                reopened.put(c.key(), "Reopened because the cited wording, premise or decision changed.");
                active.add(c);
            } else if (need(d, "action").equals("repair")) {
                reopened.put(c.key(), "Repair acknowledged. The cited wording still raises this question.");
                active.add(c);
            } else
                filed.add(fields("finding", c, "decision", d));
        }
        var passages = new LinkedHashMap<String, Passage>();
        src.draft.forEach(p -> passages.put(p.ref(), p));
        int citations = 0;
        for (var c : review.cards) {
            var evidence = new ArrayList<>(c.evidence());
            evidence.add(c.anchor());
            for (var e : evidence) {
                var p = passages.getOrDefault(e.ref(), src.available.get(e.ref()));
                if (p == null || !p.text().substring(e.start(), e.end()).equals(e.text()))
                    throw new IllegalStateException("Unresolved citation");
                passages.put(p.ref(), p);
                citations++;
            }
        }
        var lead = active.isEmpty() ? src.draft.stream().filter(p -> !p.text().isBlank()).findFirst().orElse(null)
                                    : passages.get(active.getFirst().anchor().ref());
        if (active.isEmpty() && !review.readings.isEmpty())
            lead = passages.get(review.readings.values().iterator().next().evidence().ref());
        String summary = active.isEmpty()
                ? EMPTY
                : active.size() + " place" + (active.size() == 1 ? "" : "s") + " to revisit";
        if (active.isEmpty() && !filed.isEmpty())
            summary = "All supported questions have a local review decision";
        var body = new StringBuilder(header("Continuity reading"));
        if (lead != null)
            body.append("<blockquote>")
                    .append(html(lead.text()))
                    .append("</blockquote><small>Paragraph ")
                    .append(lead.paragraph())
                    .append(" · ")
                    .append(html(src.scope))
                    .append("</small>");
        body.append("<h2>").append(summary).append("</h2>");
        int i = 0;
        for (var c : active) {
            body.append(i++ < 5 ? "<details open>" : "<details>")
                    .append("<summary>")
                    .append(html(c.title()))
                    .append(" · ")
                    .append(html(c.priority()))
                    .append("</summary>");
            quoteHtml(body, c.anchor(), passages);
            for (var e : c.evidence()) quoteHtml(body, e, passages);
            body.append("<p>")
                    .append(html(c.reading()))
                    .append("</p><p><b>Question</b> ")
                    .append(html(c.question()))
                    .append("</p><small>")
                    .append(html(c.assumption()))
                    .append("</small>");
            if (reopened.containsKey(c.key()))
                body.append("<p>").append(html(reopened.get(c.key()))).append("</p>");
            if (review.repairs.containsKey(c.key()))
                body.append("<p><b>Optional repair</b> ").append(html(review.repairs.get(c.key()))).append("</p>");
            body.append("<p><small>Review key <code>").append(c.key()).append("</code></small></p></details>");
        }
        if (!review.readings.isEmpty()) {
            body.append("<h2>What the passage establishes</h2>");
            for (var reading : review.readings.values()) {
                quoteHtml(body, reading.evidence(), passages);
                body.append("<p>").append(html(reading.interpretation())).append("</p>");
            }
        }
        body.append("<h2>What was checked</h2><p>")
                .append(html(src.scope))
                .append(" Earlier draft actions are internal evidence. ")
                .append("Archive order has no implied story time.</p>");
        for (var e : review.coverage.entrySet()) {
            var c = e.getValue();
            body.append("<p><b>")
                    .append(html(e.getKey()))
                    .append("</b> · ")
                    .append(html(c.status))
                    .append("<br>")
                    .append(html(c.detail))
                    .append(" <small>")
                    .append(c.detected)
                    .append(" detected · ")
                    .append(c.eligible)
                    .append(" eligible · ")
                    .append(c.compared)
                    .append(" compared</small></p>");
        }
        if (review.coverage.values().stream().noneMatch(c -> c.compared > 0))
            body.append("<p>No comparable claims were established in this scope.</p>");
        if (!src.copies.isEmpty()) {
            body.append("<details><summary>Matching wording elsewhere</summary><p>These passages locate repeated "
                    + "wording. Their origin is uncertain.</p>");
            src.copies.forEach((phrase, refs) -> {
                var d = src.draftWording.get(phrase);
                body.append("<details><summary>Paragraph ")
                        .append(d.paragraph())
                        .append(" · ")
                        .append(html(d.text()))
                        .append("</summary>");
                for (var match : refs) {
                    var p = src.available.get(match.ref());
                    if (!p.text().substring(match.start(), match.end()).equals(match.text()))
                        throw new IllegalStateException("Unresolved locator");
                    passages.put(p.ref(), p);
                    quoteHtml(body, match, passages);
                }
                body.append("</details>");
            });
            body.append("</details>");
        }
        body.append("<details><summary>Read the selected passage</summary>");
        for (var p : src.draft)
            body.append("<p><small>Paragraph ")
                    .append(p.paragraph())
                    .append("</small><br>")
                    .append(html(p.text()))
                    .append("</p>");
        body.append("</details>");
        if (!filed.isEmpty() || !review.resolved.isEmpty()) {
            body.append("<details><summary>Deferred, intentional or resolved</summary>");
            for (String s : review.resolved) body.append("<p>").append(html(s)).append("</p>");
            for (var x : filed) {
                var item = JSON.toJsonTree(x).getAsJsonObject();
                var d = item.getAsJsonObject("decision");
                body.append("<p>")
                        .append(html(need(item.getAsJsonObject("finding"), "title")))
                        .append(" · ")
                        .append(html(need(d, "action")))
                        .append(" · ")
                        .append(html(need(d, "reason")))
                        .append("</p>");
            }
            body.append("</details>");
        }
        var report = fields("audience", "author", "summary", summary, "scope", src.scope, "opening", lead,
                "findings", active, "filed", filed, "reopened", reopened, "resolved", review.resolved, "coverage",
                review.coverage, "readings", review.readings, "optionalRepairs", review.repairs, "repeatedWording",
                src.copies, "passages", passages);
        var diagnostics = fields("families", review.coverage, "premiseTrace", review.traces.values(),
                "verifiedReadingCitations", review.readings.size(), "verifiedFindingCitations", citations,
                "citationFailures", 0, "eligibleArchiveParagraphsScanned", src.available.size(), "searchLimit",
                null, "draftParagraphs", src.draft.size(), "actionable", active.size(), "verifiedWordingLocators",
                src.copies.values().stream().mapToInt(List::size).sum(), "elapsedMilliseconds",
                (System.nanoTime() - started) / 1_000_000);
        write(out,
                Map.of("index.html", body + "</main></html>", "review.json", JSON.toJson(report),
                        "diagnostics.json", JSON.toJson(diagnostics)));
        return fields("paragraphs", src.draft.size(), "findings", active.size(), "comparisons",
                review.coverage.values().stream().mapToInt(c -> c.compared).sum(), "verifiedCitations", citations);
    }
    static void quoteHtml(StringBuilder out, Quote s, Map<String, Passage> p) {
        if (!p.get(s.ref()).text().substring(s.start(), s.end()).equals(s.text()))
            throw new IllegalStateException("Unresolved quotation");
        out.append("<small>")
                .append(html(loc(s)))
                .append(" · ")
                .append(html(s.basis()))
                .append("</small><blockquote>")
                .append(html(s.text()))
                .append("</blockquote><details><summary>Read in context</summary><p>");
        String text = p.get(s.ref()).text();
        out.append(html(text.substring(0, s.start())))
                .append("<mark>")
                .append(html(s.text()))
                .append("</mark>")
                .append(html(text.substring(s.end())))
                .append("</p><small>")
                .append(html(s.ref()))
                .append(" · ")
                .append(s.start())
                .append("–")
                .append(s.end())
                .append("</small></details>");
    }
    static Path privatePath(Path path) throws Exception {
        var p = Database.safePath(path);
        if (!p.startsWith(Path.of("workfiles/reports").toAbsolutePath())
                || p.equals(Path.of("workfiles/reports").toAbsolutePath()))
            throw new IllegalArgumentException("Choose a private report location");
        return p;
    }
    static void write(Path requested, Map<String, String> files) throws Exception {
        Path out = privatePath(requested);
        if (Files.exists(out))
            throw new FileAlreadyExistsException("Choose a fresh report directory");
        Files.createDirectories(out.getParent());
        var stage = Files.createTempDirectory(out.getParent(), ".reading-",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        try {
            for (var e : files.entrySet())
                Files.writeString(Database.reserve(stage.resolve(e.getKey())), e.getValue() + "\n");
            Files.move(stage, out);
        } finally {
            if (Files.exists(stage)) {
                for (String k : files.keySet()) Files.deleteIfExists(stage.resolve(k));
                Files.delete(stage);
            }
        }
    }
}
