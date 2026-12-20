package tomoe.archive;

import static tomoe.archive.Database.fields;

import com.google.gson.*;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.*;

public final class ArchiveCommand {
    private static final String USAGE = "archive <init|add|refresh|status|search|show|label|export-labels|backup> "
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
                            var filters = new Discovery.Filters(option(args, "--project"),
                                    option(args, "--branch"), option(args, "--role"), option(args, "--label"));
                            if (args.size() > 1 || (!args.isEmpty() && args.getFirst().startsWith("--")))
                                throw new IllegalArgumentException(USAGE);
                            yield db.transaction(false,
                                    () -> discovery.search(args.isEmpty() ? null : args.getFirst(), filters));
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
            if (publication && json)
                out.println(
                        Database.JSON.toJson(fields("published", false, "coverage", "unknown", "error", error)));
            err.println("Archive error: " + display(error));
            return 2;
        }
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
        return tomoe.TableAddress.display(text).replace("\ufdd0", "[row]")
                .replace("\ufdd1", "[cell end]")
                .replace("\ufdd2", "[row end]")
                .replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "�");
    }

    private static void terminal(JsonObject report, String command, PrintStream out) {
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
        if (!command.equals("search") && !command.equals("status")) {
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
        var titles = report.getAsJsonArray("titles");
        var groups = report.getAsJsonArray("passageGroups");
        out.printf("%d title or browse results · %d exact passage groups%n", titles.size(), groups.size());
        for (var hit : titles) source(hit.getAsJsonObject(), out);
        for (var element : groups) {
            var group = element.getAsJsonObject();
            out.printf("Passage · %s occurrences%n", group.get("count"));
            for (var hit : group.getAsJsonArray("sources")) source(hit.getAsJsonObject(), out);
        }
    }

    private static String field(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || value.isJsonNull()) return "(untitled)";
        return display(value.isJsonPrimitive() ? value.getAsString() : value.toString());
    }

    private static void source(JsonObject hit, PrintStream out) {
        String title = hit.get("title").isJsonNull() ? "(untitled)" : display(hit.get("title").getAsString());
        out.printf("  %s · %s · %s%s%n    %s%s%n", display(hit.get("project").getAsString()), title,
                hit.get("branch").getAsString(),
                hit.get("bodyAvailable").getAsBoolean() ? "" : " · body unavailable",
                hit.get("reference").getAsString(),
                hit.has("occurrence") ? "  " + hit.get("occurrence").getAsString() : "");
        if (hit.has("tableCells")) out.println("    Cells  " + field(hit, "tableCells"));
    }
}
