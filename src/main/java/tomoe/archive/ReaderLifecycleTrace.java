package tomoe.archive;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.*;

/** Opt-in, fixed-vocabulary trace for the isolated invented reader. No wire values are serialized. */
final class ReaderLifecycleTrace implements AutoCloseable {
    private final PrintWriter sink;
    private final long start = System.nanoTime();
    private int events;
    int responseCode;
    String checking;
    private static final Set<String> METHODS = Set.of("initialize", "notifications/initialized",
            "notifications/cancelled", "tools/list", "tools/call", "server/discover", "ping");
    private static final Set<String> TOOLS = Set.of("tomoe_status", "tomoe_search", "tomoe_passage", "tomoe_context");

    private ReaderLifecycleTrace(Path dir) throws IOException {
        var file = Files.createTempFile(dir, "child-", ".log",
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        sink = new PrintWriter(Files.newBufferedWriter(file), true);
        event("CHILD_START");
    }

    static ReaderLifecycleTrace open(Path lease) throws IOException {
        String value = System.getProperty("tomoe.reader.syntheticTrace");
        if (value == null) return null;
        Path dir = Path.of(value).toRealPath();
        if (!lease.getParent().getFileName().toString().equals("synthetic")
                || !dir.equals(lease.getParent().resolveSibling("trace"))
                || !Files.getPosixFilePermissions(dir).equals(PosixFilePermissions.fromString("rwx------")))
            throw new IOException();
        return new ReaderLifecycleTrace(dir);
    }

    synchronized void event(String fixed) {
        if (events >= 8192) return;
        events++;
        sink.printf(Locale.ROOT, "%d %d %d %s%n", ProcessHandle.current().pid(),
                (System.nanoTime() - start) / 1_000_000, events, events == 8192 ? "TRACE_LIMIT" : fixed);
    }

    private static String type(JsonElement value) {
        if (value == null) return "absent";
        if (value.isJsonNull()) return "null";
        if (value.isJsonObject()) return "object";
        if (value.isJsonArray()) return "array";
        var primitive = value.getAsJsonPrimitive();
        if (primitive.isNumber()) return "number";
        return primitive.isString() ? "string" : "boolean";
    }

    private static String category(JsonElement value, Set<String> allowed) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return "other";
        String name = value.getAsString();
        return allowed.contains(name) ? name : "other";
    }

    void request(JsonObject q, int before, int after, Exception failure, HostedExchange hosted, boolean busy) {
        String method = category(q.get("method"), METHODS);
        var p = q.get("params");
        var params = p != null && p.isJsonObject() ? p.getAsJsonObject() : new JsonObject();
        String reason = "ACCEPTED";
        if (failure != null) {
            reason = "VALIDATION_REJECTED";
            // Only locations in these two build-pinned classes. Never serialize messages or stack traces.
            for (var frame : failure.getStackTrace()) {
                boolean offer = frame.getClassName().equals(HostedExchange.class.getName())
                        && frame.getMethodName().equals("offer");
                boolean receive = frame.getClassName().equals(McpStdio.class.getName())
                        && frame.getMethodName().equals("receive");
                if (offer || receive) {
                    reason = (offer ? "OFFER_LINE_" : "RECEIVE_LINE_") + Math.max(0, frame.getLineNumber());
                    break;
                }
            }
            if (checking != null) reason = checking;
        } else if (responseCode == -32600 && before < 2) {
            reason = before == 0 ? "REQUEST_BEFORE_READY" : "INITIALIZED_NOTIFICATION_MISSING";
        } else if (responseCode != 0) {
            reason = "REJECTED";
        } else if (method.equals("initialize")) {
            reason = before == 0 ? "INITIALIZE_ACCEPTED" : "COMPATIBLE_REINITIALIZE";
        } else if (method.equals("tools/call")) {
            reason = "DISPATCHED";
        }
        String diff = "";
        if (method.equals("initialize") && failure != null && before == 2 && hosted != null) {
            try {
                var candidate = HostedExchange.offer(params);
                var first = hosted.initialOffer;
                for (String field : List.of("protocolVersion", "clientInfo", "capabilities", "_meta"))
                    if (!Objects.equals(candidate.get(field), first.get(field))) diff += " changed-" + field;
                if (!candidate.equals(first) && diff.isEmpty()) diff = " changed-extension";
            } catch (RuntimeException invalid) {
                diff = " invalid-offer";
            }
        }
        var id = q.get("id");
        int length = id != null && id.isJsonPrimitive() ? id.getAsString().length() : 0;
        var meta = params.get("_meta");
        var version = params.get("protocolVersion");
        if (version == null && meta != null && meta.isJsonObject())
            version = meta.getAsJsonObject().get("io.modelcontextprotocol/protocolVersion");
        String shape = " id=" + type(id) + "/" + length + " meta=" + type(meta)
                + " version=" + category(version, Set.of("2025-11-25", "2026-07-28"));
        event(method + " " + category(params.get("name"), TOOLS) + " " + before + "->" + after + " "
                + responseCode + " " + reason + (busy ? " busy" : "") + diff + shape);
    }

    public void close() {
        event("STREAM_ENDED");
        sink.close();
    }
}
