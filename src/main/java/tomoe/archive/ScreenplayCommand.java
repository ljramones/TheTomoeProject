package tomoe.archive;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import static tomoe.archive.Database.*;
import static tomoe.archive.GraphStore.need;
import static tomoe.archive.NarrativeBook.objects;
import static tomoe.archive.VisualBook.require;

/** Private adapter for episode placements, narrative projections and occurrence-bound citations. */
public final class ScreenplayCommand {
    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        try {
            require(args.length == 3, "Use screenplay seed|assess VISUAL_WORKSPACE with a version 1 request.");
            var q = JSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
            require(q.get("version").getAsInt() == 1, "Unknown screenplay request.");
            try (var visual = new VisualBook(Path.of(args[2]))) {
                var book = new NarrativeBook(visual.scope.db);
                var telling = book.get(need(q, "telling"), "telling");
                var result = new LinkedHashMap<String, Object>();
                result.put("universe", visual.universe);
                if (args[1].equals("seed")) {
                    var pins = new LinkedHashMap<String, Object>();
                    for (String id : NarrativeBook.strings(q, "beats")) {
                        var spans = new ArrayList<Object>();
                        for (var span : objects(book.get(id, "beat"), "spans"))
                            spans.add(visual.resolve(need(span, "ref")));
                        pins.put(id, spans);
                    }
                    result.put("pins", pins);
                } else {
                    require(args[1].equals("assess") && visual.universe.equals(need(q, "universe")),
                            "Choose the matching author project.");
                    result.put("current", checkSources(visual, q.getAsJsonObject("pins")));
                    if (q.has("visualScene")) {
                        String scene = need(q, "visualScene");
                        result.put("visualPlacement", visualPlacement(visual, scene));
                        if (q.has("releasedCard") && q.get("releasedCard").getAsBoolean()) {
                            var dest = java.nio.file.Files.createTempDirectory("tomoe-visual-release-").toRealPath();
                            try {
                                new VisualEdition(visual, dest).restricted(scene, true);
                                result.put("card", VisualBook.read(dest.toRealPath().resolve("scene.json")));
                            } finally {
                                try (var files = java.nio.file.Files.walk(dest)) {
                                    for (var file : files.sorted(Comparator.reverseOrder()).toList())
                                        java.nio.file.Files.delete(file);
                                }
                            }
                        }
                    }
                    var cuts = new LinkedHashMap<String, Object>();
                    for (var cut : q.getAsJsonObject("orders").entrySet()) {
                        var order = new ArrayList<JsonObject>();
                        for (var place : cut.getValue().getAsJsonArray())
                            order.add(place.getAsJsonObject());
                        var view = new NarrativeView(book, telling, order, visual.scope::permitted);
                        cuts.put(cut.getKey(), assessment(view, need(q, "thread")));
                    }
                    result.put("cuts", cuts);
                }
                visual.scope.current();
                out.println(JSON.toJson(result));
            }
            return 0;
        } catch (Exception bad) {
            err.println("Screenplay assessment unavailable. Check the telling, placements and pinned archive.");
            return 2;
        }
    }

    private static Map<String, Boolean> checkSources(VisualBook visual, JsonObject pins) throws Exception {
        var current = new LinkedHashMap<String, Boolean>();
        for (var entry : pins.entrySet()) {
            var sources = entry.getValue().getAsJsonArray();
            boolean valid = !sources.isEmpty();
            for (var pin : sources) {
                try {
                    visual.recheck(JSON.fromJson(pin, VisualBook.Citation.class));
                } catch (IllegalArgumentException stale) {
                    valid = false;
                }
            }
            current.put(entry.getKey(), valid);
        }
        return current;
    }

    private static Object visualPlacement(VisualBook visual, String name) throws Exception {
        var scene = visual.scene(name);
        var dependencies = new TreeMap<String, List<String>>();
        for (String design : VisualBook.strings(scene, "uses")) {
            String revision = visual.active(design);
            if (!revision.isEmpty())
                dependencies.put(revision, VisualBook.strings(visual.revision(revision), "depends"));
        }
        return fields("telling", need(scene, "telling"), "placement", need(scene, "placement"), "period", need(scene, "period"),
                "beat", visual.beat(scene), "designDependencies", dependencies);
    }

    private static Object assessment(NarrativeView view, String thread) throws Exception {
        var impact = new NarrativeImpact(view);
        var beats = new LinkedHashMap<String, Object>();
        var signals = new LinkedHashMap<String, Object>();
        for (var place : view.order) {
            var beat = view.beat(place);
            String id = need(place, "id");
            var intents = view.decisions.stream().filter(d -> need(d, "beat").equals(need(beat, "id"))).toList();
            var roles = beat.getAsJsonObject("roles");
            beats.put(id, fields("event", beat.get("event"), "roles", roles, "intent", intents));
            if (roles != null && roles.has("actor")) {
                var query = request("character", id, thread);
                query.addProperty("character", need(roles, "actor"));
                signals.put(id, view.query(query, false));
            }
        }
        if (!view.order.isEmpty()) {
            var query = request("audience", need(view.order.getLast(), "id"), thread);
            signals.put("first", view.query(query, true));
            signals.put("audience", view.query(query, false));
        }
        return fields("effects", impact.effects.values(), "threads", impact.coverage, "placements", beats,
                "signals", signals);
    }

    private static JsonObject request(String perspective, String placement, String thread) {
        return VisualBook.obj(fields("view", perspective, "placement", placement, "thread", thread,
                "boundary", "after", "limit", 100));
    }
}
