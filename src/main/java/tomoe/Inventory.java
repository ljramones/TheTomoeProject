package tomoe;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record Inventory(int formatVersion, Project project, List<Item> items, List<DataFile> files,
                 List<Issue> issues, Summary summary) {

    public record Project(String displayName, String binder, String scope, String version, String creator) {}

    public record Item(int key, String nativeId, Integer parentKey, int position, String type,
                String title, List<String> files) {}

    // More than one candidate means the file could not be assigned to a unique item.
    public record DataFile(String path, String role, String format, Long size, String access,
                    List<Integer> candidateItemKeys) {}

    public record Issue(String reason, Integer itemKey, String path) {}

    public record Summary(int binderItems, Map<String, Integer> itemsByType, int dataFiles,
                   Map<String, Integer> filesByAccess, int unassociatedFiles,
                   int ambiguousFiles, int issueCount) {}

    static Inventory assemble(Project project, List<Item> items, List<DataFile> files,
                              List<Issue> issues) {
        var types = new LinkedHashMap<String, Integer>();
        for (Item item : items) {
            types.merge(item.type() == null ? "(missing)" : item.type(), 1, Integer::sum);
        }
        var access = new LinkedHashMap<String, Integer>();
        for (String status : List.of("readable", "empty", "inaccessible", "skipped")) {
            access.put(status, 0);
        }
        int unassociated = 0;
        int ambiguous = 0;
        for (DataFile file : files) {
            access.merge(file.access(), 1, Integer::sum);
            if (file.candidateItemKeys().isEmpty()) unassociated++;
            if (file.candidateItemKeys().size() > 1) ambiguous++;
        }
        var summary = new Summary(items.size(), types, files.size(), access, unassociated,
                ambiguous, issues.size());
        return new Inventory(1, project, items, files, issues, summary);
    }
}
