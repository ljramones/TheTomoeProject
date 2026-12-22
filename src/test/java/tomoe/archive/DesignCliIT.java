package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DesignCliIT {
    @Test
    void stagingMeasurementsShareTheDirectionCamera() throws Exception {
        var process =
            new ProcessBuilder("node", "scripts/design-geometry.cjs").redirectErrorStream(true).start();
        String message = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), message);
    }
    @Test
    void packagedDesignLookupPreservesSourceAndPermissionBoundaries() throws Exception {
        var proc = new ProcessBuilder("python3", "-B", "-m", "unittest", "design.regressions")
                       .directory(new java.io.File("scripts"))
                       .redirectErrorStream(true)
                       .start();
        String output = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), output);
    }
}
