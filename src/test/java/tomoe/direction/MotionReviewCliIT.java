package tomoe.direction;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

class MotionReviewCliIT {
    @Test
    void packagedMeasurementsAndOfflineReviewRules() throws Exception {
        try (var jar = new JarFile(Path.of("target/tomoe.jar").toFile())) {
            assertNotNull(jar.getEntry("tomoe/direction/MotionMeasurements.class"));
            assertNotNull(jar.getEntry("tomoe/motion/desk.js"));
        }
        var proc = new ProcessBuilder("python3", "-B", "scripts/motion-review.py", "test")
                       .redirectErrorStream(true)
                       .start();
        try {
            assertTrue(proc.waitFor(45, TimeUnit.SECONDS));
            assertEquals(0, proc.exitValue(), new String(proc.getInputStream().readAllBytes()));
        } finally {
            proc.destroyForcibly();
        }
    }
}
