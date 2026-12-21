package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GraphCliIT {
    @TempDir Path temp;
    @Test
    void runDocumentedFerryWorkflowAcrossProcessRestarts() throws Exception {
        var script = Path.of("scripts/ferry-graph.py").toAbsolutePath();
        var pb = new ProcessBuilder("python3", script.toString())
                         .directory(temp.toFile())
                         .redirectErrorStream(true);
        pb.environment().put("TOMOE_JAR", Path.of("target/tomoe.jar").toAbsolutePath().toString());
        var p = pb.start();
        try {
            assertTrue(p.waitFor(150, TimeUnit.SECONDS));
            String result = new String(p.getInputStream().readAllBytes()).strip();
            assertEquals(0, p.exitValue(), result);
            var score =
                    JsonParser.parseString(Files.readString(Path.of(result, "assessment.json"))).getAsJsonObject();
            assertEquals(8, score.get("candidateHits").getAsInt());
            assertEquals(5, score.get("stateChecks").getAsInt());
        } finally {
            p.destroyForcibly();
        }
    }
}
