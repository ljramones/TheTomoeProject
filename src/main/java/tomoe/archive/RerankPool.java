package tomoe.archive;

import static tomoe.archive.Database.fields;
import static tomoe.archive.Retrieval.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** A frozen model view. Only opaque IDs cross back from the model into selection. */
final class RerankPool {
    static final int LIMIT = 12;
    record Entry(String id, Group group, String excerpt, boolean shortened) {}
    final List<Entry> entries;

    RerankPool(List<Group> ranked, boolean diverse) {
        var choice = new LinkedHashSet<Group>();
        if (diverse) {
            var buckets = new HashSet<List<String>>();
            for (Group g : ranked) {
                var s = g.best().span().document().source;
                if (buckets.add(List.of(s.project(), s.branch(), s.role()))) choice.add(g);
                if (choice.size() == LIMIT) break;
            }
            var sources = new HashSet<String>();
            for (Group g : choice) sources.add(g.best().span().document().source.revision());
            for (Group g : ranked) {
                if (choice.size() == LIMIT) break;
                if (sources.add(g.best().span().document().source.revision())) choice.add(g);
            }
        }
        for (Group g : ranked) {
            if (choice.size() == LIMIT) break;
            choice.add(g);
        }
        var ids = List.of("K", "D", "M", "F", "R", "J", "B", "T", "H", "P", "C", "N");
        var result = new ArrayList<Entry>();
        // Preserve original relative order in the diversity experiment. Only membership changes.
        for (Group g : ranked)
            if (choice.contains(g)) {
                var c = g.best();
                String raw = readable(c.span().raw());
                String excerpt = raw;
                if (bytes(raw) > 450) {
                    String focal = readable(c.core().raw());
                    excerpt = bytes(focal) <= 275 && !focal.equals(raw)
                            ? prefix(raw, 155) + " […] " + focal
                            : prefix(raw, 220) + " […] " + suffix(focal, 180);
                }
                result.add(new Entry(ids.get(result.size()), g, excerpt, !excerpt.equals(raw)));
            }
        entries = List.copyOf(result);
    }
    static int bytes(String s) {
        return s.getBytes(StandardCharsets.UTF_8).length;
    }
    private static String prefix(String s, int cap) {
        int end = 0, used = 0;
        while (end < s.length()) {
            int cp = s.codePointAt(end);
            used += cp <= 127 ? 1 : cp <= 2047 ? 2 : cp <= 65535 ? 3 : 4;
            if (used > cap) break;
            end += Character.charCount(cp);
        }
        return s.substring(0, end);
    }
    private static String suffix(String s, int cap) {
        int start = s.length(), used = 0;
        while (start > 0) {
            int cp = s.codePointBefore(start);
            used += cp <= 127 ? 1 : cp <= 2047 ? 2 : cp <= 65535 ? 3 : 4;
            if (used > cap) break;
            start -= Character.charCount(cp);
        }
        return s.substring(start);
    }
    List<String> ids() {
        return entries.stream().map(Entry::id).toList();
    }
    List<Group> groups(List<String> ids) {
        var byId = new HashMap<String, Group>();
        for (var e : entries) byId.put(e.id, e.group);
        return ids.stream().map(byId::get).toList();
    }
    String input(String query, String task, boolean shuffle) {
        var order = new ArrayList<>(entries);
        if (shuffle && order.size() > 1) Collections.rotate(order, Math.max(1, order.size() / 2));
        var data = order.stream()
                           .map(e
                                   -> fields("id", e.id, "branch",
                                           e.group.best().span().document().source.branch(), "role",
                                           e.group.best().span().document().source.role(), "excerpt", e.excerpt))
                           .toList();
        return Database.JSON.toJson(fields("task", task, "query", query, "passages", data));
    }
}
