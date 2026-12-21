package tomoe.archive;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RerankCliIT {
    @TempDir Path temp;
    @Test
    void packagedCliRequiresExplicitConsentAndKeepsInvalidPrivateInputOffTheConsole() throws Exception {
        var path = temp.toRealPath().resolve("demo.sqlite");
        Database.init(path, "fixture");
        var pkg = RecoveryTest.fixture(temp.toRealPath(), "Local", "{\\rtf1\\ansi Invented ferry.}");
        try (var db = Database.open(path)) {
            new Importer(db).add("A", pkg);
        }
        var cases = temp.resolve("sensitive-question");
        Files.writeString(cases, "sensitive-question and private material");
        for (var options : List.of(List.of("--arm", "mistral"), List.of("--arm", "unlisted", "--local-inference"),
                     List.<String>of())) {
            var argv = new ArrayList<>(List.of("java", "-jar", "target/tomoe.jar", "archive", "trial",
                    path.toString(), "--cases", cases.toString(), "--tokenizer",
                    temp.resolve("missing").toString(), "--out", "workfiles/reports/test-unused.json"));
            argv.addAll(options);
            var p = new ProcessBuilder(argv).redirectErrorStream(true).start();
            var message = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(2, p.waitFor());
            assertFalse(message.contains("sensitive-question"));
            if (!options.isEmpty()) assertTrue(message.contains("require trial --local-inference"));
        }
    }
}
