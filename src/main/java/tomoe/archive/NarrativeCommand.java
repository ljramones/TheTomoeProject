package tomoe.archive;

import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.*;
import static tomoe.archive.NarrativeBook.*;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class NarrativeCommand {
    public static int run(String[] args, PrintStream out, PrintStream err) {
        try {
            check(args.length == 3 || args.length == 4 && args[3].equals("--markdown"),
                    "Usage: narrative DATABASE OPERATION [--markdown]");
            Path file = Database.safePath(Path.of(args[1]));
            check(file.startsWith(Path.of("workfiles/reports").toAbsolutePath()),
                    "Use a restored report database");
            String op = args[2];
            var input = JSON.fromJson(new InputStreamReader(System.in, StandardCharsets.UTF_8), JsonObject.class);
            var q = input == null ? new JsonObject() : input;
            boolean write = Set.of("init", "import", "save", "undo").contains(op);
            check(!q.has("scope"), "Use an explicit narrative perspective");
            check(args.length == 3 || Set.of("compare", "view", "first").contains(op),
                    "Markdown is available for views and comparisons");
            try (var db = Database.open(file, write)) {
                var result = db.transaction(write, () -> execute(db, op, q));
                out.println(args.length == 4 ? markdown(result, op) : JSON.toJson(result));
            }
            return 0;
        } catch (Exception e) {
            // Omit supplied identifiers, source paths, SQL and upstream selection errors.
            if (args.length >= 3 && Set.of("import", "undo", "save").contains(args[2])
                    && e.getClass() == IllegalArgumentException.class) {
                err.println(e.getMessage());
                return 2;
            }
            err.println("Narrative request unavailable. Check the operation, local handles, permissions and cited "
                    + "spans.");
            return 2;
        }
    }
    static Object execute(Database db, String op, JsonObject q) throws Exception {
        check(!q.has("view") || Set.of("view", "first").contains(op), "Choose a perspective operation");
        if (op.equals("init")) {
            NarrativeBook.init(db);
            return fields("ready", true, "universe", db.scalar("select uuid from archive"));
        }
        var book = new NarrativeBook(db);
        return switch (op) {
            case "import" -> book.apply(q);
            case "export" -> book.export();
            case "undo" -> book.undo(q);
            case "history" ->
                page(db.rows("select batch,handle,body,prior from narrative_change order by batch desc,handle"),
                        q);
            case "list" ->
                page(book.records.values()
                                .stream()
                                .filter(r -> !q.has("type") || need(r, "type").equals(need(q, "type")))
                                .map(r
                                        -> fields("id", id(r), "type", need(r, "type"), "label",
                                                r.has("name") ? need(r, "name") : need(r, "purpose")))
                                .toList(),
                        q);
            case "inspect" -> {
                var r = book.records.get(need(q, "id"));
                check(r != null, "Unknown record");
                var owner = switch (need(r, "type")) {
                    case "beat" -> r;
                    case "intent" -> book.get(need(r, "beat"), "beat");
                    default -> null;
                };
                yield fields("record", r, "current", owner == null || book.current(owner));
            }
            case "view", "first", "compare", "save" -> {
                String name = need(q, "telling");
                boolean restricted = Set.of("view", "first").contains(op)
                        && Set.of("audience", "character", "director").contains(opt(q, "view"));
                if (restricted
                        && (!book.records.containsKey(name)
                                || !need(book.records.get(name), "type").equals("telling")))
                    yield NarrativeView.unavailable(q);
                var base = book.get(name, "telling");
                var original = objects(base, "placements");
                check(!q.has("against") || op.equals("compare") && !q.has("edit"),
                        "Select an edit or saved telling");
                var proposed = q.has("against") ? book.get(need(q, "against"), "telling") : base;
                var order = NarrativeImpact.edit(objects(proposed, "placements"), q);
                var view = new NarrativeView(book, proposed, order);
                yield switch (op) {
                    case "view", "first" -> view.query(q, op.equals("first"));
                    case "compare" -> NarrativeImpact.compare(new NarrativeView(book, base, original), view, q);
                    default -> book.save(base, order, q);
                };
            }
            default -> throw new IllegalArgumentException("Unknown operation");
        };
    }
    static String line(String s) {
        // Render user-approved wording as inert Markdown text, including on HTML-capable viewers.
        return s.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ")
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replaceAll("([\\\\`*_{}\\[\\]()#+.!|~-])", "\\\\$1");
    }
    static String markdown(Object result, String op) {
        var obj = JSON.toJsonTree(result).getAsJsonObject();
        var text = new StringBuilder();
        if (op.equals("compare")) {
            text.append("# Private telling comparison\n\n")
                    .append("Original order ")
                    .append(line(String.join(" → ", strings(obj, "baseline"))))
                    .append("\n\nProposed order ")
                    .append(line(String.join(" → ", strings(obj, "proposed"))))
                    .append("\n\n");
            var page = obj.getAsJsonObject("findings");
            for (var row : objects(page, "rows")) {
                var f = row.getAsJsonObject("finding");
                text.append("- ")
                        .append(need(row, "change"))
                        .append(" · ")
                        .append(need(f, "kind"))
                        .append(" · ")
                        .append(line(need(f, "reason")))
                        .append(" · ")
                        .append(line(String.join(" → ", strings(f, "chain"))))
                        .append(". ")
                        .append(line(need(f, "repair")));
                if (!f.get("decision").isJsonNull())
                    text.append(" Decision ").append(line(need(f, "decision"))).append(".");
                if (!f.get("characterBasis").isJsonNull()) {
                    var experience = f.getAsJsonObject("characterBasis");
                    text.append(" Character experience: ")
                            .append(need(experience, "state"))
                            .append(" (")
                            .append(experience.get("total"))
                            .append(").");
                }
                text.append('\n');
            }
            text.append("\nFindings ")
                    .append(page.get("total"))
                    .append(" · Remaining ")
                    .append(page.get("remaining"));
        } else if (obj.has("rows")) {
            text.append("# Scene brief\n\n");
            for (var row : objects(obj, "rows")) {
                var cite = row.getAsJsonObject("citation");
                text.append("- ").append(need(row, "basis")).append(" · ").append(line(need(row, "text")));
                if (row.has("speaker"))
                    text.append(" · ").append(
                            row.get("speaker").isJsonNull() ? "unattributed" : line(need(row, "speaker")));
                if (row.has("recipient") && !row.get("recipient").isJsonNull())
                    text.append(" · received by ").append(line(need(row, "recipient")));
                text.append(" (")
                        .append(line(need(cite, "ref")))
                        .append(", offset ")
                        .append(cite.get("offset"))
                        .append(", length ")
                        .append(cite.get("length"))
                        .append(")\n");
            }
            text.append("\nVisible rows ")
                    .append(obj.get("total"))
                    .append(" · Remaining ")
                    .append(obj.get("remaining"));
        } else
            throw new IllegalArgumentException("Use JSON for author inspection");
        return text.toString();
    }
}
