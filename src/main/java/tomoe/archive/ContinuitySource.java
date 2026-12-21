package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.nio.file.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** A single read snapshot. Draft coordinates use Java UTF-16 offsets in the unmodified source. */
final class ContinuitySource {
    record Passage(String ref, String revision, int paragraph, int line, int offset, String text) {}
    record Quote(String ref, int paragraph, int line, int start, int end, String text, String basis) {}
    record Unit(String handle, String kind, String title, List<String> revisions) {}
    static final Pattern SENTENCE = Pattern.compile("[^.!?。！？]+(?:[.!?。！？]+[”’\"']*)?|[.!?。！？]+");
    static final String ACCESS = LoreStore.ELIGIBLE
            + " and f.role in ('primary','notes') and not exists(select 1 from label l where "
            + "l.occurrence=f.occurrence and l.name in ('planning','authorial-knowledge','trash'))";
    final Database db;
    final JsonObject request;
    final String project;
    final Set<String> projects = new LinkedHashSet<>(), withheld = new HashSet<>();
    final Set<String> derived;
    final List<Passage> draft = new ArrayList<>();
    final Map<String, Passage> available = new LinkedHashMap<>();
    final Map<String, List<Quote>> independent = new LinkedHashMap<>();
    final Map<String, List<Quote>> copies = new LinkedHashMap<>();
    final Map<String, Set<String>> blocked = new HashMap<>();
    final Set<String> draftNorm = new HashSet<>();
    final Map<String, Quote> draftWording = new LinkedHashMap<>();
    String scope;
    static String norm(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ")
                .strip();
    }
    static List<Unit> units(Database db, String project) throws Exception {
        record Part(String rev, String title, Importer.Trail trail) {}
        var parts = new ArrayList<Part>();
        for (var r :
                db.rows("select f.* from current_file f where " + ACCESS + " and f.role='primary' and f.alias=?",
                        project))
            parts.add(new Part(
                    str(r, "revision"), str(r, "title"), JSON.fromJson(str(r, "location"), Importer.Trail.class)));
        parts.sort(Comparator.comparing(p
                -> p.trail.items()
                        .stream()
                        .map(n -> String.format(Locale.ROOT, "%08d", n.position()))
                        .reduce("", (a, b) -> a + "/" + b)));
        var units = new LinkedHashMap<String, Unit>();
        for (var p : parts) {
            var chapter = p.trail.items()
                                  .stream()
                                  .filter(n
                                          -> n.title() != null && n.title().strip().matches("(?iu)^chapter\\s+.+")
                                                  && n.nativeId() != null)
                                  .reduce((a, b) -> b);
            String key =
                    chapter.map(n -> "chapter-" + LoreStore.hash(project + "/" + n.nativeId()).substring(0, 20))
                            .orElse(p.rev);
            units.computeIfAbsent(key,
                         k
                         -> new Unit(k, chapter.isPresent() ? "chapter" : "binder item",
                                 chapter.map(Importer.Node::title).orElse(p.title), new ArrayList<>()))
                    .revisions.add(p.rev);
        }
        return List.copyOf(units.values());
    }
    ContinuitySource(Database db, JsonObject q, Path base, boolean restricted) throws Exception {
        this.db = db;
        request = q;
        project = GraphStore.need(q, "project");
        if (!GraphStore.need(q, "universe").equals(db.scalar("select uuid from archive"))
                || db.number("select count(*) from project where alias=?", project) != 1)
            throw new IllegalArgumentException("Unknown universe or project");
        projects.add(project);
        projects.addAll(strings(q, "evidenceProjects"));
        derived = Set.copyOf(strings(q, "dependentParagraphs"));
        for (String ref : derived)
            if (!GraphStore.REF.matcher(ref).matches())
                throw new IllegalArgumentException("Expected a revision paragraph");
        for (String alias : projects)
            if (db.number("select count(*) from project where alias=?", alias) != 1)
                throw new IllegalArgumentException("Unknown evidence project");
        if ((q.has("draft") ? 1 : 0) + (q.has("spans") ? 1 : 0) != 1)
            throw new IllegalArgumentException();
        if (q.has("draft")) {
            String raw = Files.readString(base.resolve(GraphStore.need(q, "draft")));
            var lines = Pattern.compile("[^\\r\\n]*(?:\\r\\n|[\\r\\n]|$)").matcher(raw);
            int start = -1, end = 0, line = 0, firstLine = 1;
            while (lines.find() && lines.start() < raw.length()) {
                line++;
                String body = lines.group().replaceFirst("[\\r\\n]+$", "");
                boolean heading = body.matches("^#{1,6}\\s+.*");
                if ((body.isBlank() || heading) && start >= 0) {
                    draftLine(raw, start, end, firstLine);
                    start = -1;
                }
                if (!body.isBlank()) {
                    if (start < 0) {
                        start = lines.start();
                        firstLine = line;
                    }
                    end = lines.start() + body.length();
                    if (heading) {
                        draftLine(raw, start, end, firstLine);
                        start = -1;
                    }
                }
            }
            if (start >= 0)
                draftLine(raw, start, end, firstLine);
            scope = "External draft · " + draft.size()
                    + " paragraphs, with original line and character positions.";
        } else {
            for (var span : objects(q, "spans")) {
                String rev = GraphStore.need(span, "revision");
                var rows = db.rows("select f.occurrence,p.n,p.raw from current_file f join paragraph p on "
                                + "p.payload=f.payload where " + ACCESS
                                + " and f.alias=? and f.revision=? order by p.n",
                        project, rev);
                int first = span.has("first") ? integer(span, "first") : 1;
                int last = span.has("last") ? integer(span, "last") : rows.size();
                if (first < 1 || last < first || last > rows.size())
                    throw new IllegalArgumentException("Stale selection");
                withheld.add(str(rows.getFirst(), "occurrence"));
                for (var r : rows) {
                    int n = (int) r.get("n");
                    if (n >= first && n <= last)
                        draft.add(new Passage(rev + ":p" + n, rev, n, n, 0, Retrieval.readable(str(r, "raw"))));
                }
            }
            if (draft.isEmpty() || draft.stream().map(Passage::ref).distinct().count() != draft.size())
                throw new IllegalArgumentException("Empty or overlapping selection");
            long items = draft.stream().map(Passage::revision).distinct().count();
            scope = "Archive selection · " + items + " binder item" + (items == 1 ? "" : "s") + ", " + draft.size()
                    + " archived paragraphs"
                    + (items == 1 ? " (paragraphs " + draft.getFirst().paragraph + "–" + draft.getLast().paragraph
                                            + ")"
                                  : "")
                    + ".";
            if (items == 1
                    && units(db, project)
                            .stream()
                            .noneMatch(u
                                    -> u.kind.equals("chapter")
                                            && u.revisions.contains(draft.getFirst().revision)))
                scope += " Chapter boundaries and the preceding chapter are unverified.";
        }
        if (q.has("replaces")) {
            var occ =
                    db.scalar("select o.id from revision r join occurrence o on o.id=r.occurrence join project p "
                                    + "on p.id=o.project where r.id=? and p.alias=?",
                            GraphStore.need(q, "replaces"), project);
            if (occ == null)
                throw new IllegalArgumentException("Unknown replacement");
            withheld.add(occ.toString());
        }
        // Restricted reading gets only an existing released narrative projection. No archive-wide lookup.
        for (var p : draft) {
            block(p.text, true);
            for (var s : sentences(p, "Draft")) draftWording.putIfAbsent(norm(s.text), s);
        }
        for (String occ : withheld)
            for (var r : db.rows("select distinct p.raw from revision r join paragraph p on p.payload=r.payload "
                                 + "where r.occurrence=?",
                         occ))
                block(Retrieval.readable(str(r, "raw")), false);
        if (restricted)
            return;
        for (String alias : projects)
            for (var r : db.rows("select f.revision,f.occurrence,p.n,p.raw from current_file f join paragraph p "
                                 + "on p.payload=f.payload where " + ACCESS
                                 + " and f.alias=? order by f.revision,p.n",
                         alias)) {
                if (withheld.contains(str(r, "occurrence")))
                    continue;
                int n = (int) r.get("n");
                String rev = str(r, "revision"), ref = rev + ":p" + n;
                if (derived.contains(ref))
                    continue;
                var p = new Passage(ref, rev, n, n, 0, Retrieval.readable(str(r, "raw")));
                available.put(ref, p);
                for (var s : sentences(p, "Independent wording · story order unknown")) {
                    String norm = norm(s.text);
                    if (norm.isEmpty())
                        continue;
                    Set<String> hits = overlap(norm);
                    if (!hits.isEmpty()) {
                        for (String hit : hits)
                            if (draftNorm.contains(hit))
                                copies.computeIfAbsent(hit, k -> new ArrayList<>())
                                        .add(quote(p, s.start, s.end, "Matching wording · origin uncertain"));
                    } else
                        independent.computeIfAbsent(ref, k -> new ArrayList<>()).add(s);
                }
            }
    }
    void draftLine(String raw, int start, int end, int line) {
        String text = raw.substring(start, end);
        if (!text.isBlank())
            draft.add(new Passage("draft:p" + (draft.size() + 1), "", draft.size() + 1, line, start, text));
    }
    void block(String text, boolean isDraft) {
        var m = SENTENCE.matcher(text);
        while (m.find()) {
            String k = norm(m.group());
            if (!k.isEmpty()) {
                blocked.computeIfAbsent(k.split(" ", 2)[0], x -> new HashSet<>()).add(k);
                if (isDraft)
                    draftNorm.add(k);
            }
        }
    }
    Set<String> overlap(String norm) {
        var hits = new HashSet<String>();
        String padded = " " + norm + " ";
        for (String word : norm.split(" "))
            for (String k : blocked.getOrDefault(word, Set.of()))
                if (padded.contains(" " + k + " "))
                    hits.add(k);
        return hits;
    }
    static Quote quote(Passage p, int a, int b, String basis) {
        int line = p.line
                + (int) Pattern.compile("\\r\\n|[\\r\\n]").matcher(p.text.substring(0, a)).results().count();
        return new Quote(p.ref, p.paragraph, line, a, b, p.text.substring(a, b), basis);
    }
    static List<Quote> sentences(Passage p, String basis) {
        var result = new ArrayList<Quote>();
        var m = SENTENCE.matcher(p.text);
        while (m.find()) {
            int a = m.start(), b = m.end();
            while (a < b && Character.isWhitespace(p.text.charAt(a))) a++;
            if (a < b)
                result.add(quote(p, a, b, basis));
        }
        return result;
    }
    boolean eligible(String ref, int start, String wording) {
        var p = available.get(ref);
        if (p == null || start < 0 || !p.text.startsWith(wording, start))
            return false;
        // Every touched sentence must survive the lineage exclusion.
        var clean = independent.getOrDefault(ref, List.of());
        return !wording.isBlank()
                && sentences(p, "")
                           .stream()
                           .filter(s -> s.start < start + wording.length() && s.end > start)
                           .allMatch(s -> clean.stream().anyMatch(c -> c.start == s.start));
    }
    boolean eligibleRef(String ref) {
        var p = available.get(ref);
        return p != null && eligible(ref, 0, p.text);
    }
}
