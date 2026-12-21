package tomoe.archive;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScreenplayCliIT {
    @Test
    void offlineCutsTimingCitationsAndPlacementReleases() throws Exception {
        var proc = new ProcessBuilder("python3","-B",Path.of("scripts/screenplay-regressions.py").toString())
                .redirectErrorStream(true).start();
        String output = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), output);
        assertTrue(output.contains("Screenplay regressions passed."));
    }
}
