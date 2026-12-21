package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

public final class ContinuityCommand {
    static JsonObject object(Object... values) {
        return JSON.toJsonTree(fields(values)).getAsJsonObject();
    }
    static JsonObject read(Path f) throws IOException {
        return JSON.fromJson(Files.readString(f), JsonObject.class);
    }
    static Path path(Map<String, String> opts, String k) {
        return Path.of(Objects.requireNonNull(opts.get(k)));
    }
    static void options(Map<String, String> opts, String allowed) {
        if (!Set.of(allowed.split(" ")).containsAll(opts.keySet()))
            throw new IllegalArgumentException();
    }
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length < 3 || (args.length - 3) % 2 != 0)
                throw new IllegalArgumentException();
            var opts = new LinkedHashMap<String, String>();
            for (int i = 3; i < args.length; i += 2)
                if (!args[i].startsWith("--") || opts.putIfAbsent(args[i].substring(2), args[i + 1]) != null)
                    throw new IllegalArgumentException();
            try (var db = Database.open(Path.of(args[2]), false)) {
                var result = db.transaction(false, () -> execute(db, args[1], opts));
                out.println(JSON.toJson(result));
            }
            return 0;
        } catch (Exception e) {
            err.println("Continuity review unavailable. Check the request, current source references, project, "
                    + "and fresh output under workfiles/reports/.");
            return 2;
        }
    }
    static ContinuityReview assess(ContinuitySource src) throws Exception {
        var review = new ContinuityReview(src);
        ContinuityProse.run(review);
        if (ContinuityRecords.exists(src.db, "graph_decision"))
            new ContinuityRecords(review).run();
        review.finish();
        return review;
    }
    static Object execute(Database db, String op, Map<String, String> opts) throws Exception {
        long start = System.nanoTime();
        return switch (op) {
            case "pilot" -> {
                options(opts, "previous out");
                var dir = ContinuityOutput.privatePath(path(opts, "out"));
                if (Files.exists(dir))
                    throw new FileAlreadyExistsException("Choose a fresh trial");
                var spans = new ArrayList<Object>();
                String rev = null;
                int last = -1;
                try (var prior = Database.open(path(opts, "previous"), false)) {
                    if (!db.scalar("select uuid from archive").equals(prior.scalar("select uuid from archive")))
                        throw new IllegalArgumentException();
                    for (var row : prior.rows("select spec from focus_window where split='pilot' order by id")) {
                        var w = JSON.fromJson(str(row, "spec"), LoreFacts.Window.class);
                        if (!FocusStudy.allowed(db, w)
                                || rev != null && (!rev.equals(w.rev()) || w.first() != last + 1))
                            throw new IllegalArgumentException("Pilot location unavailable");
                        rev = w.rev();
                        last = w.last();
                        spans.add(fields("revision", rev, "first", w.first(), "last", last));
                    }
                }
                if (spans.size() != 3)
                    throw new IllegalArgumentException("Expected the accepted smoke-test scope");
                var req = ContinuityCommand.object("universe", db.scalar("select uuid from archive"), "project",
                        "B", "audience", "author", "spans", spans);
                // One verified scene is safe even if folder and text titles do not identify chapters.
                var units = ContinuitySource.units(db, "B");
                String sourceRevision = rev;
                var unit = units.stream()
                                   .filter(u -> u.revisions().contains(sourceRevision))
                                   .findFirst()
                                   .orElseThrow();
                var selected = new ArrayList<String>();
                int index = units.indexOf(unit);
                if (unit.kind().equals("chapter") && index > 0 && units.get(index - 1).kind().equals("chapter"))
                    selected.addAll(units.get(index - 1).revisions());
                selected.addAll(unit.revisions());
                Files.createDirectories(dir.getParent());
                Files.createDirectory(dir,
                        java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                                java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
                Object summary = null;
                for (String name : List.of("smoke", "reading")) {
                    if (name.equals("reading"))
                        req.add("spans",
                                JSON.toJsonTree(selected.stream().map(x -> fields("revision", x)).toList()));
                    var file = dir.resolve(name + "-request.json");
                    Files.writeString(db.output(file), JSON.toJson(req));
                    summary = execute(
                            db, "check", Map.of("request", file.toString(), "out", dir.resolve(name).toString()));
                }
                yield fields("verifiedPilotWindows", 3, "expandedScope", unit.kind(), "result", summary);
            }
            case "chapters" -> {
                options(opts, "project out");
                var units = ContinuitySource.units(db, Objects.requireNonNull(opts.get("project")));
                var entries = new ArrayList<Object>();
                for (var u : units)
                    entries.add(fields("choice", entries.size() + 1, "kind", u.kind(), "title", u.title(),
                            "handle", u.handle()));
                Files.writeString(
                        db.output(ContinuityOutput.privatePath(path(opts, "out"))), JSON.toJson(entries) + "\n");
                yield fields("choices", entries.size());
            }
            case "start" -> {
                options(opts, "project out draft chapter replaces telling placement viewpoint audience");
                String project = Objects.requireNonNull(opts.get("project"));
                if (db.number("select count(*) from project where alias=?", project) != 1
                        || opts.containsKey("draft") == opts.containsKey("chapter"))
                    throw new IllegalArgumentException();
                var q = ContinuityCommand.object("universe", db.scalar("select uuid from archive"), "project",
                        project, "audience", opts.getOrDefault("audience", "author"));
                if (opts.containsKey("draft"))
                    q.addProperty("draft", path(opts, "draft").toAbsolutePath().normalize().toString());
                else {
                    var units = ContinuitySource.units(db, project);
                    String choice = opts.get("chapter");
                    var u = choice.matches("[1-9][0-9]*")
                            ? units.get(Integer.parseInt(choice) - 1)
                            : units.stream().filter(x -> x.handle().equals(choice)).findFirst().orElseThrow();
                    q.add("spans",
                            JSON.toJsonTree(u.revisions().stream().map(rev -> fields("revision", rev)).toList()));
                }
                for (String k : List.of("replaces", "telling", "placement", "viewpoint"))
                    if (opts.containsKey(k))
                        q.addProperty(k, opts.get(k));
                Files.writeString(
                        db.output(ContinuityOutput.privatePath(path(opts, "out"))), JSON.toJson(q) + "\n");
                yield fields("ready", true);
            }
            case "check" -> {
                options(opts, "request out decisions");
                var file = path(opts, "request").toAbsolutePath();
                var q = read(file);
                q.entrySet().removeIf(e -> e.getValue().isJsonNull());
                keys(q,
                        "universe project draft spans replaces telling placement boundary viewpoint audience "
                                + "evidenceProjects dependentParagraphs persistPossession priorTransfer thread "
                                  + "statement identity storyEvent "
                                + "item wearer edit");
                String audience = choice(q, "audience", "author director");
                boolean restricted = audience.equals("director");
                var src = new ContinuitySource(db, q, file.getParent(), restricted);
                if (restricted)
                    yield ContinuityOutput.restricted(src, path(opts, "out"));
                var review = assess(src);
                var decisions = opts.containsKey("decisions") ? decisions(path(opts, "decisions"))
                                                              : Map.<String, JsonObject>of();
                yield ContinuityOutput.author(review, path(opts, "out"), decisions, start);
            }
            case "decide" -> {
                options(opts, "report key action reason decisions");
                var report = read(ContinuityOutput.privatePath(path(opts, "report")).resolve("review.json"));
                if (!need(report, "audience").equals("author"))
                    throw new IllegalArgumentException();
                var cards = new ArrayList<>(objects(report, "findings"));
                for (var x : objects(report, "filed")) cards.add(x.getAsJsonObject("finding"));
                var card = cards.stream()
                                   .filter(x -> need(x, "key").equals(opts.get("key")))
                                   .findFirst()
                                   .orElseThrow();
                String action = opts.get("action"), reason = opts.getOrDefault("reason", "");
                if (!Set.of("defer", "dismiss", "intentional", "repair", "undo").contains(action)
                        || reason.isBlank() && !action.equals("undo"))
                    throw new IllegalArgumentException();
                var state = ContinuityOutput.privatePath(path(opts, "decisions"));
                var lock = ContinuityOutput.privatePath(state.resolveSibling(state.getFileName() + ".lock"));
                try {
                    Database.reserve(lock);
                } catch (FileAlreadyExistsException exists) { /* Concurrent or previous editor. */
                }
                try (var ch = FileChannel.open(lock, StandardOpenOption.WRITE); var held = ch.lock()) {
                    var rows = decisions(state);
                    var row = ContinuityCommand.object("key", need(card, "key"), "version", need(card, "version"),
                            "action", action, "reason", reason, "anchor", card.get("anchor"), "evidence",
                            card.get("evidence"), "scope", report.get("scope"));
                    rows.put(need(card, "key"), row);
                    var tmp = Database.reserve(state.resolveSibling(".decision-" + UUID.randomUUID()));
                    try {
                        Files.writeString(tmp,
                                JSON.toJson(fields("format", "tomoe-continuity-1", "decisions", rows.values()))
                                        + "\n");
                        Files.move(
                                tmp, state, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } finally {
                        Files.deleteIfExists(tmp);
                    }
                }
                yield fields("recorded", true);
            }
            default -> throw new IllegalArgumentException();
        };
    }
    static Map<String, JsonObject> decisions(Path requested) throws Exception {
        var f = ContinuityOutput.privatePath(requested);
        var result = new LinkedHashMap<String, JsonObject>();
        if (!Files.exists(f))
            return result;
        var d = read(f);
        if (!need(d, "format").equals("tomoe-continuity-1"))
            throw new IllegalArgumentException();
        for (var x : objects(d, "decisions")) result.put(need(x, "key"), x);
        return result;
    }
}
