package tomoe.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;

class ProfileCliIT {
    @Test
    void profileChronologyEvidenceAndArtBoundaries() throws Exception {
        var proc = new ProcessBuilder("python3", "-B", "scripts/profile-regressions.py")
            .redirectErrorStream(true).start();
        String report = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), report);
    }
}
