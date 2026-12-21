package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.util.*;

final class LoreMetrics {
    static class Counts {
        int windows, failed, empty, partial, proposals, rejected, repairs, calls;
        long nativePrompt, nativeGenerated, wallMs, firstLoadMs, firstElapsedMs;
        final List<Long> subsequentMs = new ArrayList<>();
        final Map<String, Integer> outcomes = new TreeMap<>();
        void add(Map<String, Object> row, int accepted, boolean first) {
            String status = str(row, "status");
            windows++;
            outcomes.merge(status, 1, Integer::sum);
            if (status.equals("empty"))
                empty++;
            else if (status.equals("partial"))
                partial++;
            else if (!status.equals("valid"))
                failed++;
            proposals += accepted;
            var m = JsonParser.parseString(str(row, "metrics")).getAsJsonObject();
            rejected += m.get("rejected").getAsInt();
            var attempts = m.getAsJsonArray("calls");
            repairs += Math.max(0, attempts.size() - 1);
            long elapsed = 0;
            for (var a : attempts) {
                var x = a.getAsJsonObject();
                calls++;
                nativePrompt += x.get("nativePrompt").getAsLong();
                nativeGenerated += x.get("nativeGenerated").getAsLong();
                if (first && firstLoadMs == 0)
                    firstLoadMs = x.get("loadMs").getAsLong();
                elapsed += x.get("elapsedMs").getAsLong();
            }
            wallMs += elapsed;
            if (first)
                firstElapsedMs = elapsed;
            if (!first && !attempts.isEmpty())
                subsequentMs.add(elapsed);
        }
        Object summary() {
            Collections.sort(subsequentMs);
            return fields("windows", windows, "status", outcomes, "proposals", proposals, "rejected", rejected,
                    "calls", calls, "repairs", repairs, "nativePrompt", nativePrompt, "nativeGenerated",
                    nativeGenerated, "wallMs", wallMs, "firstLoadMs", firstLoadMs, "firstElapsedMs",
                    firstElapsedMs, "medianSubsequentMs",
                    subsequentMs.isEmpty() ? null : subsequentMs.get(subsequentMs.size() / 2));
        }
    }
    static Object stats(Database db) throws Exception {
        var meaningByWindow = new TreeMap<Integer, Map<String, Set<String>>>();
        var by = new TreeMap<String, Counts>();
        var strata = new TreeMap<String, Counts>();
        for (var row : db.rows("SELECT r.*,w.spec,w.split FROM lore_run r JOIN lore_window w ON w.id=r.window "
                     + "ORDER BY r.id")) {
            Window w = JSON.fromJson(str(row, "spec"), Window.class);
            if (!LoreStore.current(db, w))
                continue;
            var valid = db.rows("SELECT fact FROM lore_claim WHERE run=?", row.get("id"));
            for (var r : valid) validateFact(w, JsonParser.parseString(str(r, "fact")).getAsJsonObject());
            if ("pilot".equals(row.get("split")) && "primary".equals(row.get("pass"))) {
                var meanings = new HashSet<String>();
                for (var r : valid) {
                    var obj = JsonParser.parseString(str(r, "fact")).getAsJsonObject();
                    obj.remove("evidence");
                    meanings.add(JSON.toJson(obj));
                }
                meaningByWindow.computeIfAbsent(((Number) row.get("window")).intValue(), i -> new TreeMap<>())
                        .put(str(row, "arm"), meanings);
            }
            String key = row.get("arm") + "." + row.get("split") + "." + row.get("pass");
            Counts c = by.computeIfAbsent(key, k -> new Counts());
            boolean first = c.windows == 0;
            c.add(row, valid.size(), first);
            if ("pilot".equals(row.get("split")))
                strata.computeIfAbsent(row.get("arm") + "." + w.strata(), k -> new Counts())
                        .add(row, valid.size(), first);
        }
        var runs = new TreeMap<String, Object>();
        by.forEach((k, v) -> runs.put(k, v.summary()));
        var times = new TreeMap<String, Object>();
        strata.forEach((k, v) -> times.put(k, v.summary()));
        var pairs = new TreeMap<String, int[]>();
        for (var arms : meaningByWindow.values())
            for (var a : arms.entrySet())
                for (var b : arms.entrySet()) {
                    if (a.getKey().compareTo(b.getKey()) >= 0)
                        continue;
                    var n = pairs.computeIfAbsent(a.getKey() + "/" + b.getKey(), k -> new int[3]);
                    n[0]++;
                    if (!a.getValue().equals(b.getValue()))
                        n[1]++;
                    n[2] += (int) a.getValue().stream().filter(b.getValue()::contains).count();
                }
        return fields("pairWindowsDifferentSharedFacts", pairs, "runs", runs, "bySource", times, "sampling",
                db.scalar("SELECT value FROM lore_meta WHERE key='sampling'"));
    }
}
