package tomoe.archive;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.*;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.spec.*;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class McpCliIT {
    @TempDir Path temp;
    static final Path JAR = Path.of("target/tomoe.jar").toAbsolutePath();
    String script(String name, String... args) throws Exception {
        var cmd = new ArrayList<>(List.of("python3", "-B", Path.of("scripts", name).toAbsolutePath().toString()));
        cmd.addAll(List.of(args));
        var builder = new ProcessBuilder(cmd).directory(temp.toFile()).redirectErrorStream(true);
        builder.environment().put("TOMOE_JAR", JAR.toString());
        var p = builder.start();
        String result = new String(p.getInputStream().readAllBytes());
        assertEquals(0, p.waitFor(), result);
        return result.strip();
    }
    Path demo() throws Exception {
        return Path.of(script("mcp-demo.py", "--parent", temp.toRealPath().toString()));
    }
    @Test
    void authorAndDirectorWalkthroughAndPrivacyRegressions() throws Exception {
        var base = demo();
        assertTrue(script("mcp-client.py", base.toString()).contains("Keep the face obscured."));
        assertTrue(script("mcp-regressions.py").contains("passed"));
    }
    @Test
    void hostedFallbackPreservesScopedCitationsAcrossInvocations() throws Exception {
        assertTrue(script("mcp-hosted-regressions.py").contains("Hosted lifecycle regressions passed."));
    }
    @Test
    void twoChapterReaderScopesEveryResultAndRetiresReferences() throws Exception {
        assertTrue(script("reader-regressions.py").contains("Two-chapter reader regressions passed."));
    }
    @Test
    void creativeStudioFollowsScopedEditionsAcrossHostedExchanges() throws Exception {
        assertTrue(script("studio-regressions.py").contains("Creative Studio packaged regressions passed."));
    }
    @Test
    void busyChildRefusesRenewalAndLateCancellationCannotCancelAReusedId() throws Exception {
        try (var scope = new McpScope(demo().resolve("director.json"))) {
            var bytes = new ByteArrayOutputStream();
            var server = new McpStdio(scope, new PrintStream(bytes), new HostedExchange());
            var init = JsonParser.parseString("""
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
                     "capabilities":{},"clientInfo":{"name":"fixture","version":"1"}}}
                    """).getAsJsonObject();
            var initialized = ContinuityCommand.object("jsonrpc", "2.0", "method", "notifications/initialized");
            var status = JsonParser.parseString("""
                    {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"tomoe_status"}}
                    """).getAsJsonObject();
            var cancel = JsonParser.parseString("""
                    {"jsonrpc":"2.0","method":"notifications/cancelled","params":{"requestId":2}}
                    """).getAsJsonObject();
            try {
                for (int exchange = 0; exchange < 2; exchange++) {
                    server.receive(init);
                    server.receive(initialized);
                    bytes.reset();
                    // Hold the dispatcher lock so the call is active but the worker cannot finish it yet.
                    synchronized (server) {
                        server.receive(status);
                        assertThrows(IllegalArgumentException.class, () -> server.receive(init));
                        server.receive(cancel);
                    }
                    server.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
                    if (exchange == 0) {
                        assertEquals(0, bytes.size());
                    } else {
                        var response = JsonParser.parseString(bytes.toString()).getAsJsonObject();
                        assertEquals("director", response.getAsJsonObject("result")
                                .getAsJsonObject("structuredContent").get("audience").getAsString());
                    }
                }
            } finally {
                server.worker.shutdownNow();
            }
        }
    }
    @Test
    void exhaustedCancellationLedgerRefusesUntrackedIds() {
        var exchange = new HostedExchange();
        for (int id = 0; id < 4096; id++)
            assertTrue(exchange.cancellable(new JsonPrimitive(id)));
        exchange.renew();
        assertFalse(exchange.cancellable(new JsonPrimitive(0)));
        assertFalse(exchange.cancellable(new JsonPrimitive(4096)));
    }
    @Test
    void interactiveAssistantCitationsStayBoundAcrossTurnsAndRestarts() throws Exception {
        assertTrue(script("assistant-regressions.py").contains("checks passed"));
    }
    @Test
    void visualBookRevisionsCitationsAndRestrictedEditions() throws Exception {
        assertTrue(script("visual-bible-regressions.py").contains("checks passed"));
    }
    @Test
    void officialSdkNegotiatesListsToolsAndReadsTheFixedBrief() throws Exception {
        var base = demo();
        var params = ServerParameters.builder("java")
                             .args("-jar", JAR.toString(), "mcp", "serve", "--config",
                                     base.resolve("director.json").toString())
                             .build();
        var transport = new StdioClientTransport(params, McpJsonDefaults.getMapper()) {
            // The stock 1.x stdio transport announces 2024-11-05. The 1.1.5 schema/client
            // implements this revision; explicitly select it on both ends for structured tool output.
            @Override
            public List<String> protocolVersions() {
                return List.of(ProtocolVersions.MCP_2025_11_25);
            }
        };
        var client = McpClient.sync(transport).requestTimeout(Duration.ofSeconds(8)).build();
        try {
            assertEquals(McpStdio.VERSION, client.initialize().protocolVersion());
            assertEquals(Set.of("tomoe_status", "tomoe_narrative"),
                    new HashSet<>(client.listTools().tools().stream().map(McpSchema.Tool::name).toList()));
            var result = client.callTool(new McpSchema.CallToolRequest("tomoe_narrative", Map.of()));
            assertFalse(result.isError());
            assertTrue(result.structuredContent().toString().contains("Keep the face obscured."));
        } finally {
            client.closeGracefully();
        }
    }
    @Test
    void scopedResultsMatchTheExistingRankingAndExactEncoder() throws Exception {
        try (var scope = new McpScope(demo().resolve("author.json"))) {
            var tools = new McpTools(scope);
            var query = ContinuityCommand.object("query", "Highwater", "project", "Sources", "role", "primary");
            var result = McpScope.obj(tools.call("search", query));
            var expected = Retrieval.rank(scope.db, Retrieval.Query.of("Highwater"),
                    new Discovery.Filters("Sources", null, "primary", null), true);
            var matches = result.getAsJsonObject("matches");
            assertEquals(expected.groups().size(), matches.get("total").getAsInt());
            var first = matches.getAsJsonArray("rows").get(0).getAsJsonObject();
            assertEquals(expected.groups().getFirst().best().core().ref(),
                    scope.resolve("passage", first.get("reference").getAsString()));
            if (scope.tokens != null) {
                var packet = McpScope.obj(tools.call("context", query));
                assertEquals(scope.tokens.count(packet.get("markdown").getAsString()),
                        packet.get("tokens").getAsInt());
            }
        }
    }
    @Test
    void snapshotConnectionRejectsWritesAndLeavesNoSidecars() throws Exception {
        var base = demo();
        var path = base.resolve("snapshot.sqlite");
        String before = EditorialPacket.fileHash(path);
        try (var db = Database.snapshot(path)) {
            assertThrows(java.sql.SQLException.class, () -> db.update("update archive set universe='changed'"));
        }
        assertEquals(before, EditorialPacket.fileHash(path));
        for (String suffix : List.of("-wal", "-shm", "-journal"))
            assertFalse(Files.exists(Path.of(path + suffix)));
    }
}
