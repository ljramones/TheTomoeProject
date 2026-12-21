package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

final class FocusStudy {
    static final String ACCESS = LoreStore.ELIGIBLE
            + (" and f.alias='B' and f.branch='manuscript' and f.role='primary' and not exists(select 1 from "
                    + "label l where l.occurrence=f.occurrence and l.name!='manuscript')");
    static JsonArray fixtures() throws IOException {
        try (var src = FocusStudy.class.getResourceAsStream("focus-cases.json")) {
            return JSON.fromJson(new InputStreamReader(src, StandardCharsets.UTF_8), JsonArray.class);
        }
    }
    static void init(Database db) throws Exception {
        db.execute("create table if not exists focus_window(id text primary key, split text not null, spec text "
                + "not null, tasks text not null, probe integer not null)");
        db.execute("create table if not exists focus_run(runid text primary key, w text not null references "
                + "focus_window, model text not null, task text not null, pass text not null, cache text not "
                + "null unique, installation text not null, result text not null)");
        for (var entry : fixtures()) {
            var c = entry.getAsJsonObject();
            String id = c.get("id").getAsString();
            var blocks = new ArrayList<Block>();
            for (var t : c.getAsJsonArray("paragraphs")) {
                int n = blocks.size() + 1;
                blocks.add(new Block("P" + n, n, t.getAsString(), true));
            }
            boolean probe = c.has("probe");
            var w = new Window("invented-" + LoreStore.hash(JSON.toJson(blocks)), id, "fixture", "invented", 1,
                    blocks.size(), blocks, "[]",
                    probe ? List.of("A ferry serves the lake.", "A road serves the town.") : List.of());
            store(db, id, c.get("split").getAsString(), w, c.getAsJsonArray("tasks").toString(), probe);
        }
    }
    static void store(Database db, String id, String split, Window w, String tasks, boolean probe)
            throws Exception {
        db.update("insert into focus_window values(?,?,?,?,?) on conflict(id) do nothing", id, split,
                JSON.toJson(w), tasks, probe ? 1 : 0);
        if (!JSON.toJson(w).equals(db.scalar("select spec from focus_window where id=?", id)))
            throw new IllegalStateException("Trial inputs changed; use a fresh restore");
    }
    static boolean allowed(Database db, Window w) throws Exception {
        if (!w.project().equals("B") || !w.strata().equals("manuscript") || !w.hints().isEmpty()
                || w.first() != w.last() || w.blocks().size() != 1 || !w.blocks().getFirst().id().equals("P1")
                || w.blocks().getFirst().text().length() > 1300)
            return false;
        if (db.number("select count(*) from current_file f where revision=? and " + ACCESS, w.rev()) != 1
                || !LoreStore.current(db, w))
            return false;
        return db.number("select count(*) from sqlite_master where name='lore_meta'") == 0
                || db.number("select count(*) from lore_meta where key=?", "reveal:" + w.rev()) == 0;
    }
    static String eligible(Database db) throws Exception {
        return ACCESS
                + (db.number("select count(*) from sqlite_master where name='lore_meta'") > 0
                                ? " and not exists(select 1 from lore_meta where key='reveal:'||f.revision)"
                                : "");
    }
    record Anchor(String rev, String occurrence, int paragraph, int offset, String wording) {}
    // A literal must occur exactly once across the eligible Book Two manuscript, including long paragraphs.
    static Anchor locate(Database db) throws Exception {
        if (db.number("select count(*) from project where alias='B' and (lower(root) like '%book two%' or "
                    + "lower(root) like '%book 2%' or lower(root) like '%book ii%' or lower(root) like '%book2%')")
                != 1)
            return null;
        var rows = db.rows("select f.revision,f.occurrence,p.n,p.raw from current_file f join paragraph p on "
                + "p.payload=f.payload where " + eligible(db) + " order by f.revision,p.n");
        for (var regex : List.of("(?i)\\bnot (?:my|your|his|her) (?:mother|father|sister|brother)\\b",
                     "(?i)\\b(?:sheathed|unsheathed) (?:her|his|the) (?:sword|blade|katana)\\b",
                     "(?i)\\b(?:unfolded|sealed|unsealed) (?:her|his|the) (?:letter|scroll|fan)\\b",
                     "(?i)\\b(?:handed|returned) (?:her|him|the) (?:letter|scroll|fan|key)\\b")) {
            var pattern = Pattern.compile(regex);
            var hits = new TreeMap<String, Anchor>();
            var repeated = new HashSet<String>();
            for (var row : rows) {
                var line = Retrieval.readable(str(row, "raw"));
                var m = pattern.matcher(line);
                while (m.find()) {
                    String k = m.group().toLowerCase(Locale.ROOT);
                    if (line.length() > 1300 || hits.containsKey(k))
                        repeated.add(k);
                    else
                        hits.put(k,
                                new Anchor(str(row, "revision"), str(row, "occurrence"), (int) row.get("n"),
                                        m.start(), m.group()));
                }
            }
            hits.keySet().removeAll(repeated);
            if (!hits.isEmpty())
                return hits.firstEntry().getValue();
        }
        return null;
    }
    static int select(Database db) throws Exception {
        var anchor = locate(db);
        if (anchor == null)
            return 0;
        int count = 0;
        for (var p : db.rows("select p.n,p.raw from current_file f join paragraph p on p.payload=f.payload where "
                             + "f.revision=? and " + eligible(db)
                             + " and p.n between ? and ? and length(p.raw) between 1 and 1300 order by p.n",
                     anchor.rev, anchor.paragraph - 1, anchor.paragraph + 1)) {
            String text = Retrieval.readable(str(p, "raw"));
            if (text.isBlank())
                continue;
            int at = (int) p.get("n");
            var w = new Window(anchor.rev, anchor.occurrence, "B", "manuscript", at, at,
                    List.of(new Block("P1", at, text, true)), LoreStore.labels(db, anchor.occurrence), List.of());
            if (!allowed(db, w))
                throw new IllegalArgumentException();
            store(db, "private-" + (++count), "pilot", w, "[\"mentions\",\"speech\",\"state\",\"visible\"]",
                    false);
        }
        if (db.number("select count(*) from focus_window where split='pilot'") != count)
            throw new IllegalStateException();
        return count;
    }
}
