package tomoe;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

record Extraction(Side side, Object packageKey, Map<String, TextContent> documents) {
    record Location(int itemKey, String nativeId, List<String> binderPath, boolean trash) {}
    record Source(String id, Location location, List<Integer> candidateItemKeys, String path, String role,
                  String format, String status, String reason, boolean eligible, int paragraphs, int words) {
        String reference() {
            String binder = location == null ? "" : String.join(" / ", location.binderPath()) + " ";
            return id + " " + binder + "[" + role + "] " + path;
        }
    }
    record Side(String label, Inventory.Project project, List<Source> files, Map<String, Integer> byStatus,
                Map<String, Integer> byRole, List<Inventory.Issue> issues) {}

    static Extraction load(String label, String argument, Object otherKey) throws ScanFailure {
        try {
            var reader = ScrivenerReader.locate(Path.of(argument));
            try (var pkg = Directory.open(reader.root())) {
                Object key = pkg.attributes(Path.of(".")).fileKey();
                if (key == null) key = reader.root().toRealPath(LinkOption.NOFOLLOW_LINKS);
                if (key.equals(otherKey)) throw new ScanFailure("Both inputs resolve to the same project.");
                return extract(label, key, reader.inventory(pkg), pkg);
            }
        } catch (IOException | InvalidPathException e) {
            throw new ScanFailure(label + ": Cannot open the project or binder without following links.");
        } catch (ScanFailure e) {
            throw new ScanFailure(label + ": " + e.getMessage());
        }
    }

    private static Extraction extract(String label, Object key, Inventory inv, Directory pkg) {
        var locations = new LinkedHashMap<Integer, Location>();
        for (var item : inv.items()) {
            var parent = locations.get(item.parentKey());
            var titles = new ArrayList<String>();
            if (parent != null) titles.addAll(parent.binderPath());
            titles.add(item.title() == null || item.title().isEmpty() ? "(untitled)" : item.title());
            boolean trash = "TrashFolder".equals(item.type()) || (parent != null && parent.trash());
            locations.put(item.key(), new Location(item.key(), item.nativeId(), titles, trash));
        }
        var files = new ArrayList<Source>();
        var documents = new LinkedHashMap<String, TextContent>();
        var issues = new ArrayList<>(inv.issues());
        var counts = new LinkedHashMap<String, Integer>();
        for (var status : List.of("extracted", "empty", "excluded", "unsupported", "ambiguous", "failed")) {
            counts.put(status, 0);
        }
        var roles = new LinkedHashMap<String, Integer>();
        for (var file : inv.files()) {
            var candidates = file.candidateItemKeys();
            Location owner = candidates.size() == 1 ? locations.get(candidates.getFirst()) : null;
            String id = label + ":" + (files.size() + 1);
            var outcome = convert(pkg, file);
            var text = outcome.text();
            if (text != null) documents.put(id, text);
            boolean eligible = outcome.status().equals("extracted") && !owner.trash();
            files.add(new Source(id, owner, candidates, file.path(), file.role(), file.format(), outcome.status(),
                    outcome.reason(), eligible, text == null ? 0 : text.paragraphs().size(), text == null ? 0 : text.words()));
            counts.merge(outcome.status(), 1, Integer::sum);
            roles.merge(file.role(), 1, Integer::sum);
            if (Set.of("failed", "ambiguous", "unsupported").contains(outcome.status())) {
                issues.add(new Inventory.Issue(outcome.reason(), owner == null ? null : owner.itemKey(), file.path()));
            }
        }
        return new Extraction(new Side(label, inv.project(), files, counts, roles, issues), key, documents);
    }

    record Outcome(String status, String reason, TextContent text) {}

    private static Outcome convert(Directory pkg, Inventory.DataFile file) {
        var disposition = classify(file);
        if (disposition != null) return disposition;
        return convertText(file, () -> TextExtractor.read(pkg, file));
    }

    static Outcome classify(Inventory.DataFile file) {
        if (file.candidateItemKeys().size() > 1) {
            return new Outcome("ambiguous", "Multiple possible binder owners.", null);
        }
        if (file.access().equals("inaccessible") || file.access().equals("skipped")) {
            return new Outcome("failed", "Inventory could not access a regular file.", null);
        }
        if (file.role().equals("metadata")) return new Outcome("excluded", "Scrivener housekeeping metadata.", null);
        if (file.role().equals("attachment")) return new Outcome("excluded", "Research attachment.", null);
        if (!Set.of("primary", "notes", "synopsis").contains(file.role()) || file.candidateItemKeys().size() != 1) {
            return new Outcome("unsupported", "No supported text role with a unique binder owner.", null);
        }
        return null;
    }

    interface ReadText { TextContent get() throws IOException, ScanFailure; }

    static Outcome convertText(Inventory.DataFile file, ReadText read) {
        try {
            var text = read.get();
            if ("rtf".equals(file.format()) && text.raw().indexOf('\ufffc') >= 0) {
                if (TextContent.blankBody(text.normalized().replace("\ufffc", ""))) {
                    return new Outcome("excluded", "Inline graphic without comparable body text.", null);
                }
                return new Outcome("extracted", "Inline object positions retained; artwork excluded.", text);
            }
            return new Outcome(TextContent.blankBody(text.normalized()) ? "empty" : "extracted", null, text);
        } catch (TextExtractor.Unsupported e) {
            return new Outcome("unsupported", e.getMessage(), null);
        } catch (ScanFailure e) {
            return new Outcome("failed", e.getMessage(), null);
        } catch (IOException e) {
            return new Outcome("failed", "Could not read inventoried file without following links.", null);
        }
    }
}
