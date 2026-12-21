package tomoe.archive;

import static tomoe.archive.Database.*;
import java.io.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

public final class EditorialCommand {
    static final int CONTEXT = 32768, CAP = 900;
    static final String MODEL = "qwen2.5:32b",
                        DIGEST = "9f13ba1299afea09d9a956fc6a85becc99115a6d596fae201a5487a03bdc4368";
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            var opts = new HashMap<String, String>();
            for (int i = 3; i < args.length; i++) {
                String key = args[i];
                if (!key.startsWith("--") || opts.containsKey(key.substring(2)))
                    throw new IllegalArgumentException();
                opts.put(key.substring(2), key.equals("--local-inference") ? "true" : args[++i]);
            }
            try (var db = Database.open(Path.of(args[2]), false)) {
                Object result = db.transaction(false, () -> execute(db, args[1], opts));
                out.println(JSON.toJson(result));
            }
            return 0;
        } catch (Exception e) {
            err.println("Editorial request unavailable. Check the author scope, matching request identity, "
                    + "unchanged source, tokenizer and fresh output directory.");
            return 2;
        }
    }
    static Path path(Map<String, String> opts, String name) {
        return Path.of(Objects.requireNonNull(opts.get(name)));
    }
    static Object execute(Database db, String op, Map<String, String> opts) throws Exception {
        Path out = ContinuityOutput.privatePath(path(opts, "out"));
        if (Files.exists(out))
            throw new FileAlreadyExistsException("Fresh output required");
        Files.createDirectories(out.getParent());
        if (op.equals("export")) {
            ContinuityCommand.options(opts, "request references tokenizer out constraints");
            if (opts.containsKey("constraints") && !"registered".equals(opts.get("constraints")))
                throw new IllegalArgumentException();
            try (var tokens = BurrCounter.open(path(opts, "tokenizer"))) {
                var m = EditorialPacket.export(db, path(opts, "request"), out,
                        opts.getOrDefault("references", "none"), tokens, opts.containsKey("constraints"));
                return fields("draftParagraphs", m.draft().size(), "referenceParagraphs", m.references().size(),
                        "requests", m.packets().size());
            }
        }
        Path bundle = path(opts, "bundle");
        var m = EditorialPacket.verify(db, bundle);
        if (op.equals("render"))
            return EditorialReport.render(db, m, bundle, out, opts);
        String arm = Objects.requireNonNull(opts.get("arm"));
        var packet = Objects.requireNonNull(m.packets().get(arm));
        if (op.equals("local")) {
            if (!opts.containsKey("local-inference"))
                throw new IllegalArgumentException("Explicit opt-in required");
            // An interrupted call leaves a marker. Never silently retry an uncertain generation.
            Path reservation = Database.reserve(out.resolveSibling("." + out.getFileName() + ".pending"));
            Object result = answer(op, opts, bundle, m, arm, packet, out);
            Files.delete(reservation);
            return result;
        }
        return answer(op, opts, bundle, m, arm, packet, out);
    }
    static Object answer(String op, Map<String, String> opts, Path bundle, EditorialPacket.Manifest m, String arm,
            EditorialPacket.Packet packet, Path out) throws Exception {
        String raw = "", reader = opts.get("reader"), status = "complete";
        var stats = new LinkedHashMap<String, Object>();
        if (op.equals("import")) {
            ContinuityCommand.options(opts, "bundle arm answer reader out");
            if (reader == null || reader.isBlank())
                throw new IllegalArgumentException();
            raw = Files.readString(path(opts, "answer"));
        } else if (op.equals("local")) {
            ContinuityCommand.options(opts, "bundle arm out local-inference");

            reader = MODEL;
            String text = Files.readString(bundle.resolve(arm + ".md"));
            long start = System.nanoTime();
            stats.putAll(fields("requestedContext", CONTEXT, "outputCap", CAP, "temperature", 0, "seed", 17,
                    "think", false, "calls", 0));
            try (var local = new LocalOllama(11434, Duration.ofMinutes(8))) {
                var installation = local.verify(MODEL, DIGEST);
                stats.put("installation", installation);
                if (text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + CAP + 128 >= CONTEXT)
                    throw new IOException("input limit");
                var req = fields("model", MODEL, "stream", false, "think", false, "truncate", false, "keep_alive",
                        "5m", "options",
                        fields("num_ctx", CONTEXT, "num_predict", CAP, "temperature", 0, "seed", 17), "messages",
                        List.of(fields("role", "user", "content", text)));
                stats.put("calls", 1);
                var response = local.call("chat", req);
                var msg = response.getAsJsonObject("message");
                raw = LocalOllama.string(msg, "content");
                int in = response.get("prompt_eval_count").getAsInt();
                stats.put("nativeInput", in);
                stats.put("nativeOutput", response.get("eval_count").getAsInt());
                if (!response.get("done").getAsBoolean() || !MODEL.equals(LocalOllama.string(response, "model"))
                        || !local.resident(MODEL, DIGEST) || in <= 0 || in + CAP >= CONTEXT
                        || msg.has("tool_calls"))
                    status = "unverified completion";
                else if (!"stop".equals(LocalOllama.string(response, "done_reason")))
                    status = "incomplete generation";
            } catch (Exception e) {
                status = LocalOllama.reason(e);
                if (e instanceof InterruptedException)
                    Thread.currentThread().interrupt();
            }
            stats.put("elapsedMs", (System.nanoTime() - start) / 1_000_000);
        } else
            throw new IllegalArgumentException();
        EditorialAnswer.Parsed parsed;
        if (!status.equals("complete"))
            parsed = new EditorialAnswer.Parsed("unavailable", List.of(), List.of(status));
        else
            try {
                parsed = EditorialAnswer.parse(raw, m, arm, op.equals("local"));
            } catch (IllegalArgumentException e) {
                if (op.equals("import"))
                    throw e;
                parsed =
                        new EditorialAnswer.Parsed("unparseable", List.of(), List.of("request identity mismatch"));
            }
        var result = fields("version", m.version(), "run", m.run(), "arm", arm, "request", packet.key(),
                "packetDigest", packet.hash(), "reader", reader, "operation", op, "completion", status, "stats",
                stats, "parsed", parsed, "rawDigest", EditorialPacket.hash(raw));
        ContinuityOutput.write(out, Map.of("response.md", raw, "result.json", JSON.toJson(result)));
        return fields("status", parsed.status(), "leads", parsed.leads().size(), "quarantined",
                parsed.quarantine().size());
    }
}
