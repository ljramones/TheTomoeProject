package tomoe;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Holds a read-only directory handle for the inventory and its lazily decoded files. */
public final class ArchiveSource implements AutoCloseable {
    public static final String LEGACY = "scrivener-rtf-003.1";
    public static final String VERSION = "scrivener-rtf-004a.1";
    private final Directory directory;
    private final Inventory inventory;
    private final Path root;

    private ArchiveSource(Directory directory, Inventory inventory, Path root) {
        this.directory = directory;
        this.inventory = inventory;
        this.root = root;
    }

    public static ArchiveSource open(Path path) throws IOException, ScanFailure {
        var reader = ScrivenerReader.locate(path);
        var directory = Directory.open(reader.root());
        try {
            var scan = reader.scan(directory);
            if (!scan.complete())
                throw new ScanFailure("Incomplete binder or data enumeration. Snapshot preserved.");
            return new ArchiveSource(directory, scan.inventory(), reader.root().toRealPath());
        } catch (IOException | ScanFailure | RuntimeException e) {
            directory.close();
            throw e;
        }
    }

    public Inventory inventory() {
        return inventory;
    }
    public Path root() {
        return root;
    }

    public record Result(String status, String reason, TextContent text) {
        private Result(Extraction.Outcome outcome) {
            this(outcome.status(), outcome.reason(), outcome.text());
        }
    }
    @FunctionalInterface
    public interface Decode {
        Result get();
    }
    public record Evidence(String fingerprint, Decode decode) {}

    public Evidence observe(Inventory.DataFile file) {
        var disposition = Extraction.classify(file);
        try {
            Path relative = Path.of(file.path());
            if (disposition != null) {
                String hash = switch (file.access()) {
                    case "readable", "empty" -> hashFile(directory, relative);
                    default -> null;
                };
                return new Evidence(hash, () -> new Result(disposition));
            }
            byte[] bytes = TextExtractor.readBytes(directory, relative);
            if (file.size() != null && file.size() != bytes.length)
                throw new ScanFailure("File size changed during import.");
            return new Evidence(hash(bytes),
                    () -> new Result(Extraction.convertText(file, () -> TextExtractor.decode(file, bytes))));
        } catch (IOException | ScanFailure e) {
            String reason = e instanceof ScanFailure ? e.getMessage()
                                                     : "Could not read inventoried file without following links.";
            return new Evidence(null, () -> new Result("failed", reason, null));
        }
    }

    private static String hashFile(Directory parent, Path relative) throws IOException {
        if (relative.getNameCount() > 1) {
            try (var child = parent.child(relative.getName(0))) {
                return hashFile(child, relative.subpath(1, relative.getNameCount()));
            }
        }
        if (!parent.attributes(relative).isRegularFile()) throw new IOException("Not a regular file");
        var digest = sha256();
        try (var input = parent.read(relative)) {
            input.transferTo(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public static String hash(byte[] bytes) {
        return HexFormat.of().formatHex(sha256().digest(bytes));
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }

    @Override
    public void close() throws IOException {
        directory.close();
    }
}
