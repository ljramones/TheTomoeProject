package tomoe.archive;

import static tomoe.archive.Database.*;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Offline lookup over an already authorized edition. Returns only local ordinals and code-point offsets. */
public final class DesignLookup {
    public static void main(String[] args) {
        try {
            var request = JsonParser.parseReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))
                              .getAsJsonObject();
            var rows = new ArrayList<Map<String, Object>>();
            var parts = new ArrayList<List<Integer>>();
            int chapter = 0;
            for (var ch : request.getAsJsonArray("chapters")) {
                chapter++;
                int paragraph = 0;
                for (var item : ch.getAsJsonArray()) {
                    paragraph++;
                    String text = item.getAsString();
                    int pos = 0, part = 0;
                    do {
                        int end = ChapterReader.partEnd(text, pos);
                        String id = Integer.toString(parts.size());
                        parts.add(List.of(chapter, paragraph, ++part, text.codePointCount(0, pos),
                            text.codePointCount(0, end)));
                        rows.add(fields("alias", Integer.toString(chapter), "title", "", "path", id,
                            "occurrence", id, "revision", id, "branch", "manuscript", "role", "primary",
                            "raw", text.substring(pos, end)));
                        pos = end;
                    } while (pos < text.length());
                }
            }
            var hits = new ArrayList<List<Integer>>();
            for (var query : request.getAsJsonArray("queries")) {
                var ranked = Retrieval.rankRows(Retrieval.Query.of(query.getAsString()), rows, Map.of());
                hits.add(ranked.groups()
                        .stream()
                        .flatMap(g -> g.sources().stream())
                        .map(span -> Integer.parseInt(span.document().source.occurrence()))
                        .distinct()
                        .toList());
            }
            System.out.print(JSON.toJson(fields("parts", parts, "hits", hits)));
        } catch (Exception ex) {
            System.err.println("Design lookup failed.");
            System.exit(2);
        }
    }
}
