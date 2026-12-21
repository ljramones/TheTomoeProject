package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NarrativeCliIT {
    @TempDir Path temp;
    @Test
    void ferryAcrossProcessRestarts() throws Exception {
        Path log = temp.resolve("demo.log");
        var builder = new ProcessBuilder(
                "python3", "-B", Path.of("scripts/ferry-narrative.py").toAbsolutePath().toString())
                              .directory(temp.toFile())
                              .redirectErrorStream(true)
                              .redirectOutput(log.toFile());
        builder.environment().put("TOMOE_JAR", Path.of("target/tomoe.jar").toAbsolutePath().toString());
        var process = builder.start();
        try {
            assertTrue(process.waitFor(240, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), () -> {
                try {
                    return Files.readString(log);
                } catch (Exception e) {
                    return "Demo failed";
                }
            });
            var demo = Path.of(Files.readString(log).strip());
            assertTrue(Files.readString(demo.resolve("director-brief.md")).contains("Keep the face obscured"));
            assertTrue(Files.readString(demo.resolve("private-comparison.md")).contains("motivating"));
        } finally {
            process.destroyForcibly();
        }
    }
}
