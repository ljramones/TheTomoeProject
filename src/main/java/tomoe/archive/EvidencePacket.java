package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.Retrieval.*;

import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/** Selections contain immutable source ranges. Only an explicit export writes the rendered evidence. */
final class EvidencePacket {
    private static final int MAX_SPANS = 4;
    record Selection(Span span, List<Span> copies) {}
    record Result(String markdown, Map<String, Object> preview, Map<String, Object> manifest) {}

    static Result select(Ranked ranked, List<Group> order, TokenCounter encoder, int budget,
            boolean includePrivate) throws Exception {
        return select(ranked, order, encoder, budget, includePrivate, false, null);
    }

    static Result select(Ranked ranked, List<Group> order, TokenCounter encoder, int budget,
            boolean includePrivate, boolean distinctDocuments, List<String> trace) throws Exception {
        return select(ranked, order, encoder, budget, includePrivate, distinctDocuments, trace, Span::ref);
    }
    static Result select(Ranked ranked, List<Group> order, TokenCounter encoder, int budget, boolean includePrivate,
            boolean distinctDocuments, List<String> trace, Function<Span, String> citation) throws Exception {
        if (!encoder.exact())
            throw new IllegalArgumentException("A strict packet budget requires a verified exact tokenizer.");
        if (budget <= 0) throw new IllegalArgumentException("Budget must be positive.");
        var selected = new ArrayList<Selection>();
        var reasons = new TreeMap<String, Integer>();
        for (var group : order) {
            var candidate = group.best();
            String omitted = null;
            if (candidate.score().covered() < ranked.query().terms().size())
                omitted = "partial lexical match";
            else if (selected.size() >= MAX_SPANS)
                omitted = "evidence breadth limit";
            else if (distinctDocuments
                    && selected.stream().anyMatch(s -> s.span.document() == candidate.span().document()))
                omitted = "source already sampled";
            else {
                var span = candidate.span();
                Selection proposed = new Selection(span, group.sources());
                String text = Importer.fold(tomoe.TableAddress.searchable(span.raw()));
                if (redundant(proposed, selected))
                    omitted = "already represented";
                else if ((candidate.score().bodyTerms() < ranked.query().terms().size()
                                 && !words(text).containsAll(ranked.query().terms()))
                        || ranked.query().phrases().stream().anyMatch(p -> !text.contains(p)))
                    omitted = "match relies on uncited title";
                else if (!selected.isEmpty() && ranked.query().terms().size() == 1
                        && !contributes(text, ranked.query()))
                    omitted = "only repeats query wording";
                else
                    omitted = add(selected, proposed, ranked, encoder, budget, citation);
            }
            if (trace != null) trace.add(omitted == null ? "admitted" : omitted);
            if (omitted != null) reasons.merge(omitted, 1, Integer::sum);
        }
        String packet = selected.isEmpty() ? null : render(ranked, selected, citation);
        int tokens = packet == null ? 0 : encoder.count(packet);
        if (tokens > budget) throw new IllegalStateException("Final serialized packet exceeds its budget.");
        var refs = selected.stream().map(s -> s.span.ref()).toList();
        var preview = fields("availableGroups", order.size(), "selectedSpans", selected.size(), "references", refs,
                "tokens", tokens, "budget", budget, "exact", true, "tokenizer", encoder.identity(), "omissions",
                reasons, "coverage", ranked.coverage(), "result",
                packet != null ? "ready for local author review"
                               : (order.isEmpty() ? "no matching evidence" : "no qualifying evidence fits"));
        var manifest = new LinkedHashMap<>(preview);
        manifest.put("serialization",
                "UTF-8 Markdown v1, complete file with final LF; excludes manifest, chat framing, caller "
                        + "instructions and output reserve");
        manifest.put("visibility",
                includePrivate ? "explicit local inclusion of authorial-knowledge"
                               : "authorial-knowledge excluded before ranking");
        manifest.put("selected",
                selected.stream()
                        .map(s
                                -> fields("reference", s.span.ref(), "sources",
                                        s.copies.stream()
                                                .map(c
                                                        -> fields("reference", c.ref(), "location",
                                                                c.document().source))
                                                .toList()))
                        .toList());
        return new Result(packet, preview, manifest);
    }

    private static boolean redundant(Selection proposed, List<Selection> selected) {
        String raw = proposed.span.raw();
        for (Selection s : selected) {
            if (s.span.raw().equals(raw)) return true;
            if (s.copies.stream().anyMatch(a
                        -> proposed.copies.stream().anyMatch(b
                                -> a.document() == b.document() && a.first() <= b.first()
                                        && a.last() >= b.last())))
                return true;
        }
        return false;
    }
    private static boolean contributes(String text, Query query) {
        return words(text).stream().anyMatch(w -> !query.terms().contains(w) && !Retrieval.STOP.contains(w));
    }

    private static String add(ArrayList<Selection> selected, Selection next, Ranked ranked, TokenCounter encoder,
            int budget, Function<Span, String> citation) throws Exception {
        var trial = new ArrayList<>(selected);
        // Two editions may share a paragraph before diverging. Keep its alternate citations in
        // the manifest and print only the new suffix, with its own exact revision range.
        if (!trial.isEmpty() && next.span.document().tableFirst[next.span.first()] < 0) {
            var old = trial.getLast();
            int length = old.span.last() - old.span.first() + 1;
            int last = next.span.first() + length - 1;
            if (last < next.span.last()
                    && next.span.document().span(next.span.first(), last).equals(old.span.raw())) {
                var aliases = new LinkedHashSet<>(old.copies);
                for (var copy : next.copies)
                    aliases.add(new Span(copy.document(), copy.first(), copy.first() + length - 1));
                trial.set(trial.size() - 1, new Selection(old.span, List.copyOf(aliases)));
                var suffix = new Span(next.span.document(), last + 1, next.span.last());
                next = new Selection(suffix,
                        next.copies.stream()
                                .map(s -> new Span(s.document(), s.first() + length, s.last()))
                                .toList());
            }
        }
        // Merge overlapping ranges when both citations identify the same source; never extend a copied passage
        // under another book's reference. Retain independent variants when their provenance differs.
        for (var it = trial.listIterator(); it.hasNext();) {
            var old = it.next();
            if (!old.span.overlaps(next.span)) continue;
            if (old.copies.size() != 1 || next.copies.size() != 1) return "overlap with a cited variant";
            var joined = new Span(next.span.document(), Math.min(old.span.first(), next.span.first()),
                    Math.max(old.span.last(), next.span.last()));
            next = new Selection(joined, List.of(joined));
            it.remove();
        }
        trial.add(next);
        if (encoder.count(render(ranked, trial, citation)) > budget) return "coherent span exceeds budget";
        selected.clear();
        selected.addAll(trial);
        return null;
    }
    static String render(Ranked ranked, List<Selection> selected) {
        return render(ranked, selected, Span::ref);
    }
    static String render(Ranked ranked, List<Selection> selected, Function<Span, String> citation) {
        var out = new StringBuilder("# Evidence\n\n")
                          .append(ranked.query().original())
                          .append("\n\nCoverage: ")
                          .append(ranked.coverage().get("affectedFiles"))
                          .append(" unresolved files, ")
                          .append(ranked.coverage().get("inventoryWarnings"))
                          .append(" inventory warnings.\n");
        for (var item : selected)
            out.append("\n[").append(citation.apply(item.span)).append("]\n").append(readable(item.span.raw())).append('\n');
        return out.toString();
    }
    static void export(Database db, Path requested, Result result) throws Exception {
        if (result.markdown == null) return;
        Path privateRoot = Path.of("workfiles").toAbsolutePath().normalize();
        Path dest = requested.toAbsolutePath().normalize();
        if (db.path.startsWith(privateRoot) && !dest.startsWith(privateRoot))
            throw new IllegalArgumentException("Export private archive packets under workfiles/.");
        Path manifest = db.output(dest.resolveSibling(dest.getFileName() + ".manifest.json"));
        Path packet = null;
        try {
            packet = db.output(requested);
            Files.writeString(manifest, JSON.toJson(result.manifest) + "\n");
            Files.writeString(packet, result.markdown);
        } catch (Exception e) {
            if (packet != null) Files.deleteIfExists(packet);
            Files.deleteIfExists(manifest);
            throw e;
        }
    }
}
