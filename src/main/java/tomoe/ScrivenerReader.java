package tomoe;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static tomoe.Inventory.Issue;

record ScrivenerReader(Path root, Path selectedBinder) {
    private static final Path DATA = Path.of("Files/Data");

    static ScrivenerReader locate(Path input) throws ScanFailure {
        Path absolute = input.toAbsolutePath();
        Path leaf = absolute.normalize().getFileName();
        if (leaf == null) throw new ScanFailure("Expected a .scriv package or a .scrivx file.");
        String name = leaf.toString().toLowerCase(Locale.ROOT);
        boolean explicit = name.endsWith(".scrivx");
        if (!explicit && !name.endsWith(".scriv")) {
            throw new ScanFailure("Expected a .scriv package or a .scrivx file.");
        }
        Path root = explicit ? absolute.getParent() : absolute;
        return new ScrivenerReader(root, explicit ? absolute.getFileName() : null);
    }

    static Inventory read(Path input) throws ScanFailure {
        var reader = locate(input);
        try (var pkg = Directory.open(reader.root())) {
            return reader.inventory(pkg);
        } catch (IOException e) {
            throw new ScanFailure("Cannot read the selected project or binder. Check the path, permissions, "
                    + "and that the path contains no symbolic links.");
        }
    }

    Inventory inventory(Directory pkg) throws ScanFailure, IOException {
        return scan(pkg).inventory();
    }

    record Scan(Inventory inventory, boolean complete) {}

    Scan scan(Directory pkg) throws ScanFailure, IOException {
        var issues = new ArrayList<Issue>();
        Path xml = selectedBinder == null ? selectBinder(pkg, issues) : selectedBinder;
        if (!pkg.attributes(xml).isRegularFile()) {
            throw new ScanFailure("Selected binder must be a regular, non-symlink file.");
        }
        Binder binder;
        try (var in = pkg.read(xml)) {
            binder = Binder.read(in, xml.toString(), issues);
        }
        var scanner = new DataScanner(binder.items(), issues);
        boolean dataPresent = scanData(pkg, scanner, issues);
        Path packageName = root.normalize().getFileName();
        String displayName = packageName == null ? xml.toString() :
                packageName.toString().replaceFirst("(?i)\\.scriv$", "");
        var project = new Inventory.Project(displayName, xml.toString(),
                "Binder hierarchy and Files/Data/ only", binder.version(), binder.creator());
        return new Scan(Inventory.assemble(project, binder.items(), scanner.files, issues),
                binder.complete() && dataPresent && scanner.complete);
    }

    private static boolean scanData(Directory pkg, DataScanner scanner, List<Issue> issues)
            throws IOException, ScanFailure {
        try (var files = openDirectory(pkg, Path.of("Files"), issues)) {
            if (files == null) return false;
            try (var data = openDirectory(files, DATA, issues)) {
                if (data == null) return false;
                scanner.scan(data, DATA);
                return true;
            }
        }
    }

    private static Directory openDirectory(Directory parent, Path relative, List<Issue> issues) throws ScanFailure {
        Path name = relative.getFileName();
        String reason;
        try {
            BasicFileAttributes attrs = parent.attributes(name);
            if (attrs.isDirectory()) return parent.child(name);
            reason = attrs.isSymbolicLink() ? "Skipped symbolic link where a directory was expected."
                    : "Expected a directory here.";
        } catch (NoSuchFileException e) {
            if (relative.equals(DATA) && hasLegacyDocs(parent)) {
                throw new ScanFailure("Unsupported legacy Files/Docs layout. Expected Files/Data.");
            }
            reason = "Directory missing.";
        } catch (IOException e) {
            reason = "Cannot inspect or open directory.";
        }
        issues.add(new Issue(reason, null, relative.toString()));
        return null;
    }

    private static boolean hasLegacyDocs(Directory files) {
        try {
            return files.attributes(Path.of("Docs")).isDirectory();
        } catch (IOException ignored) {
            return false;
        }
    }

    private static Path selectBinder(Directory pkg, List<Issue> issues) throws IOException, ScanFailure {
        var candidates = new ArrayList<Path>();
        for (Path name : pkg.names()) {
            if (!name.toString().toLowerCase(Locale.ROOT).endsWith(".scrivx")) continue;
            if (pkg.attributes(name).isRegularFile()) candidates.add(name);
            else issues.add(new Issue("Skipped non-regular binder candidate.", null, name.toString()));
        }
        if (candidates.isEmpty()) throw new ScanFailure("No regular .scrivx binder at the package root.");
        if (candidates.size() > 1) {
            throw new ScanFailure("Multiple .scrivx files at the package root. Pass the intended "
                    + ".scrivx file explicitly. Candidates: " + candidates);
        }
        return candidates.getFirst();
    }
}
