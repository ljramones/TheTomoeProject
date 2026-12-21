package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.util.*;

final class LoreModel {
    static final int CAP = 1536;
    record Output(
            String status, String content, int prompt, int generated, long loadMs, long elapsed, boolean plain) {}
    static Output call(LocalOllama local, LocalOllama.Model model, LocalOllama.Installation install, String input,
            boolean plain) throws Exception {
        return call(local, model, install, input, plain, PROMPT, schema(), CAP);
    }
    static Output call(LocalOllama local, LocalOllama.Model model, LocalOllama.Installation install, String input,
            boolean plain, String instruction, Object format, int cap) throws Exception {
        long start = System.nanoTime();
        String status = "invalid response";
        int prompt = 0, gen = 0;
        long load = 0;
        if (input.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 21000)
            return new Output("input limit", null, 0, 0, 0, 0, plain);
        try {
            var res = local.call("chat",
                    fields("model", model.tag, "stream", false, "think", false, "keep_alive", "2m", "format",
                            plain ? "json" : format, "options",
                            fields("seed", 17, "temperature", 0, "num_ctx", 8192, "num_predict", cap), "messages",
                            List.of(fields("role", "system", "content",
                                            instruction + (plain ? " JSON schema: " + JSON.toJson(format) : "")),
                                    fields("role", "user", "content", input))));
            prompt = res.get("prompt_eval_count").getAsInt();
            gen = res.get("eval_count").getAsInt();
            load = res.get("load_duration").getAsLong() / 1000000;
            if ("length".equals(LocalOllama.string(res, "done_reason")))
                status = "truncated";
            else if (res.get("done").getAsBoolean() && "stop".equals(LocalOllama.string(res, "done_reason"))
                    && model.tag.equals(LocalOllama.string(res, "model")) && prompt > 0 && prompt + cap < 8192
                    && local.resident(model, install.digest())
                    && !res.getAsJsonObject("message").has("tool_calls")) {
                return new Output("completed", LocalOllama.string(res.getAsJsonObject("message"), "content"),
                        prompt, gen, load, (System.nanoTime() - start) / 1000000, plain);
            }
        } catch (Exception e) {
            status = LocalOllama.reason(e);
        }
        return new Output(status, null, prompt, gen, load, (System.nanoTime() - start) / 1000000, plain);
    }
    static Object run(Database db, String split, String arm, String pass) throws Exception {
        if (!Set.of("dev", "held", "pilot").contains(split)
                || !Set.of("primary", "probe", "repeat", "shuffle").contains(pass)
                || split.equals("pilot") && !pass.equals("primary"))
            throw new IllegalArgumentException();
        LocalOllama.Model m = arm.equals("java") ? null : LocalOllama.Model.valueOf(arm);
        if (split.equals("pilot") && db.number("SELECT count(*) FROM lore_window WHERE split='pilot'") > 24)
            throw new IllegalArgumentException("Pilot exceeds its authorized sample");
        int cached = 0, executed = 0;
        var tally = new TreeMap<String, Integer>();
        var lockPath = db.path.resolveSibling(db.path.getFileName() + ".lore.lock");
        try (var channel = java.nio.channels.FileChannel.open(lockPath, java.nio.file.StandardOpenOption.CREATE,
                     java.nio.file.StandardOpenOption.WRITE, java.nio.file.LinkOption.NOFOLLOW_LINKS);
                var lock = channel.tryLock(); var local = m == null ? null : new LocalOllama()) {
            if (lock == null)
                throw new IllegalStateException("Trial already running");
            var install = m == null ? null : local.verify(m);
            boolean called = false;
            Object format = m == null ? null
                                      : local.call("show", fields("model", m.tag))
                                                .getAsJsonObject("details")
                                                .get("format")
                                                .getAsString();
            try {
                for (var row : db.rows("SELECT * FROM lore_window WHERE split=? ORDER BY id", split)) {
                    Window w = JSON.fromJson(str(row, "spec"), Window.class);
                    if (!LoreStore.current(db, w))
                        continue;
                    if (pass.equals("probe") && (executed + cached) >= 2)
                        break;
                    if (Set.of("repeat", "shuffle").contains(pass) && w.hints().isEmpty())
                        continue;
                    String input = input(w, pass.equals("shuffle")),
                           key = LoreStore.hash(str(row, "source_key") + input + PROMPT + JSON.toJson(schema())
                                   + CAP + (m == null ? "pattern-v2-all-positions" : install.digest() + install.version())
                                   + "ctx8192-seed17-temp0-thinkoff-v1");
                    int id = (int) row.get("id");
                    if (m == null && pass.equals("primary")) {
                        // Old Java runs also recorded the generator prompt version. Verify their output directly.
                        var prior = db.scalar(
                                "SELECT max(id) FROM lore_run WHERE arm='java' AND window=? AND pass='primary'",
                                id);
                        if (prior != null
                                && baseline(w).facts().equals(
                                        db.rows("SELECT fact FROM lore_claim WHERE run=? ORDER BY id", prior)
                                                .stream()
                                                .map(c -> JSON.fromJson(str(c, "fact"), Fact.class))
                                                .toList())) {
                            cached++;
                            continue;
                        }
                    }
                    if (pass.equals("primary")
                            && db.number("SELECT count(*) FROM lore_run WHERE window=? AND arm=? AND key=? AND "
                                               + "pass='primary' AND (status IN "
                                               + "('valid','partial','empty','unsupported') OR ?='pilot')",
                                       id, arm, key, split)
                                    > 0) {
                        cached++;
                        continue;
                    }
                    if (split.equals("pilot")
                            && db.number(
                                       "SELECT count(*) FROM lore_run WHERE window=? AND arm=? AND pass='primary'",
                                       id, arm)
                                    > 0)
                        throw new IllegalStateException("Frozen private trial has another configuration");
                    Result result = new Result(List.of(), 0);
                    String status;
                    var calls = new ArrayList<Object>();
                    if (m == null) {
                        result = baseline(w);
                        status = result.facts().isEmpty() ? "empty" : "valid";
                    } else {
                        status = "invalid response";
                        for (int n = 0; n < 2; n++) {
                            called = true;
                            var out = call(local, m, install, input, n == 1);
                            calls.add(fields("nativePrompt", out.prompt, "nativeGenerated", out.generated,
                                    "loadMs", out.loadMs, "elapsedMs", out.elapsed, "plain", out.plain));
                            if (out.content != null) {
                                try {
                                    if (JSON.fromJson(out.content, JsonObject.class).getAsJsonArray("facts").size()
                                            > 5)
                                        throw new IllegalArgumentException();
                                    result = validate(w, out.content);
                                    status = result.rejected() > 0
                                            ? (result.facts().isEmpty() ? "unsupported" : "partial")
                                            : result.facts().isEmpty() ? "empty"
                                                                       : "valid";
                                } catch (RuntimeException ex) {
                                    status = "invalid response";
                                }
                            } else
                                status = out.status.length() < 80
                                                && Set.of("timeout", "input limit", "truncated", "HTTP 400",
                                                              "HTTP 500", "service unavailable")
                                                           .contains(out.status)
                                        ? out.status
                                        : "invalid response";
                            if (Set.of("valid", "empty", "partial", "unsupported", "timeout", "input limit",
                                           "service unavailable")
                                            .contains(status))
                                break;
                        }
                    }
                    LoreStore.persist(db, id, w, arm, key, pass, status,
                            fields("calls", calls, "rejected", result.rejected(), "installation", install,
                                    "format", format, "rejectionReasons", result.rejectionReasons()),
                            result.facts());
                    executed++;
                    tally.merge(status, 1, Integer::sum);
                }
            } finally {
                if (called && !install.resident())
                    local.release(m);
            }
        }
        return fields("executed", executed, "cacheHits", cached, "statuses", tally);
    }
}
