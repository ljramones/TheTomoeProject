package tomoe.archive;

import static tomoe.archive.Database.*;

import java.sql.*;
import java.util.*;

/** Counts one occurrence per matching title or paragraph position. Only the requested citations are retained. */
final class SearchPage {
    record Page(int limit, int offset, Integer group, boolean summary) {
        Page {
            if (limit < 1 || offset < 0 || (group != null && group < 1))
                throw new IllegalArgumentException(
                        "Limit and group must be positive; offset must be nonnegative.");
        }
        boolean contains(int index) {
            return !summary && index >= offset && (long) index - offset < limit;
        }
    }
    private static final class Group {
        final int index;
        int count;
        final List<Map<String, Object>> sources = new ArrayList<>();
        Group(int index) {
            this.index = index;
        }
    }
    private final Page page;
    private final Map<String, Group> groups = new LinkedHashMap<>();
    private final Set<String> documents = new HashSet<>();
    private int hits;

    SearchPage(Page page) {
        this.page = page;
    }

    private void hit(
            String key, String doc, String project, String title, String branch, String role, String ref) {
        documents.add(doc);
        hits++;
        var group = groups.computeIfAbsent(key, k -> new Group(groups.size() + 1));
        int copy = group.count++;
        boolean wanted = page.group == null ? copy == 0 && page.contains(group.index - 1)
                                            : group.index == page.group && page.contains(copy);
        if (wanted)
            group.sources.add(
                    fields("project", project, "title", title, "branch", branch, "role", role, "reference", ref));
    }

    Object search(Database db, String phrase, Discovery.Filters filters) throws Exception {
        if (phrase != null && (phrase.isBlank() || phrase.codePoints().anyMatch(c -> c >= 0xfdd0 && c <= 0xfdd2)))
            throw new IllegalArgumentException("Invalid literal phrase.");
        if (filters.project() != null
                && db.scalar("SELECT id FROM project WHERE alias=?", filters.project()) == null)
            throw new IllegalArgumentException("Unknown project alias.");
        String folded = Importer.fold(phrase);
        scan(db, filters, folded, true);
        var discovery = new Discovery(db);
        discovery.eachBinderTitle(phrase, filters, b -> {
            String ref = str(b, "reference");
            hit("T" + ref, ref, str(b, "project"), str(b, "title"), str(b, "branch"), null, ref);
        });
        if (phrase != null) scan(db, filters, folded, false);
        var shown = new ArrayList<Object>();
        int total = groups.size(), emitted = 0;
        if (page.group != null && page.group > total) throw new IllegalArgumentException("Unknown result group.");
        for (var g : groups.values()) {
            if (Objects.equals(page.group, g.index)) total = g.count;
            if (g.sources.isEmpty()) continue;
            for (var source : g.sources) {
                String ref = str(source, "reference");
                source.put("shortReference", shortReference(db, ref));
            }
            shown.add(fields("group", g.index, "copies", g.count, "sources", g.sources));
            emitted += page.group == null ? 1 : g.sources.size();
        }
        return fields("matchingOccurrences", hits, "distinctDocuments", documents.size(), "groupedHits",
                groups.size(), "coverage", discovery.coverageCounts(filters.project()), "results", shown, "offset",
                page.offset, "remaining", Math.max(0, total - (long) page.offset - emitted), "expandedGroup",
                page.group, "summary", page.summary);
    }

    private static String shortReference(Database db, String ref) throws SQLException {
        int colon = ref.indexOf(':');
        String prefix = ref.substring(2, colon).replace("-", "").substring(0, 12);
        String table = ref.startsWith("r-") ? "revision" : "binder";
        int matches = db.number(
                "SELECT count(*) FROM " + table + " WHERE replace(substr(id,3),'-','') LIKE ?", prefix + "%");
        return matches == 1 ? ref.substring(0, 2) + prefix + ref.substring(colon) : ref;
    }

    private void scan(Database db, Discovery.Filters filters, String folded, boolean title) throws Exception {
        var args = new ArrayList<Object>();
        String where = Discovery.where(filters, args);
        String select = "SELECT f.alias,f.occurrence,f.revision,f.title,f.branch,f.role";
        String sql = title ? select + " FROM current_file f" + where
                           : select + ",q.n,q.raw FROM current_file f JOIN paragraph q ON q.payload=f.payload"
                        + where + " AND f.status='extracted' AND q.nonblank=1";
        if (!folded.isEmpty()) {
            sql += title ? " AND instr(f.folded_title,?)>0" : " AND instr(q.folded,?)>0";
            args.add(folded);
        }
        sql += " ORDER BY f.alias,f.path" + (title ? "" : ",q.n");
        try (var st = db.connection.prepareStatement(sql)) {
            for (int i = 0; i < args.size(); i++) st.setObject(i + 1, args.get(i));
            try (var rs = st.executeQuery()) {
                while (rs.next()) {
                    String ref = rs.getString(3) + (title ? ":title" : ":p" + rs.getInt(7));
                    hit(title ? "T" + ref : "P" + rs.getString(8), rs.getString(2), rs.getString(1),
                            rs.getString(4), rs.getString(5), rs.getString(6), ref);
                }
            }
        }
    }
}
