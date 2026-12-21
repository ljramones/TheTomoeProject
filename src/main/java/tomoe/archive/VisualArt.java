package tomoe.archive;

import com.google.gson.JsonObject;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.*;
import javax.imageio.stream.MemoryCacheImageInputStream;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.VisualBook.*;

final class VisualArt {
    static final Set<String> TYPES = Set.of("silhouette", "cloak", "layout", "light");
    static void checkRecord(JsonObject a) {
        NarrativeBook.keys(a, "file digest provenance creator uses revision");
        String file = need(a, "file");
        var path = Path.of(file);
        require(!path.isAbsolute() && path.normalize().equals(path) && !path.startsWith("..")
                        && !file.contains(":") && file.toLowerCase(Locale.ROOT).matches(".+\\.(png|jpg|jpeg)"),
                "Expected a local PNG or JPEG.");
        require(need(a, "digest").matches("[0-9a-f]{64}"), "Missing asset digest.");
        need(a, "provenance");
        need(a, "revision");
        require(Set.of("author", "screen", "colour-study").containsAll(strings(a, "uses")),
                "Unknown asset use.");
    }
    static BufferedImage image(Path root, JsonObject catalog, JsonObject a) throws Exception {
        checkRecord(a);
        Path base = Database.safePath(root.resolve(need(catalog, "assetRoot")));
        require(base.startsWith(root) && !base.equals(root), "Invalid asset root.");
        Path p = Database.safePath(base.resolve(need(a, "file")));
        require(p.startsWith(base) && Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)
                        && Files.size(p) <= 12_000_000,
                "Missing or oversized artwork.");
        byte[] data = Files.readAllBytes(p);
        require(tomoe.ArchiveSource.hash(data).equals(need(a, "digest")), "Artwork bytes changed.");
        try (var in = new MemoryCacheImageInputStream(new java.io.ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(in);
            require(readers.hasNext(), "Unsupported artwork.");
            var r = readers.next();
            try {
                require(Set.of("PNG", "JPEG").contains(r.getFormatName().toUpperCase(Locale.ROOT)),
                        "Unsupported artwork.");
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                require(w > 0 && h > 0 && w <= 4096 && h <= 4096 && (long) w * h <= 10_000_000,
                        "Artwork dimensions exceed limit.");
                var decoded = r.read(0);
                var clean = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                var g = clean.createGraphics();
                try {
                    g.setColor(java.awt.Color.WHITE);
                    g.fillRect(0, 0, w, h);
                    g.drawImage(decoded, 0, 0, null);
                } finally {
                    g.dispose();
                }
                return clean;
            } finally {
                r.dispose();
            }
        }
    }
    static void resource(String name, Path out) throws Exception {
        try (var in = Objects.requireNonNull(VisualArt.class.getResourceAsStream("/tomoe/visual/" + name))) {
            Files.copy(in, out);
        }
    }
}
