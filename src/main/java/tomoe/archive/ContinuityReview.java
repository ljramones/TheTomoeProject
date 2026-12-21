package tomoe.archive;

import static tomoe.archive.ContinuitySource.*;
import java.util.*;

final class ContinuityReview {
    static final String QUANTITY = "Quantities", PROP = "Possession and physical state",
                        TIME = "Time and location", ID = "Identity and relationships",
                        KNOW = "Knowledge and attribution", REVEAL = "Narrative disclosure";
    record Card(String key, String version, String priority, String family, String title, Quote anchor,
            List<Quote> evidence, String reading, String question, String assumption, int order) {}
    static final class Coverage {
        int detected, eligible, compared, issues;
        String status = "insufficient evidence", detail;
        Coverage(String detail) {
            this.detail = detail;
        }
    }
    final Map<String, Coverage> coverage = new LinkedHashMap<>();
    final List<Card> cards = new ArrayList<>();
    final Map<String, String> repairs = new LinkedHashMap<>();
    final List<String> resolved = new ArrayList<>();
    record Reading(Quote evidence, String interpretation) {}
    final Map<String, Reading> readings = new LinkedHashMap<>();
    final Map<String, Integer> repeats = new HashMap<>();
    record Trace(String anchor, String family, String stage, String missing) {}
    final Map<List<String>, Trace> traces = new LinkedHashMap<>();
    String point = "";
    final ContinuitySource src;
    final String scopeKey;
    ContinuityReview(ContinuitySource src) {
        this.src = src;
        scopeKey = Database.JSON.toJson(List.of(src.request.get("universe"), src.project,
                src.request.has("draft") ? src.request.get("draft") : new TreeSet<>(src.withheld),
                NarrativeBook.opt(src.request, "telling"), NarrativeBook.opt(src.request, "placement"),
                NarrativeBook.opt(src.request, "viewpoint"), NarrativeBook.opt(src.request, "audience")));
        coverage.put(QUANTITY, new Coverage("Explicit opening set and count, followed by bounded changes."));
        coverage.put(PROP, new Coverage("A completed handoff and a use of the same described object."));
        coverage.put(
                ID, new Coverage("An explicit correction or a reviewed identity link is needed across sources."));
        coverage.put(
                TIME, new Coverage("Comparable exact instants and exclusive physical presence are required."));
        coverage.put(KNOW,
                new Coverage(
                        "A reviewed speaker, listener or observer and a comparable story point are required."));
        coverage.put(REVEAL,
                new Coverage("A telling, placement and approved disclosure or setup decisions are required."));
    }
    void at(Quote s) {
        point = s.ref() + "/" + s.start();
    }
    void detected(String f) {
        if (traces.putIfAbsent(List.of(point, f),
                    new Trace(point, f, "detected", "No eligible comparison. " + coverage.get(f).detail))
                == null)
            coverage.get(f).detected++;
    }
    void eligible(String f) {
        detected(f);
        if (traces.get(List.of(point, f)).stage.equals("detected")) {
            coverage.get(f).eligible++;
            traces.put(List.of(point, f),
                    new Trace(point, f, "eligible", "No comparable second premise in the assessed scope."));
        }
    }
    final Set<List<String>> internalComparisons = new HashSet<>(), independentComparisons = new HashSet<>();
    void compared(String f) {
        compared(f, false);
    }
    void compared(String f, boolean independent) {
        (independent ? independentComparisons : internalComparisons).add(List.of(point,f));
        eligible(f);
        if (traces.get(List.of(point, f)).stage.equals("eligible")) {
            coverage.get(f).compared++;
            traces.put(List.of(point, f), new Trace(point, f, "compared", null));
        }
    }
    void add(String family, String logical, String priority, String title, Quote anchor, List<Quote> other,
            String reading, String question, String assumption, String dependencies) {
        if (other.isEmpty())
            throw new IllegalArgumentException("A finding needs comparison evidence");
        String group = LoreStore.hash(scopeKey + family + "/" + logical);
        String key = group.substring(0, 16) + "-" + repeats.merge(group, 1, Integer::sum);
        other = other.stream()
                        .map(s
                                -> s.basis().equals("Internal draft")
                                        ? new Quote(s.ref(), s.paragraph(), s.line(), s.start(), s.end(), s.text(),
                                                  "Earlier in this draft · internal evidence")
                                        : s)
                        .toList();
        var premises = other.stream()
                               .map(s
                                       -> List.of(s.ref().startsWith("draft:") ? "internal" : s.ref(), s.text(),
                                               s.basis()))
                               .toList();
        String version = LoreStore.hash(
                Database.JSON.toJson(List.of(anchor.ref().startsWith("draft:") ? "draft" : anchor.ref(),
                        anchor.text(), premises, reading, assumption, dependencies)));
        int order = 0;
        for (var p : src.draft) {
            if (p.ref().equals(anchor.ref()))
                break;
            order++;
        }
        cards.add(new Card(key, version, priority, family, title, anchor, List.copyOf(other), reading, question,
                assumption, order));
        coverage.get(family).issues++;
    }
    void finish() {
        cards.sort(Comparator
                        .comparingInt((Card c)
                                              -> List.of("Contradiction", "Check this", "Competing accounts")
                                                      .indexOf(c.priority))
                        .thenComparingInt(Card::order)
                        .thenComparingInt(c -> c.anchor.start()));
        for (var c : coverage.values()) {
            if (c.issues > 0)
                c.status = "checked with issues";
            else if (c.compared > 0)
                c.status = c.detected > c.eligible ? "partial coverage"
                                                   : "checked without an issue in the assessed scope";
            else if (c.detected > 0)
                c.status = "partial coverage";
            else if (c == coverage.get(QUANTITY) || c == coverage.get(PROP) || c == coverage.get(TIME))
                c.status = "not applicable to the recognized wording";
        }
    }
}
