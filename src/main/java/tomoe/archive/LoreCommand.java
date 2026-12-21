package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class LoreCommand {
    static final String CLAIMS = """
            SELECT c.id,c.handle,c.fact,r.arm,w.spec,w.id AS window,
            (SELECT value FROM lore_meta WHERE key='reveal:'||json_extract(w.spec,'$.rev')) AS reveal,
            COALESCE((SELECT d.action FROM lore_decision d JOIN lore_claim prev ON prev.id=d.claim JOIN lore_run pr ON pr.id=prev.run
            WHERE pr.arm=r.arm AND pr.window=r.window AND prev.fact=c.fact ORDER BY d.id DESC LIMIT 1),'unreviewed') AS review,
            (SELECT d.correction FROM lore_decision d JOIN lore_claim prev ON prev.id=d.claim JOIN lore_run pr ON pr.id=prev.run
            WHERE pr.arm=r.arm AND pr.window=r.window AND prev.fact=c.fact ORDER BY d.id DESC LIMIT 1) AS correction
            FROM lore_claim c JOIN lore_run r ON r.id=c.run JOIN lore_window w ON w.id=r.window WHERE r.pass='primary'
            """;
    static final String LATEST =
            " AND NOT EXISTS(SELECT 1 FROM lore_run newer WHERE newer.window=r.window AND newer.arm=r.arm AND "
            + "newer.pass='primary' AND newer.id>r.id AND newer.status IN ('valid','partial','empty'))";
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            if (args.length < 3)
                throw new IllegalArgumentException();
            String cmd = args[1];
            Path path = Database.safePath(Path.of(args[2]));
            if (!path.startsWith(Path.of("workfiles/reports").toAbsolutePath())
                    || Files.isSameFile(path,
                            Files.exists(Path.of("workfiles/archives/tomoe.sqlite"))
                                    ? Path.of("workfiles/archives/tomoe.sqlite")
                                    : Path.of(".")))
                throw new IllegalArgumentException();
            boolean write = Set.of("prepare", "run", "decide", "boundary").contains(cmd);
            try (var db = Database.open(path, write)) {
                Object report = switch (cmd) {
                    case "prepare" -> {
                        if (args.length != 4 && args.length != 5)
                            throw new IllegalArgumentException();
                        var fixtures = args.length == 5
                                ? JsonParser.parseString(Files.readString(Path.of(args[4]))).getAsJsonArray()
                                : null;
                        try (var tok = TokenCounter.open(args[3], false)) {
                            db.transaction(true, () -> {
                                LoreStore.prepare(db, tok, fixtures);
                                return null;
                            });
                        }
                        yield fields("frozenWindows", db.number("SELECT count(*) FROM lore_window"), "sampling",
                                db.scalar("SELECT value FROM lore_meta WHERE key='sampling'"));
                    }
                    case "run" -> {
                        if (args.length < 5 || args.length > 7)
                            throw new IllegalArgumentException();
                        var opts = Arrays.asList(args).subList(5, args.length);
                        boolean enabled = opts.contains("--local-inference");
                        if (!args[4].equals("java") && !enabled)
                            throw new IllegalArgumentException();
                        yield LoreModel.run(db, args[3], args[4],
                                opts.stream()
                                        .filter(v -> !v.equals("--local-inference"))
                                        .findFirst()
                                        .orElse("primary"));
                    }
                    case "stats" -> LoreMetrics.stats(db);
                    case "preview" ->
                        fields("windows",
                                db.rows("SELECT split,count(*) AS windows FROM lore_window GROUP BY split"),
                                "runs",
                                db.rows("SELECT arm,status,count(*) AS windows FROM lore_run WHERE pass='primary' "
                                        + "GROUP BY arm,status"));
                    case "find", "dossier" -> {
                        if (args.length < 6 || args.length > 7)
                            throw new IllegalArgumentException();
                        yield export(db, args[args.length - 1],
                                JSON.toJson(LoreViews.browse(db, args[3], args[4], cmd.equals("find"),
                                        args.length == 7 ? Integer.parseInt(args[5]) : 0)));
                    }
                    case "review", "evidence" -> {
                        boolean browse = cmd.equals("review");
                        if (args.length != 6 && !(browse && args.length == 5))
                            throw new IllegalArgumentException();
                        int offset = browse && args.length == 6 ? Integer.parseInt(args[4]) : 0;
                        if (offset < 0)
                            throw new IllegalArgumentException();
                        var rows = browse ? db.rows(CLAIMS + LATEST + " AND r.arm=? ORDER BY c.id", args[3])
                                          : db.rows(CLAIMS + " AND r.arm=? AND c.id=?", args[3], args[4]);
                        var records = new ArrayList<Object>();
                        for (var row : rows) {
                            var w = JSON.fromJson(str(row, "spec"), Window.class);
                            boolean current = LoreStore.current(db, w);
                            if (!current && !cmd.equals("evidence"))
                                continue;
                            // Even historical evidence remains subject to current author restrictions.
                            if (db.number("SELECT count(*) FROM current_file f WHERE occurrence=? AND "
                                                + LoreStore.ELIGIBLE,
                                        w.occurrence())
                                    != 1)
                                continue;
                            if (offset > 0) {
                                offset--;
                                continue;
                            }
                            records.add(card(row, w, current));
                            if (records.size() >= 10)
                                break;
                        }
                        yield export(db, args[args.length - 1], JSON.toJson(records));
                    }
                    case "boundary" -> {
                        if (args.length != 5
                                || db.number("SELECT count(*) FROM revision WHERE id=?", args[3]) != 1)
                            throw new IllegalArgumentException();
                        db.update("INSERT INTO lore_meta(key,value) VALUES(?,?) ON CONFLICT(key) DO UPDATE SET "
                                        + "value=excluded.value",
                                "reveal:" + args[3], args[4]);
                        yield fields("authorBoundaryRecorded", true);
                    }
                    case "decide" -> {
                        if (args.length < 5 || args.length > 6)
                            throw new IllegalArgumentException();
                        int id = Integer.parseInt(args[3]);
                        String action = args[4];
                        if (!Set.of("accept", "reject", "correct", "unreviewed").contains(action)
                                || action.equals("correct") != (args.length == 6))
                            throw new IllegalArgumentException();
                        yield db.transaction(true, () -> {
                            var row = db.rows(CLAIMS + " AND c.id=?", id).getFirst();
                            var w = JSON.fromJson(str(row, "spec"), Window.class);
                            if (!LoreStore.current(db, w))
                                throw new IllegalStateException();
                            String correction = args.length == 6
                                    ? JSON.toJson(validateFact(w,
                                              JsonParser.parseString(Files.readString(Path.of(args[5])))
                                                      .getAsJsonObject()))
                                    : null;
                            db.update("INSERT INTO lore_decision(claim,action,correction) VALUES(?,?,?)", id,
                                    action, correction);
                            return fields("decisionRecorded", true);
                        });
                    }
                    case "compare" -> {
                        if (args.length != 6)
                            throw new IllegalArgumentException();
                        var rubric = JsonParser.parseString(Files.readString(Path.of(args[3])));
                        var q = (rubric.isJsonArray() ? rubric.getAsJsonArray().get(0) : rubric).getAsJsonObject();
                        var anchors = q.getAsJsonArray("anchors")
                                              .asList()
                                              .stream()
                                              .map(JsonElement::getAsString)
                                              .toList();
                        try (var encoder = TokenCounter.open(args[4], false)) {
                            yield LorePackets.compare(db, q.get("query").getAsString(), anchors,
                                    q.has("completeEvidenceKey") && q.get("completeEvidenceKey").getAsBoolean(),
                                    encoder, args[5]);
                        }
                    }
                    case "blind" -> {
                        if (args.length != 4)
                            throw new IllegalArgumentException();
                        yield LoreReview.exportBlind(db, args[3]);
                    }
                    default -> throw new IllegalArgumentException();
                };
                out.println(JSON.toJson(report));
                return 0;
            }
        } catch (Exception e) {
            err.println("Lore command failed. Check arguments, restored archive, eligible revisions, local model "
                    + "and fresh output path.");
            return 2;
        }
    }
    static Object card(Map<String, Object> row, Window w, boolean current) {
        Fact f = JSON.fromJson(str(row, row.get("correction") == null ? "fact" : "correction"), Fact.class);
        var support = new TreeMap<String, Object>();
        for (var entry : f.qualifiers().entrySet()) {
            var proofs = f.evidence().stream().filter(p -> p.quote().contains(entry.getValue())).toList();
            support.put(entry.getKey(), proofs.isEmpty() ? f.evidence() : proofs);
        }
        return fields("occurrence", w.occurrence(), "tableAddresses",
                f.evidence().stream().map(p -> cellAddresses(w, p)).toList(), "qualifierEvidence", support, "id",
                row.get("id"), "handle", LoreViews.mentionHandle(w, f, f.subject()), "identity", "unresolved",
                "review", row.get("review"), "canon", "undetermined", "labels", JsonParser.parseString(w.labels()),
                "visibility", "author-only", "revealBoundary", row.get("reveal"), "current", current, "project",
                w.project(), "fact", f, "citations",
                f.evidence()
                        .stream()
                        .map(p
                                -> w.rev() + ":p"
                                        + w.blocks()
                                                .stream()
                                                .filter(b -> b.id().equals(p.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .n())
                        .toList());
    }
    static Object export(Database db, String dest, String data) throws Exception {
        Path path = Database.safePath(Path.of(dest));
        if (!path.startsWith(Path.of("workfiles/reports").toAbsolutePath()))
            throw new IllegalArgumentException();
        Files.writeString(db.output(path), data);
        return fields("privateFileWritten", true);
    }
}
