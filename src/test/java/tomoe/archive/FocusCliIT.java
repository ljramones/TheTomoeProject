package tomoe.archive;
import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
class FocusCliIT {
    @TempDir Path temp;
    String run(int exit, String... args) throws Exception {
        var cmd =
                new ArrayList<>(List.of("java", "-jar", Path.of("target/tomoe.jar").toAbsolutePath().toString()));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(temp.toFile()).redirectErrorStream(true).start();
        String s = new String(p.getInputStream().readAllBytes());
        assertEquals(exit, p.waitFor(), s);
        return s;
    }
    @Test
    void reportReopensWithoutAModelAndFreshRunsAreIsolated() throws Exception {
        var dir = temp.toRealPath().resolve("workfiles/reports/demo");
        Files.createDirectories(dir);
        String db = dir.resolve("trial.sqlite").toString();
        run(0, "archive", "init", db, "--universe", "fixture");
        run(0, "focus", db, "init");
        run(2, "focus", db, "run", "dev", "mistral");
        run(0, "focus", db, "run", "held", "java");
        assertTrue(run(0, "focus", db, "run", "held", "java").contains("\"cacheHits\":24"));
        var out = dir.resolve("read");
        run(0, "focus", db, "report", "study", out.toString());
        assertEquals(0,
                JsonParser.parseString(Files.readString(out.resolve("literary.json")))
                        .getAsJsonObject()
                        .getAsJsonArray("answers")
                        .size());
        assertTrue(Files.readString(out.resolve("technical.md")).contains("mentions / java"));
        run(2, "focus", db, "report", "study", out.toString());
        run(2, "lore", "blind", db, dir.resolve("score.html").toString());
        assertFalse(Files.exists(dir.resolve("score.html")));
    }
}
