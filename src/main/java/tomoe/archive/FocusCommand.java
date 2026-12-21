package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

public final class FocusCommand {
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length < 3)
                throw new IllegalArgumentException();
            var file = Database.safePath(Path.of(args[1]));
            if (!file.startsWith(Path.of("workfiles/reports").toAbsolutePath()))
                throw new IllegalArgumentException();
            var op = args[2];
            try (var db = Database.open(file, !op.equals("report"))) {
                Object result = switch (op) {
                    case "init", "select" -> {
                        if (args.length != 3)
                            throw new IllegalArgumentException();
                        yield db.transaction(true, () -> {
                            if (op.equals("init")) {
                                FocusStudy.init(db);
                                return fields("ready", true);
                            }
                            return fields("eligibleWindows", FocusStudy.select(db));
                        });
                    }
                    case "run" -> {
                        if (args.length < 5 || !Set.of("dev", "held", "pilot").contains(args[3]))
                            throw new IllegalArgumentException();
                        boolean java = args[4].equals("java");
                        if (java ? args.length != 5 : args.length != 6 || !args[5].equals("--local-inference"))
                            throw new IllegalArgumentException();
                        if (args[4].equals("qwen") && !args[3].equals("dev"))
                            throw new IllegalArgumentException();
                        yield runSplit(db, args[3], args[4]);
                    }
                    case "report" -> FocusReport.write(db, args);
                    default -> throw new IllegalArgumentException();
                };
                out.println(JSON.toJson(result));
                return 0;
            }
        } catch (Exception e) {
            err.println("Extraction investigation unavailable. Check the restored database, operation, offline "
                    + "model installation and output destination. " + LocalOllama.reason(e));
            return 2;
        }
    }
    static String cacheKey(String split, String id, Window w, String input, String model, String task, String pass,
            String instruction, JsonObject schema, LocalOllama.Installation install, int cap) {
        return LoreStore.hash(JSON.toJson(List.of("008a-v1", split, id, w, input,
                split.equals("pilot") ? "authorized manuscript author-only" : "invented", model, task, pass,
                instruction, schema == null ? "" : schema,
                install == null ? "patterns" : List.of(install.digest(), install.version()), cap,
                "ctx8192-temp0-seed17-thinkfalse")));
    }
    static Object runSplit(Database db, String split, String model) throws Exception {
        try (var local = model.equals("java") ? null : new LocalOllama()) {
            return runSplit(db, split, model, local);
        }
    }
    static Object runSplit(Database db, String split, String model, LocalOllama local) throws Exception {
        boolean java = model.equals("java");
        var rows = db.rows("select * from focus_window where split=? order by id", split);
        if (split.equals("pilot") && rows.size() > 8)
            throw new IllegalArgumentException();
        if (split.equals("pilot") && !rows.isEmpty()) {
            var anchor = FocusStudy.locate(db);
            if (anchor == null)
                throw new IllegalArgumentException();
            for (var row : rows) {
                var w = JSON.fromJson(str(row, "spec"), Window.class);
                if (!w.rev().equals(anchor.rev()) || Math.abs((long) w.first() - anchor.paragraph()) > 1
                        || !FocusStudy.allowed(db, w))
                    throw new IllegalArgumentException();
            }
        }
        int executed = 0, hits = 0;
        try (var channel = FileChannel.open(Path.of("workfiles/reports/.focus-trial.lock"),
                     StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
                var lock = channel.tryLock()) {
            if (lock == null)
                throw new IllegalStateException();
            var m = java ? null : LocalOllama.Model.valueOf(model);
            var install = java ? null : local.verify(m);
            if (!java)
                for (var other : local.call("ps", null).getAsJsonArray("models"))
                    if (!other.getAsJsonObject().get("digest").getAsString().equals(install.digest()))
                        throw new IllegalStateException();
            boolean attempted = false;
            try {
                for (var row : rows) {
                    var w = JSON.fromJson(str(row, "spec"), Window.class);
                    boolean privateRun = split.equals("pilot");
                    if (privateRun && !FocusStudy.allowed(db, w))
                        throw new IllegalArgumentException();
                    String id = str(row, "id");
                    var tasks = new ArrayList<String>();
                    if (java) {
                        tasks.add("java");
                        if (!privateRun)
                            tasks.add("dictionary");
                    } else {
                        tasks.add("combined");
                        var relevant = JSON.fromJson(str(row, "tasks"), String[].class);
                        tasks.addAll(List.of(relevant));
                        if (!privateRun && tasks.contains("mentions"))
                            tasks.add("assisted");
                    }
                    for (String task : tasks) {
                        boolean probe = !java && !task.equals("assisted") && (int) row.get("probe") == 1;
                        for (String pass : probe ? List.of("primary", "repeat", "shuffle") : List.of("primary")) {
                            String input = input(w, pass.equals("shuffle"));
                            String instruction = java ? "java-patterns-v2" : FocusEvidence.prompt(task);
                            var schema = java ? null : FocusEvidence.format(task);
                            int cap = 768;
                            if (!java && !split.equals("dev")) {
                                if (db.number("select count(*) from focus_run r join focus_window w on w.id=r.w "
                                                    + "where split='dev' and model=?",
                                            model)
                                        == 0)
                                    throw new IllegalStateException();
                                if (db.number("select count(*) from focus_run r join focus_window w on w.id=r.w "
                                                    + "where split='dev' and model=? and "
                                                    + "json_extract(result,'$.status')='truncated'",
                                            model)
                                        > 0)
                                    cap = 1536;
                            }
                            String key = cacheKey(
                                    split, id, w, input, model, task, pass, instruction, schema, install, cap);
                            if (db.number("select count(*) from focus_run where cache=?", key) > 0) {
                                hits++;
                                continue;
                            }
                            if (privateRun
                                    && db.number("select count(*) from focus_run where w=? and task=? and model=?",
                                               id, task, model)
                                            > 0)
                                throw new IllegalStateException();
                            String runId = Database.id("run");
                            long start = System.nanoTime();
                            String status = "completed";
                            Integer prompt = null, gen = null;
                            FocusEvidence.Ledger ledger = new FocusEvidence.Ledger("unavailable", List.of());
                            if (java) {
                                var patterns = patterns(
                                        w, task.equals("dictionary") ? FocusEvidence.DICTIONARY : List.of());
                                ledger = FocusEvidence.parse(
                                        w, JSON.toJson(fields("facts", patterns)), !privateRun, task);
                            } else {
                                if (privateRun && !FocusStudy.allowed(db, w))
                                    throw new IllegalStateException();
                                // Reserve before dispatch. A process loss must not silently repeat a private call.
                                var pending = fields("status", "dispatch unknown", "stage", "unavailable",
                                        "prompt", null, "generated", null, "elapsedMs", 0, "cap", cap, "calls", 0,
                                        "attempt", 1, "emitted", null, "candidates", List.of());
                                db.update("insert into focus_run values(?,?,?,?,?,?,?,?)", runId, id, model, task,
                                        pass, key, JSON.toJson(install), JSON.toJson(pending));
                                attempted = true;
                                var res =
                                        LoreModel.call(local, m, install, input, false, instruction, schema, cap);
                                status = res.status();
                                prompt = res.prompt() > 0 ? res.prompt() : null;
                                gen = res.generated() > 0 ? res.generated() : null;
                                if (res.content() != null)
                                    ledger = FocusEvidence.parse(w, res.content(), !privateRun, task);
                            }
                            var data = fields("status", status, "stage", ledger.status(), "prompt", prompt,
                                    "generated", gen, "elapsedMs", (System.nanoTime() - start) / 1000000, "cap",
                                    java ? null : cap, "calls", java ? 0 : 1, "attempt", 1, "candidates",
                                    ledger.candidates(), "emitted",
                                    ledger.status().equals("parsed") ? ledger.candidates().size() : null);
                            db.transaction(true, () -> {
                                if (privateRun && !FocusStudy.allowed(db, w))
                                    throw new IllegalStateException();
                                if (java)
                                    db.update("insert into focus_run values(?,?,?,?,?,?,?,?)", runId, id, model,
                                            task, pass, key, JSON.toJson(install), JSON.toJson(data));
                                else
                                    db.update("update focus_run set result=? where runid=?", JSON.toJson(data),
                                            runId);
                                return null;
                            });
                            executed++;
                        }
                    }
                }
            } finally {
                if (attempted && !install.resident())
                    local.release(m);
            }
        }
        return fields("executed", executed, "cacheHits", hits);
    }
}
