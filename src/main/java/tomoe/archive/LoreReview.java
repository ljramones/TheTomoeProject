package tomoe.archive;
import static tomoe.archive.Database.*;
import static tomoe.archive.LoreFacts.*;

import java.util.*;
final class LoreReview {
    static Object exportBlind(Database db, String destination) throws Exception {
        var keys = new ArrayList<Object>();
        var pages = new ArrayList<Object>();
        var random = new Random(6037);
        for (String strata : List.of("manuscript", "research", "table")) {
            var seen = new HashSet<String>();
            for (var row : db.rows("SELECT * FROM lore_window WHERE split='pilot' ORDER BY id")) {
                var w = JSON.fromJson(str(row, "spec"), Window.class);
                if (!w.strata().equals(strata) || !LoreStore.current(db, w) || !seen.add(w.project()))
                    continue;
                var groups = new ArrayList<Object>();
                var arms = new ArrayList<>(List.of("java", "inkling", "mistral", "qwen"));
                Collections.shuffle(arms, random);
                for (String arm : arms) {
                    if (db.number("SELECT count(*) FROM lore_run WHERE window=? AND arm=? AND pass='primary'",
                                row.get("id"), arm)
                            == 0)
                        continue;
                    var facts = db.rows(LoreCommand.CLAIMS + LoreCommand.LATEST
                                                  + " AND w.id=? AND r.arm=? ORDER BY c.id",
                                          row.get("id"), arm)
                                        .stream()
                                        .map(r -> JSON.fromJson(str(r, "fact"), Fact.class))
                                        .toList();
                    groups.add(facts);
                    keys.add(fields("window", row.get("id"), "set", groups.size(), "arm", arm));
                }
                pages.add(fields("window", row.get("id"), "source", w.blocks(), "sets", groups));
            }
        }
        String html = render(pages);
        var output = Database.safePath(java.nio.file.Path.of(destination));
        if (!output.startsWith(java.nio.file.Path.of("workfiles/reports").toAbsolutePath()))
            throw new IllegalArgumentException();
        var page = db.output(output);
        java.nio.file.Path key = null;
        try {
            key = db.output(page.resolveSibling(page.getFileName() + ".key.json"));
            java.nio.file.Files.writeString(key, JSON.toJson(keys));
            java.nio.file.Files.writeString(page, html);
        } catch (Exception e) {
            java.nio.file.Files.deleteIfExists(page);
            if (key != null)
                java.nio.file.Files.deleteIfExists(key);
            throw e;
        }
        return fields("privateFileWritten", true, "windows", pages.size(), "sets", keys.size());
    }
    static String render(List<?> pages) throws java.io.IOException {
        String json = JSON.toJson(pages).replace("<", "\\u003c").replace(">", "\\u003e").replace("&", "\\u0026");

        try (var template =
                        Objects.requireNonNull(LoreReview.class.getResourceAsStream("/tomoe/blind-review.html"))) {
            return new String(template.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
                    .replace("/*PRIVATE_WINDOWS*/", json);
        }
    }
}
