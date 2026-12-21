package tomoe.archive;

import static tomoe.archive.Database.*;

import java.util.*;
import java.util.regex.Pattern;
import tomoe.TableAddress;

/**
 * Lexical ranking and exact evidence groups. Reordering Group instances never changes a quote or its provenance.
 */
final class Retrieval {
    static final Pattern BREAK = Pattern.compile("\\r\\n|[\\r\\n\\u0085\\u2028\\u2029]");
    static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}’']*");
    private static final Pattern QUOTES = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern ADDRESSED_CELL = Pattern.compile("\ufdd0\ufdd0([^\ufdd2]+)\ufdd2");
    private static final Pattern HORIZONTAL_CELL = Pattern.compile("(\\d+):(\\d+),\\d+(?:@1,\\d+|>\\d+,\\d+)?");
    static final Set<String> STOP =
            Set.of("a", "an", "the", "in", "of", "to", "what", "which", "who", "when", "where", "how", "is", "was",
                    "are", "were", "did", "do", "does", "and", "for", "with", "about", "on", "at", "by");
    private static final Pattern CONTINUATION =
            Pattern.compile("(?iu)^(?:he|she|her|his|it|they|their|however|instead|except|but|this|these)\\b.*");

    record Query(String original, List<String> terms, List<String> phrases) {
        static Query of(String input) {
            if (input == null || input.isBlank() || input.length() > 4096
                    || input.codePoints().anyMatch(c -> c >= 0xfdd0 && c <= 0xfdd2))
                throw new IllegalArgumentException("Supply a query of 1–4096 characters.");
            String lower = Importer.fold(input);
            var phrases = QUOTES.matcher(lower).results().map(m -> m.group(1)).toList();
            if (lower.chars().filter(c -> c == '"').count() != phrases.size() * 2L)
                throw new IllegalArgumentException("Unbalanced or empty quoted phrase.");
            var all = WORD.matcher(lower).results().map(m -> m.group()).distinct().toList();
            var terms = all.stream().filter(w -> !STOP.contains(w)).toList();
            if (all.isEmpty() || all.size() > 64)
                throw new IllegalArgumentException("Use 1–64 distinct query terms.");
            return new Query(input, terms.isEmpty() ? all : terms, phrases);
        }
    }
    record Source(String project, String occurrence, String revision, String title, String path, String branch,
            String role) {}
    static final class Document {
        final Source source;
        final String raw;
        final int[] starts, ends, tableFirst, tableLast;
        Document(Source source, String raw) {
            this.source = source;
            this.raw = raw;
            var begin = new ArrayList<Integer>();
            var end = new ArrayList<Integer>();
            begin.add(0);
            var lines = BREAK.matcher(raw);
            while (lines.find()) {
                end.add(lines.start());
                begin.add(lines.end());
            }
            end.add(raw.length());
            starts = begin.stream().mapToInt(i -> i).toArray();
            ends = end.stream().mapToInt(i -> i).toArray();
            tableFirst = new int[starts.length];
            Arrays.fill(tableFirst, -1);
            tableLast = new int[starts.length];
            markTables();
        }
        String span(int first, int last) {
            return raw.substring(starts[first], ends[last]);
        }
        private void markTables() {
            int first = -1;
            boolean open = false;
            for (int n = 0; n <= starts.length; n++) {
                String p = n == starts.length ? "" : span(n, n);
                boolean marker = p.indexOf('\ufdd0') >= 0 || p.indexOf('\ufdd1') >= 0 || p.indexOf('\ufdd2') >= 0;
                if (first >= 0 && (n == starts.length || (!open && !marker))) {
                    Arrays.fill(tableFirst, first, n, first);
                    Arrays.fill(tableLast, first, n, n - 1);
                    limitHorizontalRows(first, n);
                    first = -1;
                }
                if (marker && first < 0) first = n;
                // Flat cells can continue through unmarked paragraphs. Complex cells repeat their address.
                if (marker) open = p.lastIndexOf('\ufdd0') > p.lastIndexOf('\ufdd2');
            }
        }
        // With an addressed, horizontal-only grid we can end after the complete matching row.
        // Keep the prefix (including headers); nested and vertical merges keep their entire layout.
        private void limitHorizontalRows(int start, int end) {
            String table = null;
            var rows = new ArrayList<String>();
            for (int i = start; i < end; i++) {
                String row = null;
                var cells = ADDRESSED_CELL.matcher(span(i, i));
                while (cells.find()) {
                    var address = HORIZONTAL_CELL.matcher(cells.group(1));
                    if (!address.matches()) return;
                    if (table == null) table = address.group(1);
                    if (!table.equals(address.group(1))) return;
                    if (row == null) row = address.group(2);
                    if (!row.equals(address.group(2))) return;
                }
                if (row == null) return;
                rows.add(row);
            }
            for (int i = 1; i < rows.size(); i++) {
                if (rows.get(i).equals(rows.getFirst())) continue;
                int last = i;
                while (last + 1 < rows.size() && rows.get(last + 1).equals(rows.get(i))) last++;
                Arrays.fill(tableLast, start + i, start + last + 1, start + last);
                i = last;
            }
        }
    }
    record Span(Document document, int first, int last) {
        String raw() {
            return document.span(first, last);
        }
        String ref() {
            return document.source.revision() + ":p" + (first + 1) + (first == last ? "" : "-" + (last + 1));
        }
        boolean overlaps(Span other) {
            return document == other.document && first <= other.last && other.first <= last;
        }
    }
    record Score(int covered, int bodyTerms, boolean phrase, int distance, boolean titleMatch) {
        int points() {
            return 1000 * covered + (phrase ? 300 : 0) + 30 * bodyTerms + (titleMatch ? 25 : 0)
                    + (100 - Math.min(100, distance));
        }
    }
    record Candidate(Span span, Span core, Score score) {}
    record Group(Candidate best, List<Span> sources) {}
    record Ranked(Query query, List<Group> groups, int eligibleDocuments, Map<String, Object> coverage) {}

    static Ranked rank(Database db, Query query, Discovery.Filters filters, boolean excludePrivate)
            throws Exception {
        return rank(db, query, filters, excludePrivate, null);
    }

    // A production view grants access to whole reviewed revisions. Null denotes local author review.
    static Ranked rank(Database db, Query query, Discovery.Filters filters, boolean excludePrivate,
            Set<String> disclosed) throws Exception {
        var args = new ArrayList<Object>();
        String where = Discovery.where(filters, args);
        if (excludePrivate)
            where += " AND NOT EXISTS(SELECT 1 FROM label l WHERE l.occurrence=f.occurrence AND "
                    + "l.name='authorial-knowledge')";
        if (disclosed != null) {
            where += " AND f.revision IN (SELECT value FROM json_each(?))";
            args.add(JSON.toJson(disclosed));
        }
        var docs = db.rows("SELECT f.alias,f.occurrence,f.revision,f.title,f.path,f.branch,f.role,p.raw FROM "
                        + "current_file f JOIN payload p ON p.id=f.payload" + where
                        + " AND f.status='extracted' ORDER BY f.alias,f.path",
                args.toArray());
        return rankRows(query, docs, new Discovery(db).coverageCounts(filters.project()));
    }

    static Ranked rankRows(Query query, List<Map<String,Object>> docs, Map<String,Object> coverage) {
        var groups = new LinkedHashMap<String, Group>();
        for (var r : docs) {
            var source = new Source(str(r, "alias"), str(r, "occurrence"), str(r, "revision"), str(r, "title"),
                    str(r, "path"), str(r, "branch"), str(r, "role"));
            var d = new Document(source, str(r, "raw"));
            var title = Importer.fold(Objects.toString(source.title(), ""));
            var titleTerms = words(title);
            boolean firstParagraph = true;
            var seen = new HashSet<String>();
            for (int i = 0; i < d.starts.length; i++) {
                String body = d.span(i, i);
                if (body.isBlank()) continue;
                var score = score(query, title, titleTerms, body);
                boolean titleLead = firstParagraph;
                firstParagraph = false;
                if (score == null || (score.bodyTerms == 0 && !titleLead)) continue;
                int first = i, last = i;
                if (d.tableFirst[i] >= 0) {
                    first = d.tableFirst[i];
                    last = d.tableLast[i];
                } else {
                    if (i > 0 && CONTINUATION.matcher(body.strip()).matches() && neighbor(d, i - 1)) first--;
                    if (i + 1 < d.starts.length && neighbor(d, i + 1)
                            && CONTINUATION.matcher(d.span(i + 1, i + 1).strip()).matches())
                        last++;
                }
                var span = new Span(d, first, last);
                var core = new Span(d, i, i);
                var candidate = new Candidate(span, core, score);
                String key = span.raw();
                Group old = groups.get(key);
                if (old == null) {
                    old = new Group(candidate, new ArrayList<>());
                    groups.put(key, old);
                }
                if (seen.add(span.ref())) old.sources.add(span);
                if (better(candidate, old.best) < 0) groups.put(key, new Group(candidate, old.sources));
            }
        }
        var ranked = new ArrayList<>(groups.values());
        ranked.sort((a, b) -> better(a.best, b.best));
        return new Ranked(query, ranked, docs.size(), coverage);
    }

    private static int better(Candidate a, Candidate b) {
        int diff = Integer.compare(b.score.points(), a.score.points());
        if (diff != 0) return diff;
        diff = Integer.compare(a.span.document.ends[a.span.last] - a.span.document.starts[a.span.first],
                b.span.document.ends[b.span.last] - b.span.document.starts[b.span.first]);
        if (diff != 0) return diff;
        diff = a.span.document.source.project.compareTo(b.span.document.source.project);
        if (diff != 0) return diff;
        diff = a.span.document.source.path.compareTo(b.span.document.source.path);
        return diff == 0 ? Integer.compare(a.core.first, b.core.first) : diff;
    }
    private static boolean neighbor(Document d, int n) {
        String text = d.span(n, n);
        return d.tableFirst[n] < 0 && !text.isBlank() && text.length() <= 400;
    }
    static Set<String> words(String text) {
        var set = new HashSet<String>();
        WORD.matcher(text).results().forEach(m -> set.add(m.group()));
        return set;
    }
    private static Score score(Query q, String title, Set<String> titleTerms, String raw) {
        String text = Importer.fold(TableAddress.searchable(raw));
        // Structural markers interrupt phrases. Distance is measured inside a single cell.
        var matched = new HashSet<String>();
        int distance = 100;
        boolean exact = false;
        String full = Importer.fold(q.original).replace("\"", "").strip();
        for (String cell : text.split("[\ufdd0-\ufdd2]")) {
            var window = new ArrayDeque<String>();
            var frequency = new HashMap<String, Integer>();
            var tokens = WORD.matcher(cell);
            while (tokens.find()) {
                String w = tokens.group();
                boolean hit = q.terms.contains(w);
                if (hit) {
                    matched.add(w);
                    frequency.merge(w, 1, Integer::sum);
                }
                window.addLast(hit ? w : "");
                while (!window.isEmpty()
                        && (window.peekFirst().isEmpty() || frequency.get(window.peekFirst()) > 1)) {
                    var removed = window.removeFirst();
                    if (!removed.isEmpty()) frequency.merge(removed, -1, Integer::sum);
                }
                if (hit && frequency.size() == q.terms.size()) distance = Math.min(distance, window.size());
            }
            exact |= cell.contains(full);
        }
        int body = matched.size();
        for (String w : q.terms)
            if (titleTerms.contains(w)) matched.add(w);
        if (matched.isEmpty() || q.phrases.stream().anyMatch(p -> !text.contains(p) && !title.contains(p)))
            return null;
        return new Score(matched.size(), body, exact || title.contains(full), distance, title.contains(full));
    }

    static String readable(String exact) {
        return TableAddress.display(exact)
                .replace("\ufdd0", "[row]")
                .replace("\ufdd1", "[cell end]")
                .replace("\ufdd2", "[row end]");
    }
    static Object preview(Ranked ranked, int limit, boolean explain) {
        var rows = new ArrayList<Object>();
        for (var group : ranked.groups.stream().limit(limit).toList()) {
            var c = group.best;
            var s = c.span.document.source;
            var row = fields("reference", c.span.ref(), "project", s.project, "title", s.title, "branch", s.branch,
                    "copies", group.sources.size());
            if (explain) row.put("why", c.score);
            rows.add(row);
        }
        return fields("eligibleDocuments", ranked.eligibleDocuments, "groups", ranked.groups.size(), "results",
                rows, "coverage", ranked.coverage);
    }
}
