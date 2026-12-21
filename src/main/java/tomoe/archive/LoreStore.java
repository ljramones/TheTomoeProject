package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class LoreStore {
    static final String ELIGIBLE =
            " f.status='extracted' AND f.branch!='trash' AND f.access='readable' AND NOT EXISTS(SELECT 1 FROM "
            + "label l WHERE l.occurrence=f.occurrence AND l.name='authorial-knowledge')";
    static String hash(String s) {
        return tomoe.ArchiveSource.hash(s.getBytes(StandardCharsets.UTF_8));
    }
    static void init(Database db) throws Exception {
        db.execute("CREATE TABLE lore_window(id INTEGER PRIMARY KEY, spec TEXT NOT NULL, split TEXT NOT NULL, "
                + "source_key TEXT NOT NULL, gold TEXT)");
        db.execute("CREATE TABLE lore_run(id INTEGER PRIMARY KEY, window INTEGER NOT NULL REFERENCES lore_window, "
                + "arm TEXT NOT NULL, key TEXT NOT NULL, pass TEXT NOT NULL, status TEXT NOT NULL, metrics "
                + "TEXT NOT NULL)");
        db.execute("CREATE UNIQUE INDEX lore_cached ON lore_run(window,arm,key) WHERE pass='primary' AND status "
                + "IN ('valid','empty','partial')");
        db.execute("CREATE TABLE lore_claim(id INTEGER PRIMARY KEY, run INTEGER NOT NULL REFERENCES lore_run, "
                + "handle TEXT NOT NULL, fact TEXT NOT NULL)");
        db.execute(
                "CREATE TABLE lore_decision(id INTEGER PRIMARY KEY, claim INTEGER NOT NULL REFERENCES lore_claim, "
                + "action TEXT NOT NULL, correction TEXT, created TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        db.execute("CREATE TABLE lore_meta(key TEXT PRIMARY KEY,value TEXT NOT NULL)");
    }
    static boolean current(Database db, Window w) throws Exception {
        if (db.number("SELECT count(*) FROM current_file f WHERE revision=? AND occurrence=? AND alias=? AND "
                            + ELIGIBLE,
                    w.rev(), w.occurrence(), w.project())
                        != 1
                || !labels(db, w.occurrence()).equals(w.labels()))
            return false;
        for (var b : w.blocks()) {
            Object raw = db.scalar(
                    "SELECT q.raw FROM revision r JOIN paragraph q ON q.payload=r.payload WHERE r.id=? AND q.n=?",
                    w.rev(), b.n());
            if (raw == null || !Retrieval.readable(raw.toString()).equals(b.text())
                    || b.focal() != (b.n() >= w.first() && b.n() <= w.last()))
                return false;
        }
        return true;
    }
    static String labels(Database db, String occ) throws Exception {
        return JSON.toJson(db.rows("SELECT name FROM label WHERE occurrence=? ORDER BY name", occ));
    }
    record Choice(String rev, String occ, String project, String strata, int first, int last, int contextFirst,
            int contextLast, String[] lines, String copy) {}
    static void prepare(Database db, TokenCounter tok, JsonArray fixtures) throws Exception {
        if (fixtures == null && db.number("SELECT count(*) FROM project") != 2)
            throw new IllegalArgumentException("Pilot requires two projects");
        init(db);
        var rows = db.rows("SELECT f.revision,f.occurrence,f.alias,f.branch,f.title,p.raw,p.digest FROM "
                + "current_file f JOIN payload p ON p.id=f.payload WHERE " + ELIGIBLE
                + " ORDER BY f.alias,f.path");
        var choices = new ArrayList<Choice>();
        int oversize = 0;
        for (var row : rows) {
            String raw = str(row, "raw"), rev = str(row, "revision"), occ = str(row, "occurrence"),
                   project = str(row, "alias"), branch = str(row, "branch");
            var lines = Retrieval.BREAK.split(raw, -1);
            if (fixtures != null) {
                int idx = Integer.parseInt(str(row, "title").substring(1)) - 1;
                var c = fixtures.get(idx).getAsJsonObject();
                if (c.get("secret").getAsBoolean())
                    throw new IllegalStateException("Restriction missing");
                save(db,
                        new Choice(rev, occ, project, "invented", 0, lines.length - 1, 0, lines.length - 1, lines,
                                ""),
                        c, idx + 1);
                continue;
            }
            if (!Set.of("research", "manuscript").contains(branch))
                continue;
            var doc = new Retrieval.Document(null, raw);
            for (int i = 0; i < lines.length;) {
                if (lines[i].isBlank()) {
                    i++;
                    continue;
                }
                int first = i;
                boolean table = doc.tableFirst[i] >= 0;
                if (table) {
                    while (i < lines.length && doc.tableFirst[i] == first) i++;
                } else {
                    int sum = 0;
                    while (i < lines.length && doc.tableFirst[i] < 0 && sum < 1000) {
                        int cost = tok.count(lines[i]);
                        if (i > first && sum + cost > 1450)
                            break;
                        sum += cost;
                        i++;
                    }
                }
                int last = i - 1;
                String focal = Retrieval.readable(doc.span(first, last));
                if (tok.count(focal) > 1500
                        || (table && !raw.substring(doc.starts[first], doc.ends[last]).contains("\ufdd0\ufdd0"))) {
                    oversize++;
                    continue;
                }
                int a = first, b = last;
                if (!table && first > 0 && doc.tableFirst[first - 1] < 0 && lines[first - 1].length() < 400)
                    a--;
                if (!table && i < lines.length && doc.tableFirst[i] < 0 && lines[i].length() < 400)
                    b++;
                choices.add(new Choice(
                        rev, occ, project, table ? "table" : branch, first, last, a, b, lines, hash(focal)));
            }
        }
        if (fixtures == null) {
            Collections.shuffle(choices, new Random(6006));
            var seen = new HashSet<String>();
            var counts = new TreeMap<String, Integer>();
            int n = 0;
            for (var c : choices) {
                int quota = switch (c.strata) {
                    case "manuscript" -> 6;
                    case "research" -> 4;
                    default -> 2;
                };
                String key = c.project + "/" + c.strata;
                if (counts.getOrDefault(key, 0) >= quota || !seen.add(c.copy))
                    continue;
                counts.merge(key, 1, Integer::sum);
                save(db, c, null, ++n);
            }
            db.update("INSERT INTO lore_meta VALUES('sampling',?)",
                    JSON.toJson(fields("seed", 6006, "eligibleWindows", choices.size(), "excludedOversizeOrFlat",
                            oversize, "sample", counts, "population",
                            choices.stream().collect(java.util.stream.Collectors.groupingBy(
                                    Choice::strata, java.util.stream.Collectors.counting())))));
        }
    }
    static void save(Database db, Choice c, JsonObject fixture, int index) throws Exception {
        var blocks = new ArrayList<Block>();
        for (int i = c.contextFirst; i <= c.contextLast; i++)
            blocks.add(new Block("P" + (i - c.contextFirst + 1), i + 1, Retrieval.readable(c.lines[i]),
                    i >= c.first && i <= c.last));
        var hints = new ArrayList<String>();
        if (fixture != null)
            fixture.getAsJsonArray("contexts").forEach(e -> hints.add(e.getAsString()));
        var w = new Window(
                c.rev, c.occ, c.project, c.strata, c.first + 1, c.last + 1, blocks, labels(db, c.occ), hints);
        db.update("INSERT INTO lore_window VALUES(?,?,?,?,?)", index, JSON.toJson(w),
                fixture == null ? "pilot" : fixture.get("split").getAsString(), hash(JSON.toJson(w)),
                fixture == null ? null : fixture.get("gold").toString());
    }
    static String handle(Window w, String name) {
        return "h-" + hash(w.occurrence() + "\n" + name).substring(0, 24);
    }
    static void persist(Database db, int id, Window w, String arm, String key, String pass, String status,
            Object metrics, List<Fact> facts) throws Exception {
        db.transaction(true, () -> {
            insertRun(db, id, w, arm, key, pass, status, metrics, facts);
            return null;
        });
    }

    // Caller owns the write transaction, including the window and any review decision.
    static void insertRun(Database db, int id, Window w, String arm, String key, String pass, String status,
            Object metrics, List<Fact> facts) throws Exception {
        if (!current(db, w))
            throw new IllegalStateException("Stale window");
        db.update("INSERT INTO lore_run(window,arm,key,pass,status,metrics) VALUES(?,?,?,?,?,?)", id, arm, key,
                pass, status, JSON.toJson(metrics));
        int run = db.number("SELECT last_insert_rowid()");
        for (var f : facts)
            db.update("INSERT INTO lore_claim(run,handle,fact) VALUES(?,?,?)", run, handle(w, f.subject()),
                    JSON.toJson(f));
    }
}
