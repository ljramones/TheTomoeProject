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
            var report = demo.resolve("desk");
            var reader = new ProcessBuilder("java", "-jar",
                    Path.of("target/tomoe.jar").toAbsolutePath().toString(), "focus",
                    demo.resolve("archive.sqlite").toString(), "report", "ferry", report.toString())
                                 .directory(temp.toFile())
                                 .start();
            assertEquals(0, reader.waitFor());
            var readout = Files.readString(report.resolve("literary.md"));
            assertTrue(readout.contains("Keep the face obscured") && readout.contains("possession persists"));
            assertFalse(readout.contains("cobalt-sparrow-private"));
            for (String filename : java.util.List.of("director.md", "director.json")) {
                String restricted = Files.readString(report.resolve(filename));
                assertTrue(restricted.contains("Keep the face obscured"));
                assertFalse(restricted.contains("Vale") || restricted.contains("cobalt-sparrow-private"));
            }
            var editorial = new ProcessBuilder("python3", "-B",
                    Path.of("scripts/continuity-ferry.py").toAbsolutePath().toString(), demo.toString())
                                    .directory(temp.toFile())
                                    .redirectErrorStream(true)
                                    .redirectOutput(log.toFile());
            editorial.environment().put("TOMOE_JAR", Path.of("target/tomoe.jar").toAbsolutePath().toString());
            var trial = editorial.start();
            try {
                assertTrue(trial.waitFor(90, TimeUnit.SECONDS));
                assertEquals(0, trial.exitValue(), Files.readString(log));
            } finally {
                trial.destroyForcibly();
            }
        } finally {
            process.destroyForcibly();
        }
    }
}
