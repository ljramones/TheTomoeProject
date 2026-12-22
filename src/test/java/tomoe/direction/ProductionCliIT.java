package tomoe.direction;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;

class ProductionCliIT {
    @Test
    void packagedRendererAndOfflineProductionContracts() throws Exception {
        try (var jar = new JarFile(Path.of("target/tomoe.jar").toFile())) {
            assertNotNull(jar.getEntry("tomoe/direction/ProductionProxy.class"));
            assertNotNull(jar.getEntry("tomoe/production/index.html"));
        }
        var process = new ProcessBuilder("python3", "-B", "scripts/production-demo.py", "test")
                          .redirectErrorStream(true)
                          .start();
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS), "Local production checks timed out");
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes()));
        } finally {
            process.destroyForcibly();
        }
    }
}
