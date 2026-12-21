package tomoe.archive;

import static tomoe.archive.Database.fields;

import com.google.gson.*;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.*;

public final class ArchiveCommand {
    private static final String USAGE = "archive "
                                        + "<init|add|refresh|status|search|retrieve|tokens|context|diagnose|trial|"
                                        + "show|label|export-labels|backup> "
            + "<database> [arguments] [--format json]";
    private ArchiveCommand() {}

    public static int run(String[] argv, PrintStream out, PrintStream err) {
        var args = new ArrayList<>(Arrays.asList(argv).subList(1, argv.length));
        String command = args.isEmpty() ? "" : args.removeFirst();
        boolean publication = command.equals("add") || command.equals("refresh");
        boolean json = false;
        try {
            String format = option(args, "--format");
            if (format != null && !format.equals("json"))
                throw new IllegalArgumentException("Supported format is json.");
            json = format != null;
            if (args.isEmpty()) throw new IllegalArgumentException(USAGE);
            Path path = Path.of(args.removeFirst());
            Object report;
            if (command.equals("init")) {
                String universe = option(args, "--universe");
                count(args, 0);
                if (universe == null) throw new IllegalArgumentException("Supply --universe NAME.");
                Database.init(path, universe);
                report = fields("initialized", true, "universe", universe);
            } else
                try (var db = Database.open(path, publication || (command.equals("label") && args.size() == 3))) {
                    var discovery = new Discovery(db);
                    report = switch (command) {
                        case "add" -> {
                            count(args, 2);
                            yield new Importer(db).add(args.get(0), Path.of(args.get(1)));
                        }
                        case "refresh" -> {
                            count(args, 1);
                            yield new Importer(db).refresh(args.getFirst());
                        }
                        case "status" -> {
                            String project = option(args, "--project"), reason = option(args, "--reason");
                            count(args, 0);
                            yield db.transaction(false, () -> discovery.status(project, reason));
                        }
                        case "search" -> {
                            var filters = filters(args);
                            boolean summary = args.remove("--summary"), all = args.remove("--all");
                            String lim = option(args, "--limit"), off = option(args, "--offset"),
                                   group = option(args, "--group");
                            if (all && (lim != null || summary))
                                throw new IllegalArgumentException("--all conflicts with --limit and --summary.");
                            if (args.size() > 1 || (!args.isEmpty() && args.getFirst().startsWith("--")))
                                throw new IllegalArgumentException(USAGE);
                            String query = args.isEmpty() ? null : args.getFirst();
                            if (json && !summary && !all && lim == null && off == null && group == null)
                                yield db.transaction(false, () -> discovery.search(query, filters));
                            var page = new SearchPage.Page(all ? Integer.MAX_VALUE : integer(lim, 10),
                                    integer(off, 0), group == null ? null : integer(group, 0), summary);
                            yield db.transaction(false, () -> new SearchPage(page).search(db, query, filters));
                        }
                        case "retrieve" -> {
                            var filters = filters(args);
                            int limit = integer(option(args, "--limit"), 10);
                            if (limit < 1) throw new IllegalArgumentException("Limit must be positive.");
                            boolean explain = args.remove("--explain");
                            count(args, 1);
                            var query = Retrieval.Query.of(args.getFirst());
                            yield db.transaction(false,
                                    ()
                                            -> Retrieval.preview(
                                                    Retrieval.rank(db, query, filters, false), limit, explain));
                        }
                        case "tokens" -> {
                            String config = option(args, "--tokenizer"), input = option(args, "--input");
                            boolean estimate = args.remove("--estimate");
                            count(args, 0);
                            try (var encoder = TokenCounter.open(config, estimate)) {
                                if (input != null)
                                    yield fields("tokens",
                                            encoder.count(java.nio.file.Files.readString(Path.of(input))), "scope",
                                            "entire UTF-8 file", "exact", encoder.exact(), "tokenizer",
                                            encoder.identity());
                                yield db.transaction(false, () -> TokenReport.count(db, encoder));
                            }
                        }
                        case "context" -> {
                            var filters = filters(args);
                            String config = option(args, "--tokenizer"), outPath = option(args, "--out");
                            int budget = integer(option(args, "--budget"), 0);
                            if (budget <= 0) throw new IllegalArgumentException("Supply a positive --budget.");
                            boolean includePrivate = args.remove("--include-private");
                            count(args, 1);
                            if (config == null)
                                throw new IllegalArgumentException("A strict budget requires --tokenizer CONFIG.");
                            var query = Retrieval.Query.of(args.getFirst());
                            try (var encoder = TokenCounter.open(config, false)) {
                                var packet = db.transaction(false, () -> {
                                    var ranked = Retrieval.rank(db, query, filters, !includePrivate);
                                    return EvidencePacket.select(
                                            ranked, ranked.groups(), encoder, budget, includePrivate);
                                });
                                if (outPath != null) EvidencePacket.export(db, Path.of(outPath), packet);
                                yield packet.preview();
                            }
                        }
                        case "trial", "diagnose" -> {
                            String cases = option(args, "--cases"), output = option(args, "--out"),
                                   config = option(args, "--tokenizer");
                            String arm = Objects.requireNonNullElse(option(args, "--arm"), "java");
                            boolean enabled = args.remove("--local-inference"), diverse = args.remove("--diverse"),
                                    distinct = args.remove("--distinct-documents");
                            boolean diagnostic = command.equals("diagnose");
                            count(args, 0);
                            if (cases == null || output == null || config == null
                                    || !Set.of("java", "all", "inkling", "mistral", "qwen").contains(arm)
                                    || (!arm.equals("java") && (!enabled || diagnostic)))
                                throw new IllegalArgumentException(
                                        "Supply --cases FILE --out NEW_FILE --tokenizer CONFIG. Model arms "
                                        + "require trial --local-inference.");
                            try (var encoder = TokenCounter.open(config, false)) {
                                yield db.transaction(false,
                                        ()
                                                -> RerankTrial.run(db, Path.of(cases), Path.of(output), encoder,
                                                        arm, diagnostic, diverse, distinct));
                            }
                        }
                        case "show" -> {
                            count(args, 1);
                            yield db.transaction(false, () -> discovery.show(args.getFirst()));
                        }
                        case "label" -> {
                            if (args.size() != 1 && args.size() != 3) throw new IllegalArgumentException(USAGE);
                            yield db.transaction(args.size() == 3,
                                    ()
                                            -> discovery.label(args.get(0), args.size() == 3 ? args.get(1) : null,
                                                    args.size() == 3 ? args.get(2) : null));
                        }
                        case "export-labels" -> {
                            count(args, 1);
                            yield db.transaction(false, () -> discovery.export(Path.of(args.getFirst())));
                        }
                        case "backup" -> {
                            count(args, 1);
                            db.backup(Path.of(args.getFirst()));
                            yield fields("backupVerified", true);
                        }
                        default -> throw new IllegalArgumentException(USAGE);
                    };
                }
            if (json)
                out.println(Database.JSON.toJson(report));
            else
                terminal(Database.JSON.toJsonTree(report).getAsJsonObject(), command, out);
            if (out.checkError()) {
                err.println("Could not write the result.");
                return 2;
            }
            return report instanceof Importer.Publication p && p.coverage().equals("partial") ? 1 : 0;
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if ((command.equals("trial") || command.equals("diagnose"))
                    && !(e instanceof IllegalArgumentException
                            && (error.startsWith("Supply ") || error.equals("Choose a new trial report filename.")
                                    || error.startsWith("Store private trial reports"))))
                error = "Trial failed. Check the case file, archive, tokenizer and new private output path.";
            if (publication && json)
                out.println(
                        Database.JSON.toJson(fields("published", false, "coverage", "unknown", "error", error)));
            err.println("Archive error: " + display(error));
            return 2;
        }
    }

    private static Discovery.Filters filters(List<String> args) {
        return new Discovery.Filters(option(args, "--project"), option(args, "--branch"), option(args, "--role"),
                option(args, "--label"));
    }
    private static int integer(String value, int fallback) {
        try {
            return value == null ? fallback : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Expected a whole number.");
        }
    }
    private static String bounded(String text, int width) {
        String value = display(text);
        return value.codePointCount(0, value.length()) <= width
                ? value
                : value.substring(0, value.offsetByCodePoints(0, width - 1)) + "…";
    }
    private static void count(List<String> args, int expected) {
        if (args.size() != expected) throw new IllegalArgumentException(USAGE);
    }

    private static String option(List<String> args, String name) {
        int i = args.indexOf(name);
        if (i < 0) return null;
        args.remove(i);
        if (i >= args.size() || args.get(i).startsWith("--"))
            throw new IllegalArgumentException("Missing value for " + name);
        return args.remove(i);
    }

    private static String display(String text) {
        return tomoe.TableAddress.display(text)
                .replace("\ufdd0", "[row]")
                .replace("\ufdd1", "[cell end]")
                .replace("\ufdd2", "[row end]")
                .replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", "�");
    }

    private static void terminal(JsonObject report, String command, PrintStream out) {
        if (command.equals("search")) {
            var coverage = report.getAsJsonObject("coverage");
            out.printf("%s matching positions · %s documents · %s groups%n", report.get("matchingOccurrences"),
                    report.get("distinctDocuments"), report.get("groupedHits"));
            out.printf("Coverage · %s unresolved files · %s inventory warnings (details: archive status)%n",
                    coverage.get("affectedFiles"), coverage.get("inventoryWarnings"));
            if (report.get("summary").getAsBoolean()) return;
            for (var element : report.getAsJsonArray("results")) {
                var group = element.getAsJsonObject();
                for (var entry : group.getAsJsonArray("sources")) {
                    var r = entry.getAsJsonObject();
                    out.printf("%s  %s  %s/%s  %s  %s  +%d copies%n", group.get("group"),
                            bounded(field(r, "project"), 12), bounded(field(r, "branch"), 12),
                            bounded(field(r, "role"), 10), bounded(field(r, "title"), 32),
                            field(r, "shortReference"), group.get("copies").getAsInt() - 1);
                }
            }
            if (report.get("remaining").getAsLong() > 0) {
                long shown = 0;
                for (var g : report.getAsJsonArray("results"))
                    shown += g.getAsJsonObject().getAsJsonArray("sources").size();
                out.printf("%s remaining · next --offset %d%n", report.get("remaining"),
                        report.get("offset").getAsLong() + shown);
            }
            return;
        }
        if (command.equals("retrieve")) {
            out.printf("%s evidence groups · %s eligible documents · %s unresolved files%n", report.get("groups"),
                    report.get("eligibleDocuments"), report.getAsJsonObject("coverage").get("affectedFiles"));
            for (var element : report.getAsJsonArray("results")) {
                var r = element.getAsJsonObject();
                out.printf("%s  %s  %s  %s  (%s copies)%s%n", field(r, "reference"),
                        bounded(field(r, "project"), 12), bounded(field(r, "branch"), 12),
                        bounded(field(r, "title"), 36), r.get("copies"),
                        r.has("why") ? "  " + field(r, "why") : "");
            }
            return;
        }
        if (command.equals("show")) {
            out.printf("%s · %s · %s%n", field(report, "project"), field(report, "reference"),
                    report.get("current").getAsBoolean() ? "current" : "historical");
            var trail = report.getAsJsonObject("trail");
            var titles = new ArrayList<String>();
            for (var node : trail.getAsJsonArray("items")) titles.add(field(node.getAsJsonObject(), "title"));
            out.println(String.join(" / ", titles));
            if (report.has("path"))
                out.printf(
                        "%s · %s · %s%n", field(report, "role"), field(report, "path"), field(report, "status"));
            if (report.has("labels")) out.println("Labels " + report.get("labels"));
            if (report.has("context"))
                for (var element : report.getAsJsonArray("context")) {
                    var line = element.getAsJsonObject();
                    int n = line.get("paragraph").getAsInt();
                    out.printf("%s ¶%d  %s%n",
                            n >= report.get("first").getAsInt() && n <= report.get("last").getAsInt() ? ">" : " ",
                            n, field(line, "text"));
                }
            if (!report.get("bodyAvailable").getAsBoolean()) out.println("Body unavailable");
            if (report.has("history"))
                for (var version : report.getAsJsonArray("history")) {
                    var r = version.getAsJsonObject();
                    out.printf("Revision  %s:title  %s%n", field(r, "revision"), field(r, "status"));
                }
            return;
        }
        if (!command.equals("status")) {
            for (var entry : report.entrySet())
                out.printf("%s  %s%n", entry.getKey(), field(report, entry.getKey()));
            return;
        }
        var coverage = report.getAsJsonObject("coverage");
        out.printf("Coverage %s · %s unresolved files · %d inventory warnings%n",
                coverage.get("complete").getAsBoolean() ? "complete" : "partial", coverage.get("affectedFiles"),
                coverage.getAsJsonArray("inventoryIssues").size());
        if (command.equals("status")) {
            for (var element : report.getAsJsonArray("projects")) {
                var p = element.getAsJsonObject();
                out.printf("%s · %s binder items · %s files%n", field(p, "alias"), p.get("binderItems"),
                        p.get("inventoriedFiles"));
            }
            out.println("Project  Branch  Role  Status  Files  Eligible  Words");
            for (var element : report.getAsJsonArray("counts")) {
                var row = element.getAsJsonObject();
                out.printf("%s  %s  %s  %s  %s  %s  %s%n", field(row, "project"), field(row, "branch"),
                        field(row, "role"), field(row, "status"), row.get("files"), row.get("eligible"),
                        row.get("words"));
            }
            var repeated = report.getAsJsonObject("repeatedPassages");
            out.printf("Repeated exact paragraphs · %s groups · %s occurrences%n", repeated.get("groups"),
                    repeated.get("occurrences"));
            for (var element : coverage.getAsJsonArray("unresolved")) {
                var gap = element.getAsJsonObject();
                out.printf("%s · %s · %s:title · %s%n", field(gap, "project"), field(gap, "path"),
                        field(gap, "revision"), field(gap, "reasons"));
            }
            for (var issue : coverage.getAsJsonArray("inventoryIssues"))
                out.println("Inventory warning  " + display(issue.toString()));
            return;
        }
    }

    private static String field(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) return "(untitled)";
        return display(value.isJsonPrimitive() ? value.getAsString() : value.toString());
    }
}
