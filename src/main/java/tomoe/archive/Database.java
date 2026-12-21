package tomoe.archive;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.*;
import java.util.*;

final class Database implements AutoCloseable {
    static final Gson JSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    final Connection connection;
    final Path path;

    private Database(Path path, boolean writable) throws SQLException {
        this(path, writable, false);
    }

    private Database(Path path, boolean writable, boolean immutable) throws SQLException {
        this.path = path;
        connection = DriverManager.getConnection("jdbc:sqlite:" + path.toUri().toASCIIString()
                + (writable ? "?mode=rw"
                                : immutable ? "?mode=ro&immutable=1"
                                            : "?mode=ro"));
        try {
            execute("PRAGMA foreign_keys=ON");
            execute("PRAGMA temp_store=MEMORY");
            execute("PRAGMA busy_timeout=10000");
        } catch (SQLException e) {
            connection.close();
            throw e;
        }
    }

    static Path safePath(Path requested) throws IOException {
        Path absolute = requested.toAbsolutePath();
        Path current = absolute.getRoot();
        for (Path part : absolute) {
            if (part.toString().equals("..")) throw new IOException("Use a destination without parent traversal.");
            current = current.resolve(part);
            if (Files.isSymbolicLink(current))
                throw new IOException("Archive paths must be free of symbolic links.");
            if (part.toString().toLowerCase(Locale.ROOT).endsWith(".scriv"))
                throw new IOException("Destination inside a source package.");
            if (Files.isDirectory(current, NOFOLLOW_LINKS)) {
                try (var entries = Files.newDirectoryStream(current,
                             p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".scrivx"))) {
                    if (entries.iterator().hasNext())
                        throw new IOException("Destination inside a binder directory.");
                }
            }
        }
        String name = absolute.normalize().getFileName() == null
                ? ""
                : absolute.normalize().getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith("-journal") || name.endsWith("-wal") || name.endsWith("-shm"))
            throw new IOException("SQLite sidecar names are reserved.");
        return absolute.normalize();
    }

    private static void regular(Path path) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)
                || (int) Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) != 1)
            throw new IOException("Expected a regular, unlinked archive file.");
    }

    private static void sidecars(Path path) throws IOException {
        for (String suffix : List.of("-wal", "-shm", "-journal")) {
            Path side = path.resolveSibling(path.getFileName() + suffix);
            if (Files.exists(side, NOFOLLOW_LINKS)) regular(side);
        }
    }

    static Path reserve(Path destination) throws IOException {
        Path file = safePath(destination);
        Files.createDirectories(file.getParent());
        for (String suffix : List.of("-wal", "-shm", "-journal"))
            if (Files.exists(file.resolveSibling(file.getFileName() + suffix), NOFOLLOW_LINKS))
                throw new IOException("Destination already has SQLite sidecar files.");
        return Files.createFile(
                file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    }

    static Database open(Path requested) throws Exception {
        return open(requested, true);
    }

    static Database open(Path requested, boolean writable) throws Exception {
        Path path = safePath(requested);
        regular(path);
        sidecars(path);
        Database db = new Database(path, writable);
        try {
            if (db.number("PRAGMA user_version") != 1 || db.number("SELECT count(*) FROM archive") != 1)
                throw new SQLException("Unsupported archive schema.");
            return db;
        } catch (Exception e) {
            db.close();
            throw e;
        }
    }

    static Database snapshot(Path source) throws Exception {
        Path path = safePath(source);
        regular(path);
        for (String suffix : List.of("-wal", "-shm", "-journal"))
            if (Files.exists(Path.of(path + suffix), NOFOLLOW_LINKS))
                throw new IOException("Standalone backup required");
        try (var input = Files.newInputStream(path)) {
            byte[] header = input.readNBytes(20);
            if (header.length != 20 || header[18] != 1 || header[19] != 1)
                throw new IOException("Standalone rollback-format backup required");
        }
        var db = new Database(path, false, true);
        try {
            db.execute("PRAGMA query_only=ON");
            if (db.number("PRAGMA user_version") != 1 || db.number("select count(*) from archive") != 1
                    || !"ok".equals(db.scalar("PRAGMA quick_check"))
                    || !db.rows("PRAGMA foreign_key_check").isEmpty())
                throw new IOException("Unsupported snapshot");
            return db;
        } catch (Exception e) {
            db.close();
            throw e;
        }
    }

    static void init(Path destination, String universe) throws Exception {
        if (universe.isBlank())
            throw new IllegalArgumentException("Supply a universe name.");
        Path file = reserve(destination);
        try (var db = new Database(file, true)) {
            db.transaction(true, () -> {
                try (var schema = Database.class.getResourceAsStream("001.sql")) {
                    if (schema == null) throw new IOException("Missing archive schema.");
                    String sql = new String(schema.readAllBytes(), StandardCharsets.UTF_8);
                    for (String statement : sql.split(";"))
                        if (!statement.isBlank()) db.execute(statement);
                }
                db.update("INSERT INTO archive VALUES(?,?)", universe, id("a"));
                return null;
            });
        } catch (Exception e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    Path output(Path destination) throws Exception {
        Path safe = safePath(destination);
        for (var row : rows("SELECT root FROM project")) {
            if (safe.startsWith(Path.of(str(row, "root"))))
                throw new IOException("Destination inside a registered source.");
        }
        return reserve(safe);
    }

    void backup(Path destination) throws Exception {
        Path file = output(destination);
        try {
            update("VACUUM INTO ?", file.toString());
            try (var copy = open(file, false)) {
                if (!"ok".equals(copy.scalar("PRAGMA integrity_check"))
                        || !copy.rows("PRAGMA foreign_key_check").isEmpty())
                    throw new SQLException("Backup integrity check failed.");
            }
        } catch (Exception e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    interface Work<T> {
        T run() throws Exception;
    }

    <T> T transaction(boolean write, Work<T> work) throws Exception {
        execute(write ? "BEGIN IMMEDIATE" : "BEGIN");
        try {
            T result = work.run();
            execute("COMMIT");
            return result;
        } catch (Exception | Error e) {
            try {
                execute("ROLLBACK");
            } catch (SQLException rollback) {
                e.addSuppressed(rollback);
            }
            throw e;
        }
    }

    void execute(String sql) throws SQLException {
        try (var st = connection.createStatement()) {
            st.execute(sql);
        }
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        var st = connection.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) st.setObject(i + 1, args[i]);
        return st;
    }

    int update(String sql, Object... args) throws SQLException {
        try (var st = prepare(sql, args)) {
            return st.executeUpdate();
        }
    }

    List<Map<String, Object>> rows(String sql, Object... args) throws SQLException {
        try (var st = prepare(sql, args); var rs = st.executeQuery()) {
            var rows = new ArrayList<Map<String, Object>>();
            var columns = rs.getMetaData();
            while (rs.next()) {
                var row = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= columns.getColumnCount(); i++)
                    row.put(columns.getColumnLabel(i), rs.getObject(i));
                rows.add(row);
            }
            return rows;
        }
    }

    Object scalar(String sql, Object... args) throws SQLException {
        try (var st = prepare(sql, args); var rs = st.executeQuery()) {
            return rs.next() ? rs.getObject(1) : null;
        }
    }

    int number(String sql, Object... args) throws SQLException {
        return ((Number) scalar(sql, args)).intValue();
    }
    static String str(Map<String, Object> row, String key) {
        return (String) row.get(key);
    }
    static String id(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
    static Map<String, Object> fields(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String) pairs[i], pairs[i + 1]);
        return result;
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
