package tomoe;

import com.google.gson.GsonBuilder;

import java.io.PrintStream;
import java.util.HashMap;
import java.util.stream.Collectors;

import static tomoe.Inventory.DataFile;
import static tomoe.Inventory.Issue;

final class Reports {
    static void json(Inventory inventory, PrintStream out) {
        var gson = new GsonBuilder().setPrettyPrinting().serializeNulls().create();
        out.println(gson.toJson(inventory));
    }

    static void tree(Inventory inventory, PrintStream out) {
        var project = inventory.project();
        out.println(display(project.displayName()) + " (" + display(project.binder()) + ")");
        out.println("Scope: " + project.scope());
        if (project.version() != null) out.println("Binder format: " + display(project.version()));
        var depths = new HashMap<Integer, Integer>();
        var byPath = inventory.files().stream().collect(Collectors.toMap(DataFile::path, f -> f));
        for (var item : inventory.items()) {
            int depth = item.parentKey() == null ? 0 : depths.get(item.parentKey()) + 1;
            depths.put(item.key(), depth);
            String indent = "  ".repeat(depth);
            String title = item.title() == null || item.title().isEmpty() ? "(untitled)" : display(item.title());
            out.printf("%s#%d %s [%s]%n", indent, item.key(), title,
                    item.type() == null ? "(missing)" : display(item.type()));
            for (String path : item.files()) out.println(indent + "  - " + describe(byPath.get(path)));
        }
        if (inventory.summary().unassociatedFiles() > 0) {
            out.println("\nUnassociated data files");
            for (var file : inventory.files()) {
                if (file.candidateItemKeys().isEmpty()) out.println("  - " + describe(file));
            }
        }
        if (inventory.summary().ambiguousFiles() > 0) {
            out.println("\nAmbiguous data files");
            for (var file : inventory.files()) {
                if (file.candidateItemKeys().size() > 1) {
                    out.println("  - " + describe(file) + " (possible items " + file.candidateItemKeys() + ")");
                }
            }
        }
        var totals = inventory.summary();
        out.printf("%n%d binder items %s%n%d data entries %s%n", totals.binderItems(),
                display(totals.itemsByType().toString()), totals.dataFiles(), totals.filesByAccess());
        out.printf("%d unassociated, %d ambiguous, %d issues%n", totals.unassociatedFiles(),
                totals.ambiguousFiles(), totals.issueCount());
        for (var issue : inventory.issues()) out.println(warning(issue));
    }

    private static String describe(DataFile file) {
        return display(file.path()) + " [" + file.role() + ", "
                + (file.format() == null ? "no extension" : display(file.format())) + ", "
                + file.access() + (file.size() == null ? "" : ", " + file.size() + " B") + "]";
    }

    static String warning(Issue issue) {
        return "Warning: " + (issue.itemKey() == null ? "" : "item #" + issue.itemKey() + " ")
                + (issue.path() == null ? "" : display(issue.path()) + " ") + issue.reason();
    }

    static String display(String value) {
        return value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "�");
    }
}
