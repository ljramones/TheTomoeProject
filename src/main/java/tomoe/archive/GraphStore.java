package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/**
 * Reads immutable archive evidence. Author entries use the same validator, fact table and review history as 006.
 */
final class GraphStore {
    static final Set<String> MENTIONS = Set.of("person", "group", "place", "object", "event");
    static final Pattern REF = Pattern.compile("(r-[a-f0-9-]+):p([1-9][0-9]*)");
    static String norm(String text) {
        return Importer.fold(Normalizer.normalize(text, Normalizer.Form.NFC));
    }
    static String need(JsonObject q, String key) {
        if (!q.has(key) || !q.get(key).isJsonPrimitive() || !q.getAsJsonPrimitive(key).isString()
                || q.get(key).getAsString().isBlank())
            throw new IllegalArgumentException("Missing text field " + key);
        return q.get(key).getAsString();
    }
    static void init(Database db) throws Exception {
        if (db.number("select count(*) from sqlite_master where type='table' and name='lore_window'") == 0)
            LoreStore.init(db);
        db.execute("create table if not exists graph_expectation(window integer primary key references "
                + "lore_window, source_key text not null, expected text not null)");
        db.execute("create table if not exists graph_decision(id integer primary key, action text not null, a "
                + "text not null,b text not null, ref text not null, detail text not null, arm text not null)");
    }
    static Object blindWindow(Database db, JsonObject q, boolean lock) throws Exception {
        int id = q.get("window").getAsBigDecimal().intValueExact();
        var rows = db.rows("select * from lore_window where id=? and split='pilot'", id);
        if (rows.isEmpty())
            throw new IllegalArgumentException("Pilot window unavailable");
        var row = rows.getFirst();
        var w = JSON.fromJson(str(row, "spec"), Window.class);
        if (!LoreStore.current(db, w))
            throw new IllegalArgumentException("Pilot window is stale");
        if (!lock)
            return fields("window", id, "source", w.blocks());
        String expected = need(q, "expected");
        if (db.update("insert into graph_expectation values(?,?,?) on conflict(window) do nothing", id,
                    str(row, "source_key"), expected)
                == 0)
            throw new IllegalArgumentException("Expectations already locked");
        return fields("locked", true);
    }
    static String claimPrefix(Database db) throws Exception {
        return "c-" + db.scalar("select uuid from archive") + "-";
    }
    static Set<String> grants(Database db, String arm) throws Exception {
        var refs = new TreeSet<String>();
        for (var row : db.rows("select d.ref from graph_decision d where d.action='permit' and d.arm=? and not "
                             + "exists(select 1 from graph_decision u where u.action='undo' and "
                             + "json_extract(u.detail,'$.target')=d.id)",
                     arm)) {
            String ref = str(row, "ref");
            var m = REF.matcher(ref);
            if (m.matches() && visible(db, ref, Set.of(m.group(1))))
                refs.add(m.group(1));
        }
        return refs;
    }
    static Window window(Database db, String ref) throws Exception {
        Matcher m = REF.matcher(ref);
        if (!m.matches())
            throw new IllegalArgumentException("A paragraph citation is required");
        var rows = db.rows("select f.*,p.raw from current_file f join paragraph p on p.payload=f.payload where "
                        + "revision=? and p.n=? and " + LoreStore.ELIGIBLE,
                m.group(1), m.group(2));
        if (rows.size() != 1)
            throw new IllegalArgumentException("Source is absent, stale or restricted");
        var r = rows.getFirst();
        int n = Integer.parseInt(m.group(2));
        String raw = str(r, "raw"), text = Retrieval.readable(raw);
        return new Window(m.group(1), str(r, "occurrence"), str(r, "alias"),
                raw.contains("\ufdd0\ufdd0") ? "table" : "author", n, n, List.of(new Block("P1", n, text, true)),
                LoreStore.labels(db, str(r, "occurrence")), List.of());
    }
    static Map<String, Object> register(Database db, JsonObject q, boolean anchor) throws Exception {
        var w = window(db, need(q, "ref"));
        JsonObject body;
        if (anchor) {
            String name = need(q, "text"), kind = need(q, "kind");
            if (!MENTIONS.contains(kind))
                throw new IllegalArgumentException("Choose a mention type");
            var proof = new JsonObject();
            proof.addProperty("id", "P1");
            proof.addProperty("quote", name);
            if (q.has("offset"))
                proof.add("offset", q.get("offset"));
            else if (q.has("cell")) {
                String cell = need(q, "cell");
                var hits = new ArrayList<Integer>();
                var text = w.blocks().getFirst().text();
                for (int at = text.indexOf(name); at >= 0; at = text.indexOf(name, at + 1))
                    if (cellAddresses(w, new Proof("P1", name, at)).equals(List.of(cell)))
                        hits.add(at);
                if (hits.size() != 1)
                    throw new IllegalArgumentException("Choose the exact character offset inside the cell");
                proof.addProperty("offset", hits.getFirst());
            }
            body = JSON.toJsonTree(fields("kind", kind, "subject", name, "value", "", "qualifiers", Map.of(),
                                           "evidence", List.of(proof)))
                           .getAsJsonObject();
        } else
            body = q.getAsJsonObject("fact");
        var f = validateFact(w, body);
        if (q.has("cell") && !cellAddresses(w, f.evidence().getFirst()).contains(need(q, "cell")))
            throw new IllegalArgumentException("Cell does not contain the cited span");
        String key = LoreStore.hash(JSON.toJson(w) + JSON.toJson(f));
        Object cid = db.scalar(
                "select c.id from lore_claim c join lore_run r on r.id=c.run where r.arm='author' and r.key=?",
                key);
        if (cid == null) {
            int wid = db.number("select coalesce(max(id),0)+1 from lore_window");
            db.update("insert into lore_window values(?,?,'author',?,null)", wid, JSON.toJson(w), key);
            LoreStore.insertRun(db, wid, w, "author", key, "primary", "valid",
                    fields("calls", List.of(), "rejected", 0), List.of(f));
            cid = db.scalar("select last_insert_rowid()");
            db.update("insert into lore_decision(claim,action) values(?,'accept')", cid);
        }
        return fields("claim", claimPrefix(db) + cid, "sourceClaim", cid, "mention",
                LoreViews.mentionHandle(w, f, f.subject()), "ref", q.get("ref"), "context",
                w.blocks().getFirst().text(), "origin", "author-entered", "review",
                db.scalar("select action from lore_decision where claim=? order by id desc limit 1", cid));
    }
    static boolean visible(Database db, String ref, Set<String> scope) throws Exception {
        Matcher m = REF.matcher(ref);
        if (!m.matches() || scope != null && !scope.contains(m.group(1)))
            return false;
        String allowed = scope == null
                ? "f.status='extracted' and f.access='readable' and f.branch!='trash'"
                : LoreStore.ELIGIBLE + " and not exists(select 1 from lore_meta where key='reveal:'||f.revision)";
        return db.number("select count(*) from current_file f join paragraph p on p.payload=f.payload where "
                               + "f.revision=? and p.n=? and " + allowed,
                       m.group(1), m.group(2))
                == 1;
    }
    static Object historical(Database db, String handle, Set<String> scope, String arm) throws Exception {
        if (scope != null)
            throw new IllegalArgumentException("Mention unavailable in this scope");
        String wanted = handle.replaceFirst("^e-", "m-");
        for (var r : db.rows("select w.spec,c.fact,c.id,d.correction from lore_claim c join lore_run r on "
                             + "r.id=c.run join lore_window w on w.id=r.window left join lore_decision d on "
                             + "d.claim=c.id where r.pass='primary' and r.arm in (?,'author') and "
                             + "(w.split!='pilot' or exists(select 1 from graph_expectation e where "
                             + "e.window=w.id and e.source_key=w.source_key))",
                     arm)) {
            var w = JSON.fromJson(str(r, "spec"), Window.class);
            if (db.number("select count(*) from current_file f where f.occurrence=? and " + LoreStore.ELIGIBLE,
                        w.occurrence())
                    != 1)
                continue;
            for (String column : List.of("fact", "correction")) {
                if (r.get(column) == null)
                    continue;
                var f = JSON.fromJson(str(r, column), Fact.class);
                for (var n : LoreViews.participants(f))
                    if (LoreViews.mentionHandle(w, f, n).equals(wanted))
                        return fields("status", "historical", "mention", wanted, "revision", w.rev(), "surface", n,
                                "claim", r.get("id"), "evidence", f.evidence(), "blocks",
                                w.blocks().stream().map(b -> fields("id", b.id(), "paragraph", b.n())).toList());
            }
        }
        throw new IllegalArgumentException("Mention unavailable");
    }
    static Map<String, Object> page(List<?> rows, JsonObject q) {
        int off = q.has("offset") ? q.get("offset").getAsInt() : 0,
            lim = q.has("limit") ? q.get("limit").getAsInt() : 10;
        if (off < 0 || lim < 1)
            throw new IllegalArgumentException("Invalid page");
        int end = (int) Math.min(rows.size(), (long) off + lim);
        return fields("total", rows.size(), "remaining", Math.max(0, rows.size() - end), "rows",
                rows.subList(Math.min(off, end), end));
    }
    static Map<String, Object> search(Database db, JsonObject q, Set<String> scope) throws Exception {
        String name = need(q, "text");
        var matches = new ArrayList<Object>();
        // Use the archive's folded paragraph search key, then resolve each literal occurrence and its offset.
        var sql = "select f.revision,p.n,p.raw from current_file f join paragraph p on p.payload=f.payload where "
                + LoreStore.ELIGIBLE + " and instr(p.folded,?)>0 order by f.alias,f.path,p.n";
        for (var r : db.rows(sql, Importer.fold(name))) {
            String ref = r.get("revision") + ":p" + r.get("n");
            if (!visible(db, ref, scope))
                continue;
            String text = Retrieval.readable(str(r, "raw"));
            Matcher m = Pattern.compile("(?<![\\p{L}\\p{M}\\p{N}_])" + Pattern.quote(name)
                                               + "(?![\\p{L}\\p{M}\\p{N}_])",
                                       Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)
                                .matcher(text);
            while (m.find())
                matches.add(fields("ref", ref, "offset", m.start(), "text", m.group(), "context", text));
        }
        return page(matches, q);
    }
}
