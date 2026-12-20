package tomoe.archive;

import static tomoe.archive.Database.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import tomoe.ArchiveSource;
import tomoe.Inventory;
import tomoe.TextContent;
import tomoe.TableAddress;

final class Importer {
    interface Decoder {
        ArchiveSource.Result decode(Inventory.DataFile file, ArchiveSource.Evidence evidence);
    }
    private final Database db;
    private final String version;
    private final Decoder decoder;

    Importer(Database db) {
        this(db, ArchiveSource.VERSION, (file, evidence) -> evidence.decode().get());
    }
    Importer(Database db, String version, Decoder decoder) {
        this.db = db;
        this.version = version;
        this.decoder = decoder;
    }

    record Publication(boolean published, String coverage, String project, int added, int changed, int reused,
            int missing, int failed, int unresolved, int evaluated, int cached, int revisionsAdded) {}
    record Node(int key, String nativeId, int position, String title, String type) {}
    record Trail(String binder, String branch, List<Node> items, List<Integer> candidates) {
        Node owner() {
            return items.isEmpty() ? null : items.getLast();
        }
        String title() {
            return owner() == null ? null : owner().title();
        }
    }

    static Map<Integer, Trail> trails(Inventory inv) {
        var trails = new LinkedHashMap<Integer, Trail>();
        for (var item : inv.items()) {
            var parent = trails.get(item.parentKey());
            String branch = switch (Objects.toString(item.type(), "")) {
                case "DraftFolder" -> "manuscript";
                case "ResearchFolder" -> "research";
                case "TrashFolder" -> "trash";
                default -> parent == null ? (item.type() == null ? "unknown" : "other") : parent.branch();
            };
            if (parent != null && parent.branch().equals("trash")) branch = "trash";
            var nodes = new ArrayList<Node>();
            if (parent != null) nodes.addAll(parent.items());
            nodes.add(new Node(item.key(), item.nativeId(), item.position(), item.title(), item.type()));
            trails.put(item.key(), new Trail(inv.project().binder(), branch, nodes, List.of(item.key())));
        }
        return trails;
    }

    Publication add(String alias, Path input) throws Exception {
        if (alias.isBlank()) throw new IllegalArgumentException("Supply a project alias.");
        return db.transaction(true, () -> {
            if (db.scalar("SELECT id FROM project WHERE alias=?", alias) != null)
                throw new IllegalArgumentException("Project alias already registered.");
            try (var source = ArchiveSource.open(input)) {
                if (db.path.startsWith(source.root()))
                    throw new IllegalArgumentException("Archive inside a source.");
                for (var p : db.rows("SELECT root FROM project")) {
                    Path existing = Path.of(str(p, "root"));
                    if (Files.exists(existing) && Files.isSameFile(existing, source.root()))
                        throw new IllegalArgumentException("Source already registered.");
                }
                db.update("INSERT INTO project(alias,root,source) VALUES(?,?,?)", alias, source.root().toString(),
                        input.toRealPath().toString());
                return publish(alias, db.number("SELECT last_insert_rowid()"), source);
            }
        });
    }

    Publication refresh(String alias) throws Exception {
        return db.transaction(true, () -> {
            var rows = db.rows("SELECT id,source,root FROM project WHERE alias=?", alias);
            if (rows.isEmpty()) throw new IllegalArgumentException("Unknown project alias.");
            var project = rows.getFirst();
            try (var source = ArchiveSource.open(Path.of(str(project, "source")))) {
                if (!source.root().equals(Path.of(str(project, "root"))))
                    throw new IllegalArgumentException("Source location changed.");
                return publish(alias, (int) project.get("id"), source);
            }
        });
    }

    private Publication publish(String alias, int project, ArchiveSource source) throws Exception {
        Inventory inv = source.inventory();
        String inventory = JSON.toJson(inv);
        if (!inventory.equals(db.scalar(
                    "SELECT inventory FROM binder JOIN project p ON p.binder=binder.id WHERE p.id=?", project))) {
            String binder = id("b");
            db.update("INSERT INTO binder VALUES(?,?,?)", binder, project, inventory);
            db.update("UPDATE project SET binder=? WHERE id=?", binder, project);
        }
        Object snapshot = db.scalar("SELECT binder FROM project WHERE id=?", project);
        var trails = trails(inv);
        var previous = new HashMap<String, Map<String, Object>>();
        for (var row : db.rows("""
                SELECT o.identity,o.present,r.* FROM occurrence o JOIN revision r ON r.id=o.head WHERE o.project=?
                """, project)) previous.put(str(row, "identity"), row);
        int added = 0, changed = 0, reused = 0, missing = 0, failed = 0, unresolved = 0, evaluated = 0, cached = 0,
            revisions = 0;
        for (var file : inv.files()) {
            var owners = file.candidateItemKeys();
            Trail trail = owners.size() == 1 ? trails.get(owners.getFirst())
                                             : new Trail(inv.project().binder(), "unknown", List.of(), owners);
            // The actual inventoried path includes the native owner directory and the file within it.
            // Isolate ambiguous/unassociated files so they cannot inherit a unique owner's labels.
            String identity = JSON.toJson(Arrays.asList(trail.owner() == null ? "unassigned" : "owned",
                    trail.owner() == null ? null : trail.owner().nativeId(), file.path()));
            var old = previous.remove(identity);
            boolean wasPresent = old != null && (int) old.get("present") == 1;
            String occurrence = old == null ? id("o") : str(old, "occurrence");
            if (old == null)
                db.update("INSERT INTO occurrence(id,project,identity) VALUES(?,?,?)", occurrence, project,
                        identity);
            var evidence = source.observe(file);
            // A 004 success follows the unchanged reader. Only earlier RTF gaps can enter the new fallback.
            String rules = version;
            if (old != null && ArchiveSource.VERSION.equals(version) && ArchiveSource.LEGACY.equals(old.get("version"))
                    && evidence.fingerprint() != null && evidence.fingerprint().equals(old.get("fingerprint"))
                    && file.role().equals(old.get("role")) && file.access().equals(old.get("access"))
                    && !("rtf".equals(file.format()) && gap(str(old, "status")))) rules = ArchiveSource.LEGACY;
            boolean reuse = old != null && evidence.fingerprint() != null
                    && evidence.fingerprint().equals(old.get("fingerprint")) && rules.equals(old.get("version"))
                    && file.role().equals(old.get("role")) && file.access().equals(old.get("access"))
                    && (owners.size() > 1) == Objects.equals(old.get("status"), "ambiguous");
            String status;
            String extractionReason;
            Object payload;
            if (reuse) {
                cached++;
                status = str(old, "status");
                extractionReason = str(old, "extraction_reason");
                payload = old.get("payload");
            } else {
                evaluated++;
                var result = decoder.decode(file, evidence);
                status = result.status();
                extractionReason = result.reason();
                payload = result.text() == null ? null : store(result.text());
            }
            var reasons = new LinkedHashSet<String>();
            if (extractionReason != null) reasons.add(extractionReason);
            for (var issue : inv.issues())
                if (file.path().equals(issue.path())) reasons.add(issue.reason());
            String observed = JSON.toJson(reasons), location = JSON.toJson(trail);
            boolean same = old != null && Objects.equals(old.get("fingerprint"), evidence.fingerprint())
                    && rules.equals(old.get("version")) && location.equals(old.get("location"))
                    && file.role().equals(old.get("role")) && file.access().equals(old.get("access"))
                    && status.equals(old.get("status")) && observed.equals(old.get("reasons"))
                    && Objects.equals(payload, old.get("payload"));
            if (!wasPresent)
                added++;
            else if (same)
                reused++;
            else
                changed++;
            if (status.equals("failed")) failed++;
            if (gap(status)) unresolved++;
            if (!wasPresent || !same) {
                String revision = id("r");
                db.update("""
                        INSERT INTO revision(id,occurrence,fingerprint,version,binder,location,path,branch,role,format,access,
                        status,extraction_reason,reasons,title,folded_title,payload) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                        """, revision, occurrence, evidence.fingerprint(), rules, snapshot, location,
                        file.path(), trail.branch(), file.role(), file.format(), file.access(), status,
                        extractionReason, observed, trail.title(), fold(trail.title()), payload);
                db.update("UPDATE occurrence SET head=?,present=1 WHERE id=?", revision, occurrence);
                revisions++;
            }
        }
        for (var row : previous.values())
            if ((int) row.get("present") == 1) {
                db.update("UPDATE occurrence SET present=0 WHERE id=?", row.get("occurrence"));
                missing++;
            }
        boolean gaps = unresolved != 0 || !inv.issues().isEmpty();
        return new Publication(true, gaps ? "partial" : "complete", alias, added, changed, reused, missing, failed,
                unresolved, evaluated, cached, revisions);
    }

    private Object store(TextContent text) throws Exception {
        String digest = ArchiveSource.hash(text.raw().getBytes(StandardCharsets.UTF_8));
        Object old = db.scalar("SELECT id FROM payload WHERE digest=? AND raw=?", digest, text.raw());
        if (old != null) return old;
        db.update("INSERT INTO payload(digest,raw,normalized,words) VALUES(?,?,?,?)", digest, text.raw(),
                text.normalized(), text.words());
        int key = db.number("SELECT last_insert_rowid()");
        try (var insert = db.connection.prepareStatement("INSERT INTO paragraph VALUES(?,?,?,?,?)")) {
            int n = 0;
            for (String raw : text.paragraphs()) {
                insert.setInt(1, key);
                insert.setInt(2, ++n);
                insert.setString(3, raw);
                insert.setString(4, fold(TableAddress.searchable(raw)));
                insert.setBoolean(5, !TextContent.blankBody(TextContent.of(raw).normalized()));
                insert.addBatch();
            }
            insert.executeBatch();
        }
        return key;
    }

    static boolean gap(String status) {
        return Set.of("failed", "unsupported", "ambiguous").contains(status);
    }

    // Simple Unicode case folding preserves cell/row markers and literal punctuation.
    static String fold(String text) {
        if (text == null) return "";
        var result = new StringBuilder(text.length());
        text.codePoints()
                .map(c -> Character.toLowerCase(Character.toUpperCase(c)))
                .forEach(result::appendCodePoint);
        return result.toString();
    }
}
