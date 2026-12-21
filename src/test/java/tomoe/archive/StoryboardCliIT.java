package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class StoryboardCliIT {
    @Test
    void assembleSourceBoundScreeningsAndRejectStaleEdits() throws Exception {
        var process = new ProcessBuilder("python3", "-B", "scripts/storyboard-regressions.py")
                          .redirectErrorStream(true)
                          .start();
        String log = new String(process.getInputStream().readAllBytes());
        assertEquals(0, process.waitFor(), log);
        assertTrue(log.contains("Storyboard clock, disclosure and revocation regressions passed."));
    }
}
