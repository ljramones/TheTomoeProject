package tomoe;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Public report data contains references, positions and counts only. */
record Comparison(int formatVersion, List<Extraction.Side> inputs, Totals totals, List<Group> exactGroups,
                  List<Group> normalizationGroups, List<Overlap> overlaps) {
    record Totals(int eligibleDocuments, int normalizedDocuments, long eligibleWords,
                  long wordsWithOnePerNormalizedDocument, long hypotheticalReductionWords) {}
    record Group(List<String> scopes, List<String> documents) {}
    record Range(int first, int last) {
        @Override public String toString() { return first == last ? "" + first : first + "–" + last; }
    }
    record Hits(int passage, List<Integer> paragraphs) {}
    record Member(List<String> documents, List<Hits> hits, List<Range> sharedRanges, List<Range> unmatchedRanges) {}
    record Overlap(List<String> scopes, int sharedParagraphs, long sharedWords, List<Member> members) {}

    static Comparison of(Extraction a, Extraction b) {
        // String map keys check equality after hash lookup. Neither IDs nor titles identify text.
        var exact = new LinkedHashMap<String, List<String>>();
        var normalized = new LinkedHashMap<String, Family>();
        long totalWords = 0;
        int eligible = 0;
        for (var input : List.of(a, b)) {
            for (var file : input.side().files()) {
                if (!file.eligible()) continue;
                eligible++;
                var text = input.documents().get(file.id());
                totalWords += text.words();
                exact.computeIfAbsent(text.raw(), k -> new ArrayList<>()).add(file.id());
                var family = normalized.computeIfAbsent(text.normalized(), k -> new Family(text));
                family.ids.add(file.id());
            }
        }
        var exactGroups = new ArrayList<Group>();
        for (var ids : exact.values()) {
            if (ids.size() > 1) exactGroups.add(new Group(scopes(ids), ids));
        }
        var normalizationGroups = new ArrayList<Group>();
        long retainedWords = 0;
        for (var family : normalized.values()) {
            retainedWords += family.text.words();
            if (exact.get(family.text.raw()).size() < family.ids.size()) {
                normalizationGroups.add(new Group(scopes(family.ids), family.ids));
            }
        }
        var totals = new Totals(eligible, normalized.size(), totalWords, retainedWords, totalWords - retainedWords);
        return new Comparison(1, List.of(a.side(), b.side()), totals, exactGroups, normalizationGroups,
                overlaps(new ArrayList<>(normalized.values())));
    }

    private static List<String> scopes(List<String> ids) {
        long a = ids.stream().filter(id -> id.startsWith("A:")).count();
        long b = ids.size() - a;
        var result = new ArrayList<String>();
        if (a > 1) result.add("within-A");
        if (b > 1) result.add("within-B");
        if (a > 0 && b > 0) result.add("cross-project");
        return result;
    }

    private static final class Family {
        final TextContent text;
        final List<String> ids = new ArrayList<>();
        final Map<String, List<Integer>> positions = new LinkedHashMap<>();

        Family(TextContent text) {
            this.text = text;
            String[] paragraphs = text.normalized().split("\n", -1);
            for (int i = 0; i < paragraphs.length; i++) {
                if (!TextContent.blankBody(paragraphs[i])) {
                    positions.computeIfAbsent(paragraphs[i], k -> new ArrayList<>()).add(i + 1);
                }
            }
        }
    }

    private static List<Overlap> overlaps(List<Family> families) {
        var inverted = new LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < families.size(); i++) {
            for (String paragraph : families.get(i).positions.keySet()) {
                inverted.computeIfAbsent(paragraph, k -> new ArrayList<>()).add(i);
            }
        }
        // Rare paragraphs nominate pairs. High-frequency paragraphs nominate one group,
        // regardless of how many documents repeat the line or how often it occurs in each.
        Set<List<Integer>> candidates = new LinkedHashSet<>();
        for (var posting : inverted.values()) {
            if (posting.size() > 8) candidates.add(posting);
            else {
                for (int i = 0; i < posting.size(); i++) {
                    for (int j = i + 1; j < posting.size(); j++) candidates.add(List.of(posting.get(i), posting.get(j)));
                }
            }
        }
        var result = new ArrayList<Overlap>();
        for (var ids : candidates) result.add(overlap(ids.stream().map(families::get).toList()));
        result.sort(Comparator.comparingLong(Overlap::sharedWords).reversed()
                .thenComparing(Comparator.comparingInt(Overlap::sharedParagraphs).reversed()));
        return result;
    }

    private static Overlap overlap(List<Family> families) {
        var smallest = families.stream().min(Comparator.comparingInt(f -> f.positions.size())).orElseThrow();
        var shared = new LinkedHashMap<String, Integer>();
        long words = 0;
        int paragraphs = 0;
        for (var entry : smallest.positions.entrySet()) {
            String passage = entry.getKey();
            int count = entry.getValue().size();
            for (var family : families) {
                count = Math.min(count, family.positions.getOrDefault(passage, List.of()).size());
                if (count == 0) break;
            }
            if (count > 0) {
                shared.put(passage, count);
                words += (long) count * TextContent.wordCount(passage);
                paragraphs += count;
            }
        }
        var members = new ArrayList<Member>();
        for (var family : families) {
            var hits = new ArrayList<Hits>();
            var matched = new BitSet();
            for (var entry : shared.entrySet()) {
                var positions = family.positions.get(entry.getKey());
                hits.add(new Hits(hits.size() + 1, positions));
                for (int i = 0; i < entry.getValue(); i++) matched.set(positions.get(i));
            }
            int length = family.text.paragraphs().size();
            members.add(new Member(family.ids, hits, ranges(matched, length, true), ranges(matched, length, false)));
        }
        // Scope requires two different normalized texts here. Repeats inside one family
        // already belong to the whole-document groups.
        var memberSides = families.stream().map(f -> f.ids.stream().map(id -> id.charAt(0)).distinct().toList()).toList();
        long a = memberSides.stream().filter(s -> s.contains('A')).count();
        long b = memberSides.stream().filter(s -> s.contains('B')).count();
        var scopes = new ArrayList<String>();
        if (a > 1) scopes.add("within-A");
        if (b > 1) scopes.add("within-B");
        if (a > 0 && b > 0) scopes.add("cross-project");
        return new Overlap(scopes, paragraphs, words, members);
    }

    private static List<Range> ranges(BitSet matched, int length, boolean value) {
        var result = new ArrayList<Range>();
        int i = 1;
        while (i <= length) {
            int start = value ? matched.nextSetBit(i) : matched.nextClearBit(i);
            if (start < 0 || start > length) break;
            int end = value ? matched.nextClearBit(start) : matched.nextSetBit(start);
            if (end < 0 || end > length) end = length + 1;
            result.add(new Range(start, end - 1));
            i = end;
        }
        return result;
    }
}
