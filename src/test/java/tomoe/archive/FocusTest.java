package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;
import com.google.gson.*;
import java.net.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FocusTest {
    @TempDir Path temp;
    final Window w = new Window("synthetic", "occ", "Fixture", "invented", 1, 1,
            List.of(new Block("P1", 1, "Dena greeted Dena.", true)), "[]", List.of());
    JsonObject mention(int offset) {
        return FocusReport.object("kind", "person", "subject", "Dena", "value", "", "qualifiers", Map.of(),
                "evidence", List.of(fields("id", "P1", "quote", "Dena", "offset", offset)));
    }
    FocusEvidence.Ledger parse(JsonObject... facts) {
        return FocusEvidence.parse(w, JSON.toJson(fields("facts", List.of(facts))), false, "mentions");
    }
    @Test
    void preservesRepeatedPositionsAndReconcilesEveryParseableCandidate() {
        var amb = mention(0);
        amb.getAsJsonArray("evidence").get(0).getAsJsonObject().remove("offset");
        var batch = parse(mention(0), mention(13), mention(13), amb);
        assertEquals(List.of("accepted", "accepted", "duplicate", "validation"),
                batch.candidates().stream().map(FocusEvidence.Candidate::stage).toList());
        assertEquals("ambiguous span", batch.candidates().getLast().reason());
        assertEquals(13, batch.candidates().get(1).accepted().evidence().getFirst().offset());
        var occurrences = batch.candidates().stream().map(FocusEvidence.Candidate::accepted)
                                  .filter(Objects::nonNull)
                                  .map(f -> FocusReport.key(new FocusReport.LocalFact("java", "mentions", "P1", f)))
                                  .distinct().count();
        assertEquals(2, occurrences);
        assertTrue(batch.candidates().stream().allMatch(c -> c.proposed() == null));
    }
    @Test
    void malformedCallsHaveNoItemCountAndCandidatesKeepFirstFailure() {
        for (String text :
                List.of("{", "null", "{\"facts\":null}", "{\"facts\":[],\"facts\":[]}", "{\"facts\":[]} tail"))
            assertEquals("unparseable", FocusEvidence.parse(w, text, false, "mentions").status());
        var missing = mention(0);
        missing.getAsJsonArray("evidence").get(0).getAsJsonObject().addProperty("quote", "absent");
        var ref = missing.deepCopy();
        ref.getAsJsonArray("evidence").get(0).getAsJsonObject().addProperty("id", "P99");
        var other = mention(0);
        other.addProperty("kind", "unsupported");
        assertEquals(List.of("missing quote", "invalid reference", "unsupported type", "invalid offset"),
                parse(missing, ref, other, mention(1))
                        .candidates()
                        .stream()
                        .map(FocusEvidence.Candidate::reason)
                        .toList());
    }
    @Test
    void missingRolesAndUnwrittenEventsDoNotTransferKnowledge() {
        var proof = List.of(new Proof("P1", "Ada may lend the bell to Lin.", 0));
        var plan = new Fact("transfer", "Ada", "bell",
                Map.of("recipient", "Lin", "account", "plan", "modality", "possible"), proof);
        assertEquals("plan", FocusAnswers.project("state", plan, false).basis());
        var report = new Fact("participated_in", "Ada", "lend", Map.of("account", "speech"), proof);
        var answer = FocusAnswers.project("speech", report, false);
        assertTrue(answer.text().contains("Speaker unknown") && answer.text().contains("listener unknown"));
        var detail = new Fact("appearance", "bell", "Ada",
                Map.of("account", "narration", "modality", "asserted", "polarity", "positive"), proof);
        assertNull(FocusAnswers.project("visible", detail, false));
        assertNotNull(FocusAnswers.project("visible", detail, true));
        assertFalse(FocusAnswers.usableRoles(
                new Fact("person", "Dena", "", Map.of(), List.of(new Proof("P1", "Dena greeted Dena.", 0)))));
    }
    @Test
    void cacheSeparatesRevisionScopeTaskSettingsDigestAndCleanPresentations() {
        var keys = new HashSet<String>();
        var base = new LocalOllama.Installation("1", "aaa", false);
        for (String split : List.of("held", "pilot"))
            for (String task : List.of("combined", "visible"))
                for (String pass : List.of("primary", "repeat", "shuffle"))
                    for (int cap : List.of(768, 1536))
                        for (String context : List.of("a", "b"))
                            for (String rev : List.of("one", "two"))
                                for (var install : List.of(base, new LocalOllama.Installation("1", "bbb", true))) {
                                    var window = new Window(rev, w.occurrence(), w.project(), w.strata(), 1, 1,
                                            w.blocks(), w.labels(), w.hints());
                                    assertTrue(keys.add(FocusCommand.cacheKey(split, "case", window, context,
                                            "inkling", task, pass, FocusEvidence.prompt(task),
                                            FocusEvidence.format(task), install, cap)));
                                }
    }
    @Test
    void outageIsACallFailureWithoutProposedFacts() throws Exception {
        int port;
        try (var unused = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = unused.getLocalPort();
        }
        try (var endpoint = new LocalOllama(port, Duration.ofMillis(500))) {
            var output = LoreModel.call(endpoint, LocalOllama.Model.mistral,
                    new LocalOllama.Installation("test", "digest", false), input(w, false), false,
                    FocusEvidence.prompt("speech"), FocusEvidence.format("speech"), 768);
            assertNotEquals("completed", output.status());
            assertNull(output.content());
        }
    }
    @Test
    void rollbackAndStaleOrRestrictedWindowsStayOutsideTheStudy() throws Exception {
        Path dir = temp.toRealPath(), file = dir.resolve("archive.sqlite");
        Database.init(file, "invented");
        try (var db = Database.open(file)) {
            var pkg = RecoveryTest.fixture(dir, "Book Two", "{\\rtf1 test}");
            new Importer(db).add("B", pkg);
            // This synthetic binder starts as research. Build an explicit manuscript occurrence for this test.
            db.update("update revision set branch='manuscript'");
            var r = db.rows("select * from current_file").getFirst();
            var block = new Block("P1", 1,
                    Retrieval.readable(db.scalar("select raw from paragraph where n=1").toString()), true);
            var window = new Window(str(r, "revision"), str(r, "occurrence"), "B", "manuscript", 1, 1,
                    List.of(block), LoreStore.labels(db, str(r, "occurrence")), List.of());
            assertTrue(FocusStudy.allowed(db, window));
            assertThrows(Exception.class, () -> db.transaction(true, () -> {
                FocusStudy.init(db);
                throw new IllegalStateException();
            }));
            assertEquals(0, db.number("select count(*) from sqlite_master where name='focus_window'"));
            db.update("insert into label values(?,?)", window.occurrence(), "authorial-knowledge");
            assertFalse(FocusStudy.allowed(db, window));
            db.update("delete from label");
            db.update("update occurrence set present=0");
            assertFalse(FocusStudy.allowed(db, window));
        }
    }
    @Test
    void recordsFailedAndValidCallsOnceAndResumesFromValidatedCache() throws Exception {
        Path file = temp.toRealPath().resolve("trial.sqlite");
        Database.init(file, "invented");
        var server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var model = LocalOllama.Model.inkling;
        String digest = model.prefix + "0".repeat(64 - model.prefix.length());
        server.createContext("/api/", e -> {
            Object result = switch (e.getRequestURI().getPath()) {
                case "/api/tags", "/api/ps" ->
                    fields("models", List.of(fields("name", model.tag, "digest", digest)));
                case "/api/version" -> fields("version", "fixture");
                case "/api/chat" -> {
                    int n = calls.incrementAndGet();
                    yield fields("model", model.tag, "done", true, "done_reason", n == 1 ? "length" : "stop",
                            "load_duration", 0, "eval_count", 15, "prompt_eval_count", 43, "message",
                            fields("content", n == 2 ? "broken" : "{\"facts\":[]}"));
                }
                default -> Map.of();
            };
            byte[] bytes = JSON.toJson(result).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            e.sendResponseHeaders(200, bytes.length);
            try (var body = e.getResponseBody()) {
                body.write(bytes);
            }
        });
        server.start();
        Files.createDirectories(Path.of("workfiles/reports"));
        try (var local = new LocalOllama(server.getAddress().getPort(), Duration.ofSeconds(2));
                var db = Database.open(file)) {
            FocusStudy.init(db);
            FocusCommand.runSplit(db, "dev", "inkling", local);
            FocusCommand.runSplit(db, "dev", "inkling", local);
            assertEquals(9, calls.get());
            assertEquals(9, db.number("select count(*) from focus_run"));
            assertEquals(
                    2, db.number("select count(*) from focus_run where json_extract(result,'$.emitted') is null"));
            assertEquals(7, db.number("select count(*) from focus_run where json_extract(result,'$.emitted')=0"));
        } finally {
            server.stop(0);
        }
    }
    @Test
    void discardedProposalsAndFailedCallsDoNotEarnCorrectAbstentions() throws Exception {
        var c = FocusStudy.fixtures()
                        .asList()
                        .stream()
                        .map(JsonElement::getAsJsonObject)
                        .filter(x -> x.get("id").getAsString().equals("question"))
                        .findFirst()
                        .orElseThrow();
        var rejected = new FocusEvidence.Candidate("observation", "validation", "invalid roles", null, null);
        for (var run : List.of(FocusReport.object("stage", "parsed", "candidates", List.of(rejected)),
                     FocusReport.object("stage", "unavailable", "candidates", List.of()))) {
            var t = new FocusMetrics.Tally();
            FocusMetrics.score(c, "speech", run, t, new ArrayList<>(), "test");
            assertEquals(0, t.abstained);
            assertEquals(0, t.complete);
        }
    }
}
