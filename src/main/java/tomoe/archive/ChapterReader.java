package tomoe.archive;

import static tomoe.archive.Database.fields;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.McpScope.check;
import static tomoe.archive.Retrieval.*;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** A closed two-source edition. The protocol process never opens an archive or a source map. */
public final class ChapterReader implements AutoCloseable {
    record Part(String source, int paragraph, int part, String reference, String text) {
        Map<String, Object> locator() {
            return fields("source", source, "paragraph", paragraph, "part", part, "reference", reference);
        }
    }
    final Path lease;
    final byte[] issued;
    final ProcessHandle supervisor;
    final Map<Path, String> pins = new LinkedHashMap<>();
    final Map<String, String> next = new HashMap<>(), previous = new HashMap<>();
    final Map<String, Part> references = new LinkedHashMap<>();
    final List<Map<String, Object>> boundaries = new ArrayList<>();
    final Set<String> chapters = new LinkedHashSet<>();
    final BurrCounter counter;

    ChapterReader(Path lease) throws Exception {
        this.lease = lease;
        issued = Files.readAllBytes(lease);
        var grant = JsonParser.parseString(new String(issued, java.nio.charset.StandardCharsets.UTF_8))
                        .getAsJsonObject();
        long pid = grant.get("supervisor").getAsLong();
        var ancestor = ProcessHandle.current().parent();
        while (ancestor.isPresent() && ancestor.get().pid() != pid) ancestor = ancestor.get().parent();
        supervisor = ancestor.orElseThrow();
        for (var pin : grant.getAsJsonObject("pins").entrySet())
            pins.put(Path.of(pin.getKey()), pin.getValue().getAsString());
        current();
        var dataset = lease.resolveSibling("edition.json");
        check(pins.containsKey(dataset));
        var bytes = Files.readAllBytes(dataset);
        check(tomoe.ArchiveSource.hash(bytes).equals(pins.get(dataset)));
        var data = JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8))
                       .getAsJsonObject();
        check(data.keySet().equals(Set.of("edition", "chapters")));
        String edition = need(data, "edition");
        check(edition.matches("[A-F0-9]{12}"));
        var pair = data.getAsJsonArray("chapters");
        check(pair.size() == 2);
        for (int i = 0; i < pair.size(); i++) {
            String source = edition + "-" + (i + 1);
            chapters.add(source);
            var paragraphs = pair.get(i).getAsJsonArray();
            check(!paragraphs.isEmpty());
            Part first = null, last = null;
            for (int p = 0; p < paragraphs.size(); p++) {
                var value = paragraphs.get(p).getAsJsonPrimitive();
                check(value.isString());
                String text = value.getAsString();
                check(text.codePoints().noneMatch(c -> c >= 0xfdd0 && c <= 0xfdd2));
                int pos = 0, n = 0;
                do {
                    // Bound passage size without discarding or altering source characters.
                    int end = partEnd(text, pos);
                    Part preceding = last;
                    last =
                        new Part(source, p + 1, ++n, UUID.randomUUID().toString(), text.substring(pos, end));
                    references.put(last.reference(), last);
                    if (preceding != null) {
                        next.put(preceding.reference(), last.reference());
                        previous.put(last.reference(), preceding.reference());
                    }
                    if (first == null)
                        first = last;
                    pos = end;
                } while (pos < text.length());
            }
            boundaries.add(fields("source", source, "paragraphs", paragraphs.size(), "opening",
                first.locator(), "closing", last.locator()));
        }
        counter = grant.has("tokenizer") ? BurrCounter.open(Path.of(need(grant, "tokenizer"))) : null;
        current();
    }
    static int partEnd(String text, int pos) {
        int end = Math.min(pos + 480, text.length());
        if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1)))
            end--;
        if (end < text.length()) {
            int space = text.lastIndexOf(' ', end - 1);
            if (space > pos + 240)
                end = space + 1;
        }
        return end;
    }
    void current() throws Exception {
        check(supervisor.isAlive() && Arrays.equals(issued, Files.readAllBytes(lease)));
        for (var pin : pins.entrySet()) {
            check(Files.isRegularFile(pin.getKey(), LinkOption.NOFOLLOW_LINKS));
            try (var stream = Files.newInputStream(pin.getKey())) {
                var digest = java.security.MessageDigest.getInstance("SHA-256");
                try (var input = new java.security.DigestInputStream(stream, digest)) {
                    input.transferTo(OutputStream.nullOutputStream());
                }
                check(HexFormat.of().formatHex(digest.digest()).equals(pin.getValue()));
            }
        }
    }
    Object call(String op, JsonObject args) throws Exception {
        current();
        if ("status".equals(op))
            return fields("scope", "Only these two selected chapters in reading order.", "chapters",
                boundaries, "strictContext", counter != null);
        if ("passage".equals(op)) {
            var part = references.get(need(args, "reference"));
            check(part != null);
            var result = new LinkedHashMap<>(part.locator());
            result.put("text", part.text());
            result.put("next", next.get(part.reference()));
            result.put("previous", previous.get(part.reference()));
            return result;
        }
        String chapter = args.has("chapter") ? need(args, "chapter") : null;
        check(chapter == null || chapters.contains(chapter));
        var rows = new ArrayList<Map<String, Object>>();
        for (var p : references.values()) {
            if (chapter != null && !chapter.equals(p.source()))
                continue;
            rows.add(fields("alias", p.source(), "title", "", "path",
                String.format(Locale.ROOT, "%08d-%05d", p.paragraph(), p.part()), "occurrence", p.reference(),
                "revision", p.reference(), "branch", "manuscript", "role", "primary", "raw", p.text()));
        }
        var ranked =
            rankRows(Query.of(need(args, "query")), rows, fields("affectedFiles", 0, "inventoryWarnings", 0));
        if ("search".equals(op)) {
            // rankRows groups identical wording; keep all authorized locations as independently reachable
            // hits.
            var hits = ranked.groups()
                           .stream()
                           .flatMap(g -> g.sources().stream())
                           .map(s -> references.get(s.document().source.occurrence()).locator())
                           .distinct()
                           .toList();
            int offset = args.has("offset") ? args.get("offset").getAsInt() : 0;
            int limit = args.has("limit") ? args.get("limit").getAsInt() : 3;
            check(offset <= hits.size());
            int end = Math.min(offset + limit, hits.size());
            return fields("matches", hits.subList(offset, end), "nextOffset", end < hits.size() ? end : null,
                "summary",
                hits.isEmpty() ? "Not found in these two chapters." : "Scoped paragraph locators.");
        }
        check(op.equals("context") && counter != null);
        int budget = args.has("tokens") ? args.get("tokens").getAsInt() : 2000;
        var result =
            EvidencePacket.select(ranked, ranked.groups(), counter, budget, false, false, null, span -> {
                var p = references.get(span.document().source.occurrence());
                return p.source() + " ¶" + p.paragraph() + " part " + p.part() + " " + p.reference();
            });
        var preview = result.preview();
        return fields("packet", result.markdown(), "tokens", preview.get("tokens"), "budget", budget,
            "vocabulary", counter.identity(), "truncation",
            "Whole qualifying spans only; passages longer than 480 UTF-16 units are divided into parts.",
            "omissions", preview.get("omissions"), "summary",
            result.markdown() == null ? "No qualifying evidence within these two chapters and this budget."
                                      : "Count includes all rendered citations.");
    }
    public void close() throws IOException {
        if (counter != null)
            counter.close();
    }
    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        try {
            if (args.length == 3 && args[1].equals("tokenizer")) {
                try (var burr = BurrCounter.open(Path.of(args[2]))) {
                    check(burr.exact());
                }
                return 0;
            }
            check(args.length == 4 && args[1].equals("serve") && args[2].equals("--lease"));
            try (var reader = new ChapterReader(Path.of(args[3]).toRealPath())) {
                try (var trace = ReaderLifecycleTrace.open(reader.lease)) {
                    var transport = new McpStdio(reader, out);
                    transport.trace = trace;
                    transport.serve(in);
                }
            }
            return 0;
        } catch (Exception e) {
            err.println("Reader unavailable. Verify the local edition and launch approval.");
            return 2;
        }
    }
}
