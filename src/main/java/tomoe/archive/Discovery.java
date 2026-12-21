package tomoe.archive;

import static tomoe.archive.Database.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import tomoe.Inventory;

final class Discovery {
    static final Set<String> LABELS =
            Set.of("manuscript", "worldbuilding", "research", "planning", "exploration", "authorial-knowledge");
    private final Database db;
    Discovery(Database db) {
        this.db = db;
    }

    private List<Map<String, Object>> binders(String project) throws Exception {
        return db.rows("""
                SELECT p.alias,b.id,b.inventory FROM project p JOIN binder b ON b.id=p.binder
                WHERE (? IS NULL OR alias=?) ORDER BY alias
                """, project, project);
    }

    private Map<String, Object> coverage(String project) throws Exception {
        var gaps = db.rows("""
                SELECT alias AS project,occurrence,revision,path,branch,role,status,reasons,version,fingerprint
                FROM current_file WHERE status IN ('failed','unsupported','ambiguous') AND (? IS NULL OR alias=?)
                ORDER BY alias,path
                """, project, project);
        var counts = new TreeMap<String, Integer>();
        for (var g : gaps) {
            var reasons = JSON.fromJson(str(g, "reasons"), String[].class);
            g.put("reasons", reasons);
            for (String reason : reasons) counts.merge(reason, 1, Integer::sum);
        }
        var issues = new ArrayList<Object>();
        for (var b : binders(project)) {
            var inventory = JSON.fromJson(str(b, "inventory"), Inventory.class);
            for (var issue : inventory.issues()) issues.add(fields("project", b.get("alias"), "issue", issue));
        }
        return fields("complete", gaps.isEmpty() && issues.isEmpty(), "affectedFiles", gaps.size(), "reasonCounts",
                counts, "unresolved", gaps, "inventoryIssues", issues);
    }

    Object status(String project, String reason) throws Exception {
        if (project != null && db.scalar("SELECT id FROM project WHERE alias=?", project) == null)
            throw new IllegalArgumentException("Unknown project alias.");
        var projects = new ArrayList<Object>();
        for (var b : binders(project)) {
            var inv = JSON.fromJson(str(b, "inventory"), Inventory.class);
            projects.add(fields("alias", b.get("alias"), "binderItems", inv.items().size(), "inventoriedFiles",
                    inv.files().size()));
        }
        var tally = db.rows("""
                SELECT alias AS project,branch,role,status,count(*) AS files,
                       sum(CASE WHEN status='extracted' AND branch!='trash' THEN 1 ELSE 0 END) AS eligible,
                       sum(CASE WHEN status='extracted' AND branch!='trash' THEN words ELSE 0 END) AS words
                FROM current_file LEFT JOIN payload ON payload.id=current_file.payload
                WHERE (? IS NULL OR alias=?) GROUP BY alias,branch,role,status ORDER BY alias,branch,role,status
                """, project, project);
        var repeated = db.rows("""
                SELECT count(*) AS groups,coalesce(sum(copies),0) AS occurrences FROM (
                  SELECT count(*) AS copies FROM current_file f JOIN paragraph q ON q.payload=f.payload
                  WHERE f.status='extracted' AND f.branch!='trash' AND q.nonblank=1 AND (? IS NULL OR f.alias=?)
                  GROUP BY q.raw HAVING count(*)>1)
                """, project, project).getFirst();
        var coverage = coverage(project);
        if (reason != null) {
            @SuppressWarnings("unchecked") var gaps = (List<Map<String, Object>>) coverage.get("unresolved");
            coverage.put("unresolved",
                    gaps.stream()
                            .filter(g
                                    -> Arrays.stream((String[]) g.get("reasons"))
                                            .anyMatch(r -> Importer.fold(r).contains(Importer.fold(reason))))
                            .toList());
        }
        return fields("universe", db.scalar("SELECT universe FROM archive"), "projects", projects, "counts", tally,
                "repeatedPassages", repeated, "coverage", coverage);
    }

    record Filters(String project, String branch, String role, String label) {
        Filters {
            if ("body".equals(role)) role = "primary";
            if ("note".equals(role)) role = "notes";
            if (label != null && !label.equals("unclassified") && !LABELS.contains(label))
                throw new IllegalArgumentException("Unknown author label.");
            if (branch != null && !Set.of("manuscript", "research", "trash", "other", "unknown").contains(branch))
                throw new IllegalArgumentException("Unknown binder branch.");
            if (role != null
                    && !Set.of("primary", "notes", "synopsis", "attachment", "metadata", "unknown").contains(role))
                throw new IllegalArgumentException("Unknown file role.");
        }
    }

    static String where(Filters f, List<Object> args) {
        var sql = new StringBuilder(" WHERE 1=1");
        if (f.project != null) {
            sql.append(" AND f.alias=?");
            args.add(f.project);
        }
        if (f.branch != null) {
            sql.append(" AND f.branch=?");
            args.add(f.branch);
        } else
            sql.append(" AND f.branch!='trash'");
        if (f.role != null) {
            sql.append(" AND f.role=?");
            args.add(f.role);
        }
        if ("unclassified".equals(f.label))
            sql.append(" AND NOT EXISTS(SELECT 1 FROM label l WHERE l.occurrence=f.occurrence)");
        else if (f.label != null) {
            sql.append(" AND EXISTS(SELECT 1 FROM label l WHERE l.occurrence=f.occurrence AND l.name=?)");
            args.add(f.label);
        }
        return sql.toString();
    }

    private static final String SOURCE =
            "f.alias AS project,f.occurrence,f.revision,f.title,f.location,f.path,f.branch,f.role,f.status";
    private static void cite(Map<String, Object> hit, String selector) {
        hit.put("trail", JSON.fromJson((String) hit.remove("location"), Importer.Trail.class));
        hit.put("reference", hit.get("revision") + ":" + selector);
        hit.put("bodyAvailable", "extracted".equals(hit.get("status")));
    }

    Object search(String phrase, Filters f) throws Exception {
        if (phrase != null && (phrase.isBlank() || phrase.codePoints().anyMatch(c -> c >= 0xfdd0 && c <= 0xfdd2)))
            throw new IllegalArgumentException(
                    "Supply a nonblank literal phrase without reserved table boundaries.");
        if (f.project != null && db.scalar("SELECT id FROM project WHERE alias=?", f.project) == null)
            throw new IllegalArgumentException("Unknown project alias.");
        var args = new ArrayList<Object>();
        String where = where(f, args);
        String folded = Importer.fold(phrase);
        var titleArgs = new ArrayList<>(args);
        if (phrase != null) titleArgs.add(folded);
        var titles = db.rows("SELECT " + SOURCE + " FROM current_file f" + where
                        + (phrase == null ? "" : " AND instr(f.folded_title,?)>0") + " ORDER BY f.alias,f.path",
                titleArgs.toArray());
        for (var hit : titles) cite(hit, "title");
        eachBinderTitle(phrase, f, titles::add);
        var groups = new LinkedHashMap<String, List<Map<String, Object>>>();
        if (phrase != null) {
            args.add(folded);
            var hits = db.rows("SELECT " + SOURCE
                            + (",q.n AS paragraph,q.raw FROM current_file f JOIN paragraph q ON "
                                    + "q.payload=f.payload")
                            + where
                            + (" AND f.status='extracted' AND q.nonblank=1 AND instr(q.folded,?)>0 ORDER BY "
                                    + "f.alias,f.path,q.n"),
                    args.toArray());
            for (var hit : hits) {
                String raw = (String) hit.remove("raw");
                cite(hit, "p" + hit.get("paragraph"));
                if (raw.contains("\ufdd0\ufdd0")) {
                    var cells = tomoe.TableAddress.matches(raw, folded, Importer::fold);
                    if (!cells.isEmpty()) hit.put("tableCells", cells);
                }
                groups.computeIfAbsent(raw, k -> new ArrayList<>()).add(hit);
            }
        }
        return fields("universe", db.scalar("SELECT universe FROM archive"), "coverage", coverage(f.project),
                "titles", titles, "passageGroups",
                groups.values().stream().map(h -> fields("count", h.size(), "sources", h)).toList());
    }

    void eachBinderTitle(String phrase, Filters f, java.util.function.Consumer<Map<String, Object>> hit)
            throws Exception {
        String folded = Importer.fold(phrase);
        // Items without files still have searchable binder metadata and immutable snapshot references.
        if (f.role == null && (f.label == null || f.label.equals("unclassified"))) {
            for (var b : binders(f.project)) {
                var inv = JSON.fromJson(str(b, "inventory"), Inventory.class);
                var trails = Importer.trails(inv);
                for (var item : inv.items()) {
                    var trail = trails.get(item.key());
                    if (!item.files().isEmpty()
                            || (f.branch == null ? trail.branch().equals("trash")
                                                 : !f.branch.equals(trail.branch())))
                        continue;
                    if (phrase == null || Importer.fold(item.title()).contains(folded))
                        hit.accept(fields("project", b.get("alias"), "title", item.title(), "branch",
                                trail.branch(), "trail", trail, "reference", b.get("id") + ":i" + item.key(),
                                "status", "binder-only", "bodyAvailable", false));
                }
            }
        }
    }

    Map<String, Object> coverageCounts(String project) throws Exception {
        int gaps = db.number("SELECT count(*) FROM current_file WHERE status IN "
                             + "('failed','unsupported','ambiguous') AND (? IS NULL OR alias=?)",
                project, project);
        int warnings = db.number("""
                SELECT coalesce(sum(json_array_length(b.inventory,'$.issues')),0)
                FROM project p JOIN binder b ON b.id=p.binder WHERE (? IS NULL OR p.alias=?)
                """, project, project);
        return fields(
                "affectedFiles", gaps, "inventoryWarnings", warnings, "complete", gaps == 0 && warnings == 0);
    }

    private static final Pattern PASSAGE =
            Pattern.compile("(r-[a-f0-9-]+):(title|p([1-9][0-9]*)(?:-([1-9][0-9]*))?)");
    private static final Pattern ITEM = Pattern.compile("(b-[a-f0-9-]+):i([1-9][0-9]*)");

    Object show(String reference) throws Exception {
        if (reference.matches("[rb]-[0-9a-f]{12}:.*")) {
            int colon = reference.indexOf(':');
            String table = reference.startsWith("r-") ? "revision" : "binder";
            var ids = db.rows("SELECT id FROM " + table + " WHERE replace(substr(id,3),'-','') LIKE ? LIMIT 2",
                    reference.substring(2, colon) + "%");
            if (ids.size() != 1) throw new IllegalArgumentException("Short reference is absent or ambiguous.");
            reference = ids.getFirst().get("id") + reference.substring(colon);
        }
        var item = ITEM.matcher(reference);
        if (item.matches()) {
            var rows = db.rows("SELECT alias,p.binder,b.id,inventory FROM binder b JOIN project p ON "
                            + "p.id=b.project WHERE b.id=?",
                    item.group(1));
            if (rows.isEmpty()) throw new IllegalArgumentException("Unknown binder citation.");
            var b = rows.getFirst();
            var trail = Importer.trails(JSON.fromJson(str(b, "inventory"), Inventory.class))
                                .get(Integer.parseInt(item.group(2)));
            if (trail == null) throw new IllegalArgumentException("Unknown binder item.");
            return fields("reference", reference, "project", b.get("alias"), "current",
                    b.get("binder").equals(b.get("id")), "trail", trail, "bodyAvailable", false);
        }
        if (reference.startsWith("o-")) {
            Object revision = db.scalar("SELECT head FROM occurrence WHERE id=?", reference);
            if (revision == null) throw new IllegalArgumentException("Unknown occurrence.");
            reference = revision + ":title";
        }
        var m = PASSAGE.matcher(reference);
        if (!m.matches())
            throw new IllegalArgumentException("Expected a revision and paragraph reference from search.");
        var rows = db.rows("""
                SELECT p.alias AS project,r.occurrence,r.id AS revision,r.title,r.path,r.role,r.branch,r.status,r.location,
                r.payload,o.head,o.present,r.reasons,r.version,r.fingerprint FROM revision r JOIN occurrence o ON o.id=r.occurrence
                JOIN project p ON p.id=o.project WHERE r.id=?
                """, m.group(1));
        if (rows.isEmpty()) throw new IllegalArgumentException("Unknown revision in this archive.");
        var result = rows.getFirst();
        cite(result, m.group(2));
        result.put("reasons", JSON.fromJson(str(result, "reasons"), String[].class));
        result.put("current", result.get("head").equals(m.group(1)) && (int) result.get("present") == 1);
        result.put("history",
                db.rows("SELECT id AS revision,status FROM revision WHERE occurrence=? ORDER BY rowid",
                        result.get("occurrence")));
        result.put("labels", names(str(result, "occurrence")));
        Object payload = result.remove("payload");
        if (payload != null) {
            int first = m.group(3) == null ? 1 : Integer.parseInt(m.group(3));
            int last = m.group(4) == null ? first : Integer.parseInt(m.group(4));
            int max = db.number("SELECT count(*) FROM paragraph WHERE payload=?", payload);
            if (first > last || last > max)
                throw new IllegalArgumentException("Paragraph range outside revision.");
            result.put("first", first);
            result.put("last", last);
            result.put("context",
                    db.rows("SELECT n AS paragraph,raw AS text FROM paragraph WHERE payload=? AND n BETWEEN ? AND "
                                    + "? ORDER BY n",
                            payload, Math.max(1, first - 1), Math.min((long) max, (long) last + 1)));
        } else if (m.group(3) != null)
            throw new IllegalArgumentException("This revision has no extracted passage.");
        return result;
    }

    private List<Object> names(String occurrence) throws Exception {
        return db.rows("SELECT name FROM label WHERE occurrence=? ORDER BY name", occurrence)
                .stream()
                .map(r -> r.get("name"))
                .toList();
    }

    Object label(String occurrence, String operation, String name) throws Exception {
        if (db.scalar("SELECT id FROM occurrence WHERE id=?", occurrence) == null)
            throw new IllegalArgumentException("Unknown occurrence.");
        if (operation != null) {
            if (!LABELS.contains(name)) throw new IllegalArgumentException("Unknown author label.");
            if (operation.equals("--add")) {
                var loc = (String) db.scalar(
                        "SELECT location FROM occurrence o JOIN revision r ON r.id=o.head WHERE o.id=?",
                        occurrence);
                if (JSON.fromJson(loc, Importer.Trail.class).owner() == null)
                    throw new IllegalArgumentException(
                            "Resolve the ambiguous or absent binder owner before adding labels.");
                db.update("INSERT OR IGNORE INTO label VALUES(?,?)", occurrence, name);
            } else if (operation.equals("--remove"))
                db.update("DELETE FROM label WHERE occurrence=? AND name=?", occurrence, name);
            else
                throw new IllegalArgumentException("Use --add or --remove.");
        }
        return fields("occurrence", occurrence, "labels", names(occurrence));
    }

    Object export(Path destination) throws Exception {
        var labels = db.rows("""
                SELECT p.alias AS project,o.id AS occurrence,o.head AS revision,o.present,r.path,r.location,l.name AS label
                FROM label l JOIN occurrence o ON o.id=l.occurrence JOIN revision r ON r.id=o.head JOIN project p ON p.id=o.project
                ORDER BY alias,o.id,l.name
                """);
        for (var l : labels) l.put("location", JSON.fromJson(str(l, "location"), Importer.Trail.class));
        Path file = db.output(destination);
        try {
            Files.writeString(file,
                    JSON.toJson(fields(
                            "archive", db.rows("SELECT universe,uuid FROM archive").getFirst(), "labels", labels))
                            + "\n");
        } catch (IOException e) {
            Files.deleteIfExists(file);
            throw e;
        }
        return fields("exportedLabels", labels.size());
    }
}
