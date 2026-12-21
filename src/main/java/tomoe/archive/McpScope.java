package tomoe.archive;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.NarrativeBook.*;

/** One immutable database and an operator-owned release policy per process. */
final class McpScope implements AutoCloseable {
    static final Set<String> ALL =
            Set.of("status", "search", "passage", "context", "graph", "narrative", "review");
    static void check(boolean ok) {
        if (!ok)
            throw new IllegalArgumentException("Unavailable");
    }
    static JsonObject obj(Object value) {
        return JSON.toJsonTree(value).getAsJsonObject();
    }
    static JsonObject read(Path path) throws Exception {
        if (Files.size(path) > 64 * 1024 * 1024)
            throw new IllegalArgumentException();
        return ContinuityCommand.read(path);
    }
    final JsonObject config;
    final Path root;
    final Database db;
    final String digest;
    final Map<String, Object> stamp;
    final boolean director;
    final Set<String> caps;
    final Map<String, String> projects = new LinkedHashMap<>();
    final Set<String> revisions = new HashSet<>();
    final int maxPage, maxBytes, maxTokens, neighbors;
    final Map<String, String> issued = new HashMap<>(), reverse = new HashMap<>();
    TokenCounter tokens;
    final Map<String, McpReview> reviews = new LinkedHashMap<>();
    EntityGraph graph;
    McpScope(Path file) throws Exception {
        check(file.isAbsolute());
        file = Database.safePath(file);
        var attrs = Files.readAttributes(file, PosixFileAttributes.class);
        check(attrs.isRegularFile() && attrs.owner().getName().equals(System.getProperty("user.name"))
                && !attrs.permissions().contains(PosixFilePermission.GROUP_WRITE)
                && !attrs.permissions().contains(PosixFilePermission.OTHERS_WRITE));
        root = file.getParent();
        check(Files.size(file) <= 4 * 1024 * 1024);
        String body = Files.readString(file);
        try (var reader = new com.google.gson.stream.JsonReader(new java.io.StringReader(body))) {
            reader.setStrictness(Strictness.STRICT);
            LoreFacts.checkKeys(reader, 0);
            check(reader.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT);
        }
        config = JsonParser.parseString(body).getAsJsonObject();
        keys(config,
                "archive sha256 universe projects audience capabilities tokenizer telling placements placement "
                        + "thread reviews limits");
        director = choice(config, "audience", "author director").equals("director");
        var list = strings(config, "capabilities");
        caps = new LinkedHashSet<>(list);
        check(caps.size() == list.size() && caps.contains("status") && ALL.containsAll(caps));
        if (director)
            check(Set.of("status", "narrative").containsAll(caps) && !config.has("reviews")
                    && !config.has("placements") && !config.has("tokenizer") && !config.has("thread"));
        if (caps.contains("narrative")) {
            need(config, "telling");
            if (director)
                need(config, "placement");
            else {
                check(!config.has("placement") && config.has("placements"));
                var placements = config.getAsJsonObject("placements");
                check(!placements.isEmpty());
                for (String key : placements.keySet()) {
                    check(key.matches("[A-Za-z0-9 _-]{1,60}"));
                    need(placements, key);
                }
            }
        }
        for (var e : config.getAsJsonObject("projects").entrySet()) {
            check(e.getKey().matches("[A-Za-z0-9_-]{1,48}"));
            projects.put(e.getKey(), need(config.getAsJsonObject("projects"), e.getKey()));
        }
        check(!projects.isEmpty() && new HashSet<>(projects.values()).size() == projects.size());
        var limits = config.has("limits") ? config.getAsJsonObject("limits") : new JsonObject();
        keys(limits, "page bytes tokens neighbors");
        maxPage = limit(limits, "page", 25, 1, 25);
        maxBytes = limit(limits, "bytes", 65536, 1024, 65536);
        maxTokens = limit(limits, "tokens", 8000, 1, 8000);
        neighbors = limit(limits, "neighbors", 2, 0, 2);
        Path path = path(need(config, "archive"));
        digest = need(config, "sha256");
        stamp = stamp(path);
        check(digest.equals(EditorialPacket.fileHash(path)));
        db = Database.snapshot(path);
        try {
            check(need(config, "universe").equals(db.scalar("select uuid from archive")));
            for (String alias : projects.values())
                check(db.number("select count(*) from project where alias=?", alias) == 1);
            // 004A intentionally preserves old revision identities for unaffected files.
            check(db.number("select count(*) from current_file where version not in (?,?)",
                          tomoe.ArchiveSource.VERSION, tomoe.ArchiveSource.LEGACY)
                    == 0);
            check(db.number("select count(*) from current_file where version=? and format='rtf' and status in "
                                  + "('failed','ambiguous','unsupported')",
                          tomoe.ArchiveSource.LEGACY)
                    == 0);
            for (var r : db.rows("select revision from current_file f where " + ContinuitySource.ACCESS
                                 + " and alias in(select value from json_each(?))",
                         JSON.toJson(projects.values())))
                revisions.add(str(r, "revision"));
            if (caps.contains("context") && config.has("tokenizer"))
                try {
                    tokens = BurrCounter.open(path(need(config, "tokenizer")));
                } catch (Exception unavailable) {
                    tokens = null;
                }
            if (tokens == null)
                caps.remove("context");
            if (!ContinuityRecords.exists(db, "graph_decision"))
                caps.remove("graph");
            if (!ContinuityRecords.exists(db, "narrative_change"))
                caps.remove("narrative");
            if (caps.contains("review"))
                for (var r : objects(config, "reviews")) {
                    String label = need(r, "label");
                    check(label.matches("[a-zA-Z0-9 _-]{1,60}") && !reviews.containsKey(label));
                    try {
                        reviews.put(label, new McpReview(this, r));
                    } catch (Exception unavailable) { /* Withhold unsafe or stale aggregates. */
                    }
                }
            if (reviews.isEmpty())
                caps.remove("review");
            current();
        } catch (Exception e) {
            close();
            throw e;
        }
    }
    static int limit(JsonObject q, String key, int fallback, int min, int max) {
        int n = q.has(key) ? integer(q, key) : fallback;
        check(n >= min && n <= max);
        return n;
    }
    Path path(String file) throws Exception {
        return Database.safePath(root.resolve(file));
    }
    static Map<String, Object> stamp(Path p) throws Exception {
        return Files.readAttributes(p, "unix:ino,dev,ctime,size");
    }
    void current() throws Exception {
        check(stamp.equals(stamp(db.path)));
        for (String suffix : List.of("-wal", "-shm", "-journal"))
            check(!Files.exists(Path.of(db.path + suffix), LinkOption.NOFOLLOW_LINKS));
    }
    boolean permitted(String ref) {
        int i = ref.indexOf(':');
        return i > 0 && revisions.contains(ref.substring(0, i));
    }
    String expose(String kind, String key) {
        String composite = kind + "\n" + key;
        return reverse.computeIfAbsent(composite, k -> {
            check(issued.size() < 50000);
            String id = UUID.randomUUID().toString();
            issued.put(id, k);
            return id;
        });
    }
    private static final Set<String> RENEWABLE_HANDLES = Set.of("passage", "review passage", "review", "placement");

    /** Keep only references intended for follow-up reads in this same immutable operator scope. */
    void renewHostedExchange() {
        issued.entrySet().removeIf(entry -> {
            String key = entry.getValue();
            String kind = key.substring(0, key.indexOf('\n'));
            if (RENEWABLE_HANDLES.contains(kind))
                return false;
            reverse.remove(key);
            return true;
        });
    }
    String resolve(String kind, String id) {
        String key = issued.get(id);
        check(key != null && key.startsWith(kind + "\n"));
        return key.substring(kind.length() + 1);
    }
    String citation(String ref) {
        check(permitted(ref));
        return expose("passage", ref);
    }
    String project(String alias) {
        return projects.entrySet()
                .stream()
                .filter(e -> e.getValue().equals(alias))
                .findFirst()
                .orElseThrow()
                .getKey();
    }
    Map<String, Object> page(List<?> rows, JsonObject args, String call) {
        return page(rows, args, call, java.util.function.Function.identity());
    }
    <T> Map<String, Object> page(
            List<T> rows, JsonObject args, String call, java.util.function.Function<T, ?> present) {
        var identity = args.deepCopy();
        identity.remove("limit");
        identity.remove("cursor");
        String prefix = LoreStore.hash(call + new TreeMap<>(identity.asMap())) + ":";
        int start = 0;
        if (args.has("cursor")) {
            String key = resolve("page", need(args, "cursor"));
            check(key.startsWith(prefix));
            start = Integer.parseInt(key.substring(prefix.length()));
        }
        int n = limit(args, "limit", Math.min(maxPage, 10), 1, maxPage);
        check(start <= rows.size());
        int end = Math.min(rows.size(), start + n);
        return fields("total", rows.size(), "rows", rows.subList(start, end).stream().map(present).toList(),
                "next", end < rows.size() ? expose("page", prefix + end) : null);
    }
    EntityGraph graph() throws Exception {
        if (graph == null)
            graph = new EntityGraph(db, new JsonObject(), false,
                    (w, f)
                            -> revisions.contains(w.rev()) && projects.containsValue(w.project()),
                    d
                    -> permitted(d.ref()) && strings(d.detail(), "requires").stream().allMatch(this::permitted));
        return graph;
    }
    public void close() throws Exception {
        try {
            if (tokens != null)
                tokens.close();
        } finally {
            db.close();
        }
    }
}
