package tomoe;

import java.io.PrintStream;
import java.util.List;
import java.util.Map;

final class CompareReports {
    private static final int LIMIT = 8;

    static void summary(Comparison report, Map<String, Extraction.Source> sources, PrintStream out) {
        for (var side : report.inputs()) {
            out.printf("%s  %s (%s) — %d files %s, %d issues%n", side.label(),
                    Reports.display(side.project().displayName()), Reports.display(side.project().binder()),
                    side.files().size(), side.byStatus(), side.issues().size());
            long eligible = side.files().stream().filter(Extraction.Source::eligible).count();
            long trash = side.byStatus().get("extracted") - eligible;
            out.printf("   Roles %s   %d eligible, %d extracted in trash%n", side.byRole(), eligible, trash);
        }
        var t = report.totals();
        out.printf("%nHypothetical reduction in repeated text: %,d eligible words → %,d words (%,d fewer).%n",
                t.eligibleWords(), t.wordsWithOnePerNormalizedDocument(), t.hypotheticalReductionWords());
        out.printf("%,d eligible documents; %,d distinct after normalization.%n", t.eligibleDocuments(), t.normalizedDocuments());
        groups("Exact whole-document matches", report.exactGroups(), sources, out);
        groups("Additional matches after normalization", report.normalizationGroups(), sources, out);
        out.printf("%nParagraph overlaps (%d)%n", report.overlaps().size());
        for (var overlap : preview(report.overlaps())) {
            out.printf("  %s — shared paragraphs %d, shared words %d%n", overlap.scopes(),
                    overlap.sharedParagraphs(), overlap.sharedWords());
            for (var member : preview(overlap.members())) {
                references(member.documents(), sources, out);
                out.printf("      Shared ¶ %s   Unmatched ¶ %s%n", ranges(member.sharedRanges()), ranges(member.unmatchedRanges()));
            }
            omitted(overlap.members(), "document families", out);
        }
        omitted(report.overlaps(), "overlaps", out);
        out.println("\nUse --format json for all file IDs and paragraph locations. Use --diff <id> <id> to inspect wording.");
    }

    private static void groups(String heading, List<Comparison.Group> groups,
                               Map<String, Extraction.Source> sources, PrintStream out) {
        out.printf("%n%s (%d)%n", heading, groups.size());
        for (var group : preview(groups)) {
            out.println("  " + group.scopes());
            references(group.documents(), sources, out);
        }
        omitted(groups, "groups", out);
    }

    private static void references(List<String> ids, Map<String, Extraction.Source> sources, PrintStream out) {
        for (var id : preview(ids)) out.println("    " + Reports.display(sources.get(id).reference()));
        omitted(ids, "occurrences", out);
    }

    private static <T> List<T> preview(List<T> list) {
        return list.subList(0, Math.min(list.size(), LIMIT));
    }

    private static String ranges(List<Comparison.Range> ranges) {
        String result = preview(ranges).toString();
        return ranges.size() > LIMIT ? result + " (" + (ranges.size() - LIMIT) + " ranges omitted)" : result;
    }

    private static void omitted(List<?> list, String what, PrintStream out) {
        if (list.size() > LIMIT) out.printf("    … %d %s omitted%n", list.size() - LIMIT, what);
    }

    static void diff(PairDiff diff, Map<String, Extraction.Source> sources, PrintStream out) {
        out.println(Reports.display(sources.get(diff.firstId()).reference()));
        out.println(Reports.display(sources.get(diff.secondId()).reference()));
        for (var block : diff.common()) {
            out.printf("Shared: %s ¶%d and %s ¶%d (length %d)%n", diff.firstId(), block.firstStart(),
                    diff.secondId(), block.secondStart(), block.paragraphs());
        }
        if (diff.changes().isEmpty()) out.println("Identical extracted text.");
        for (var change : diff.changes()) {
            out.println();
            lines(diff.firstId(), change.firstStart(), change.firstParagraphs(), out);
            lines(diff.secondId(), change.secondStart(), change.secondParagraphs(), out);
            for (var words : change.wording()) {
                if (!words.firstOnly().isEmpty()) out.println("  Only " + diff.firstId() + " | " + visible(words.firstOnly()));
                if (!words.secondOnly().isEmpty()) out.println("  Only " + diff.secondId() + " | " + visible(words.secondOnly()));
            }
        }
    }

    private static void lines(String id, int start, List<String> paragraphs, PrintStream out) {
        for (String p : paragraphs) out.printf("%s ¶%d | %s%n", id, start++, visible(p));
    }

    private static String visible(String text) {
        return Reports.display(TableAddress.display(text).replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n")
                .replace("\t", "\\t").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
                .replace("\u0085", "\\u0085")
                .replace("\ufdd0", "[row]").replace("\ufdd1", "[cell end]").replace("\ufdd2", "[row end]"));
    }
}
