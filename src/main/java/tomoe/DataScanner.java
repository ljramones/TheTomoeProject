package tomoe;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static tomoe.Inventory.DataFile;
import static tomoe.Inventory.Issue;
import static tomoe.Inventory.Item;

final class DataScanner {
    private static final Pattern UUID = Pattern.compile(
            "(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private static final Set<String> ATTACHMENT_TYPES = Set.of(
            "pdf", "image", "media", "video", "audio", "webarchive", "other");
    private static final Set<String> ATTACHMENT_FORMATS = Set.of(
            "pdf", "jpg", "jpeg", "png", "gif", "tif", "tiff", "svg", "heic", "webp",
            "mp3", "wav", "aif", "aiff", "m4a", "mov", "mp4", "m4v", "webarchive",
            "html", "htm", "doc", "docx", "odt");

    boolean complete = true;
    final List<DataFile> files = new ArrayList<>();
    private final List<Issue> issues;
    private final Map<String, List<Item>> owners = new LinkedHashMap<>();

    DataScanner(List<Item> items, List<Issue> issues) {
        this.issues = issues;
        for (Item item : items) {
            if (item.nativeId() != null) {
                owners.computeIfAbsent(matchKey(item.nativeId()), k -> new ArrayList<>()).add(item);
            }
        }
        for (var group : owners.values()) {
            if (group.size() > 1) {
                for (var item : group) {
                    issues.add(new Issue("Duplicate native ID. Data association is ambiguous.", item.key(), null));
                }
            }
        }
    }

    private static String matchKey(String id) {
        return UUID.matcher(id).matches() ? id.toUpperCase(Locale.ROOT) : id;
    }

    void scan(Directory directory, Path relative) {
        List<Path> names;
        try {
            names = directory.names();
        } catch (IOException e) {
            complete = false;
            issues.add(new Issue("Unable to list directory. Coverage is incomplete.", null, relative.toString()));
            return;
        }
        for (Path name : names) {
            Path path = relative.resolve(name);
            BasicFileAttributes attrs;
            try {
                attrs = directory.attributes(name);
            } catch (IOException e) {
                complete = false; // This entry might be a directory.
                record(path, null, "inaccessible", "Cannot inspect entry.");
                continue;
            }
            if (attrs.isDirectory()) {
                try (var child = directory.child(name)) {
                    scan(child, path);
                } catch (IOException e) {
                    complete = false;
                    issues.add(new Issue("Cannot open directory. Coverage is incomplete.", null, path.toString()));
                }
            } else if (attrs.isRegularFile()) {
                String access;
                try (var input = directory.read(name)) {
                    access = input.read() < 0 ? "empty" : "readable";
                } catch (IOException e) {
                    record(path, attrs.size(), "inaccessible", "Cannot read file.");
                    continue;
                }
                record(path, attrs.size(), access, null);
            } else {
                String reason = attrs.isSymbolicLink() ? "Skipped symbolic link." : "Skipped non-regular entry.";
                record(path, null, "skipped", reason);
            }
        }
    }

    private void record(Path path, Long size, String access, String reason) {
        // Enumerate paths from disk. An ID from XML is only ever a lookup key.
        List<Item> candidates = path.getNameCount() >= 4
                ? owners.getOrDefault(matchKey(path.getName(2).toString()), List.of()) : List.of();
        var keys = candidates.stream().map(Item::key).toList();
        Item owner = candidates.size() == 1 ? candidates.getFirst() : null;
        String relative = path.toString();
        if (owner != null) owner.files().add(relative);
        if (reason != null) issues.add(new Issue(reason, owner == null ? null : owner.key(), relative));

        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String format = dot > 0 && dot < name.length() - 1 ? name.substring(dot + 1) : null;
        String role = "unknown";
        if (path.getNameCount() == 3 && name.equals("docs.checksum")) role = "metadata";
        if (owner != null && path.getNameCount() == 4) role = role(name, owner.type());
        files.add(new DataFile(relative, role, format, size, access, keys));
    }

    private static String role(String name, String type) {
        if (name.equals("content.styles")) return "metadata";
        if (name.equals("notes.rtf") || name.equals("notes.txt")) return "notes";
        if (name.equals("synopsis.txt") || name.equals("synopsis.rtf")) return "synopsis";
        if (name.startsWith("content.") && type != null
                && ATTACHMENT_TYPES.contains(type.toLowerCase(Locale.ROOT))
                && ATTACHMENT_FORMATS.contains(name.substring("content.".length()))) return "attachment";
        if (name.equals("content.rtf") || name.equals("content.txt")) return "primary";
        return "unknown";
    }
}
