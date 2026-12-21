package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DirectionCliIT {
    @Test
    void inventedDirectionBindingAndRestrictedExport() throws Exception {
        var proc = new ProcessBuilder("python3", "-B", "scripts/direction-regressions.py")
                       .redirectErrorStream(true)
                       .start();
        var output = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), output);
        assertTrue(output.contains("Direction regressions passed."));
    }
}
