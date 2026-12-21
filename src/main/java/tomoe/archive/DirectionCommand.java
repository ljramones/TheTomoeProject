package tomoe.archive;

import static tomoe.archive.Database.JSON;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import tomoe.ArchiveSource;
import tomoe.direction.*;

/** Local invented rehearsal only. No additional MCP operation or provider transport. */
public final class DirectionCommand {
    static void require(boolean ok, String msg) {
        if (!ok)
            throw new IllegalArgumentException(msg);
    }
    static JsonObject read(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }
    static void write(Path p, Object value) throws IOException {
        try (var out = Files.newBufferedWriter(p, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
            JSON.toJson(CreativeStudio.Watch.sorted(JSON.toJsonTree(value)), out);
        }
    }
    static void verify(Path root, JsonObject bind, CreativeStudio studio) throws Exception {
        studio.current();
        var live = read(studio.grant);
        require(live.has("synthetic") && live.get("synthetic").getAsBoolean()
                && studio.edition.sources().isEmpty()
                && studio.editionHash.equals(bind.get("edition").getAsString()),
            "Wrong synthetic studio grant");
        require(bind.get("schema").getAsString().equals("direction-binding.v1"), "Unknown direction binding");
        var source = root.resolve(bind.get("screenplay").getAsString());
        for (var el : bind.getAsJsonArray("checks")) {
            var c = el.getAsJsonObject();
            JsonElement current = read(source.resolve(c.get("file").getAsString()));
            for (var key : c.getAsJsonArray("keys"))
                current = current.getAsJsonObject().get(key.getAsString());
            require(Objects.equals(current, c.get("value")),
                "A selected source approval, design or timing changed");
        }
        List<String> lines = new ArrayList<>();
        boolean in = false;
        for (var line : Files.readAllLines(source.resolve("draft.screenplay"))) {
            if (line.startsWith("# ") || line.startsWith("@ "))
                in = line.startsWith("# crossing |");
            if (in && !line.isBlank())
                lines.add(line.strip());
        }
        require(JSON.toJsonTree(lines).equals(bind.get("crossingLines")),
            "Selected screenplay wording or order changed");
    }
    static CreativeStudio.Row crossing(CreativeStudio studio, String cut) {
        var loc = studio.placements.get(cut + "/pS2");
        require(loc != null && loc.ep().label().equals("1"), "No scoped crossing placement");
        var row = loc.row();
        require(row.beats().contains("S2") && row.visual() != null
                && row.visual().framing().contains("Keep the face obscured."),
            "Missing visual disclosure constraint");
        require(row.visual().current().stream().anyMatch(d
                    -> "Madder red wool".equals(d.appearance())
                        && FerrySet.PALETTE.get("cloth").equalsIgnoreCase(d.swatch())),
            "Wool design changed");
        require(row.visual()
                    .current()
                    .stream()
                    .map(CreativeStudio.Design::appearance)
                    .toList()
                    .containsAll(List.of("Ferry deck and landing", "Hooded silhouette")),
            "Missing set or silhouette approval");
        return row;
    }
    static Crossing sequence(String cut, CreativeStudio.Row row, Season season, List<Crossing.Event> events) {
        var seconds = new ArrayList<Integer>();
        for (var span : row.intervals()) {
            require(span != null && span.size() == 2 && span.getFirst().equals(span.getLast()),
                "Propose timing for unresolved blocks first");
            seconds.add(span.getFirst());
        }
        return new Crossing(
            cut, row.blocks().stream().map(CreativeStudio.Block::key).toList(), seconds, season, events);
    }
    static void dryRun(Path dir, Crossing seq, JsonObject approval, CreativeStudio.Row row) throws Exception {
        require(JSON.toJsonTree(seq.season).equals(approval.get("season")),
            "Revised season needs a new shot approval");
        require(approval.get("use").getAsString().equals("restricted-local-preview")
                && approval.get("shot").getAsString().equals("A-03")
                && approval.get("revision").getAsString().equals(row.revision()),
            "No current shot approval");
        var refs = row.visual().current().stream().map(CreativeStudio.Design::designRevision).toList();
        require(JSON.toJsonTree(refs).equals(approval.get("designs")),
            "Independent shot reference approval changed");
        require(approval.get("previousFrame").isJsonNull(), "No approved adjacent frame");
        var s = seq.set(seq.clue, "Safe");
        var shot = seq.shots.get(2);
        var checks = new Crossing.Findings();
        for (int f = shot.start(); f < shot.end(); f++) seq.sample(f, seq.set(f, "Safe"), checks);
        require(checks.all().stream().noneMatch(
                    x -> x.mode().equals("Safe") && x.category().equals("Disclosure")),
            "Disclosure check failed");
        var art = FrameArt.render(s, seq.camera(seq.clue, s, "Safe"), false);
        var stats = art.separation();
        require(((Number) stats.get("visibleFacePixels")).longValue() == 0
                && ((Number) stats.get("pixels")).intValue() > 0,
            "Restricted frame failed review");
        Files.createDirectory(dir);
        art.write(dir.resolve("clue.png"));
        String prompt = "From the landing, follow a hooded passenger drifting left to right. A muted red "
            + "fold lifts in moonlight and settles. Hold the hood in silhouette from first frame "
            + "to last. Use soft brown contours and layered blue-grey distance. Keep the deck, "
            + "costume and moon direction steady. Hear the water beneath the hull.";
        var packet = new LinkedHashMap<String, Object>();
        packet.put("schema", "local-shot-preview.v1");
        packet.put("shot", "Recognition");
        packet.put("prompt", prompt);
        packet.put("seconds", (shot.end() - shot.start()) / seq.season.fps());
        packet.put("scope", "Approved synthetic local preview");
        packet.put("referenceRoles",
            Map.of("character", "Silhouette only", "environment", "Deck and landing", "composition",
                "Locally reviewed clue frame", "motion", "None supplied", "style",
                "Original local painted treatment"));
        packet.put("higgsfield",
            Map.of("capabilityRevision", "Kling 4.0 / guide updated 2026-12-15", "mapping",
                "Frames tab: 3–30 seconds; start/end frames or up to ten keyframes. Describe movement "
                    + "between frames. No frames attached.",
                "guide", "https://higgsfield.ai/creator-hub/help-center/ai-models/how-do-i-use-kling"));
        packet.put("directKling",
            Map.of("version", "unverified", "checklist",
                List.of("Confirm model and interface", "Confirm duration and frame input",
                    "Check reference rights", "Confirm audio support and re-review concealment")));
        packet.put("localControls",
            List.of("Frame intervals", "Staging and camera projection", "Direct sightline",
                "Restricted frame and palette"));
        packet.put("providerStatus",
            "Blocked for delivery. Exact camera calibration and guaranteed concealment are unverified. Text "
                + "and sound are requests only.");
        write(dir.resolve("shot.json"), packet);
        Files.writeString(dir.resolve("index.html"),
            "<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport "
                + "content='width=device-width'><title>Recognition · Local "
                + "preview</title><style>body{margin:3rem "
                + "auto;padding:1rem;max-width:48rem;background:#172628;color:#f5ecd7;font:18px/1.6 "
                + "system-ui}img{width:100%}a{color:#eec78e}</style><h1>Recognition</h1><img src=clue.png "
                + "alt='Reviewed synthetic composition'><p>" + prompt
                + "</p><p>Higgsfield / Kling 4.0 · Frames tab · " + packet.get("seconds")
                + (" seconds. Direct Kling controls require confirmation. Exact camera and concealment "
                    + "cannot be enforced by a prompt.</p><a href=shot.json>Open the capability and "
                    + "reference "
                    + "checklist</a></html>"));
    }
    record Edit(String edition, String cut, String shot, String mark, String treatment, String reason) {
        void validate(CreativeStudio studio) {
            require(studio.editionHash.equals(edition) && List.of("A", "B").contains(cut) && shot != null
                    && shot.matches("0[1-5]") && List.of("Safe", "Side mark", "Far mark").contains(mark)
                    && (mark.equals("Safe") || shot.equals("03"))
                    && List
                        .of("Painted Film", "Dark Seinen", "Midnight Sakuga", "Wet Ink", "Ember Spirit",
                            "Salt Woodcut")
                        .contains(treatment)
                    && reason != null && !reason.isBlank() && reason.length() <= 400,
                "Invalid or stale direction choice");
        }
    }
    static Map<String, Object> marks(FerrySet s) {
        return Map.of("deck", s.deck.array(), "deckFoot", s.foot.array(), "witnessEye", s.eye.array(),
            "witnessHand", s.hand.array(), "redFold", s.cloth.array());
    }
    static JsonObject shotRecord(Crossing seq, CreativeStudio.Row row, Crossing.Shot shot, Edit edit) {
        boolean selected = edit != null && edit.cut.equals(seq.cut) && edit.shot.equals(shot.id());
        String mark = selected ? edit.mark : "Safe";
        var entry = JSON.toJsonTree(shot).getAsJsonObject();
        entry.addProperty("stableId", seq.cut + "-" + shot.id());
        entry.addProperty("placement", row.key());
        entry.addProperty("sceneRevision", row.revision());
        entry.addProperty("status", selected ? "selected" : "proposed");
        var revisions = new TreeMap<String, String>();
        for (var b : row.blocks())
            if (shot.blocks().contains(b.key()))
                revisions.put(b.key(), ArchiveSource.hash(JSON.toJson(b).getBytes(StandardCharsets.UTF_8)));
        entry.add("blockRevisions", JSON.toJsonTree(revisions));
        entry.add("referenceRevisions",
            JSON.toJsonTree(
                row.visual().current().stream().map(CreativeStudio.Design::designRevision).toList()));
        entry.add("prohibited", JSON.toJsonTree(row.visual().framing()));
        var keys = new TreeMap<Integer, double[]>();
        for (int f : new int[] {shot.start(), (shot.start() + shot.end()) / 2, shot.end() - 1})
            keys.put(f, seq.camera(f, seq.set(f, "Safe"), mark).values());
        entry.add("cameraKeys", JSON.toJsonTree(keys));
        entry.addProperty("interpolation", "Sampled tracking path; middle azimuth eased with sine squared");
        entry.addProperty(
            "projection", "Vertical FOV in degrees; key = eye XYZ, aim XYZ, vertical FOV, aspect");
        entry.addProperty("styleRevision", (selected ? edit.treatment : "Painted Film") + " / study 1");
        entry.add("entryPose", JSON.toJsonTree(marks(seq.set(shot.start(), "Safe"))));
        entry.add("exitPose", JSON.toJsonTree(marks(seq.set(shot.end() - 1, "Safe"))));
        if (selected) {
            entry.addProperty("selectionReason", edit.reason);
            entry.addProperty("middleMark", mark);
            var findings = new Crossing.Findings();
            for (int f = shot.start(); f < shot.end(); f++) seq.sample(f, seq.set(f, "Safe"), findings);
            entry.add("findings",
                JSON.toJsonTree(findings.all().stream().filter(x -> x.mode().equals(mark)).toList()));
        }
        return entry;
    }
    public static int run(String[] args, PrintStream out, PrintStream err) {
        Path stage = null;
        try {
            require(args.length == 4 && Set.of("build", "release", "revise").contains(args[1]),
                "Use direction build|release|revise WORKSPACE NEW_DIRECTORY");
            Path root = Path.of(args[2]).toRealPath(), destination = Path.of(args[3]).toAbsolutePath();
            require(!Files.exists(destination, LinkOption.NOFOLLOW_LINKS), "Choose a new output directory");
            stage = Files.createTempDirectory(destination.getParent(), ".direction-");
            Path dir = stage.resolve("output");
            var bind = read(root.resolve("binding.json"));
            var season = JSON.fromJson(read(root.resolve("season.json")), Season.class);
            try (var studio = new CreativeStudio(root.resolve(bind.get("studioGrant").getAsString()))) {
                verify(root, bind, studio);
                JsonObject approval = null;
                Edit edit = null;
                if (args[1].equals("revise")) {
                    edit =
                        JSON.fromJson(new InputStreamReader(System.in, StandardCharsets.UTF_8), Edit.class);
                    require(edit != null, "Missing direction choice");
                    edit.validate(studio);
                }
                if (args[1].equals("release")) {
                    var row = crossing(studio, "A");
                    approval = read(root.resolve("shot-approval.json"));
                    require(approval.get("studioNonce").equals(read(studio.grant).get("nonce")),
                        "Shot approval belongs to another workspace");
                    dryRun(dir, sequence("A", row, season, List.of()), approval, row);
                } else {
                    Files.createDirectory(dir);
                    var cuts = new LinkedHashMap<String, Object>();
                    var handoff = new LinkedHashMap<String, Object>();
                    var eventState = read(root.resolve("event-state.json"));
                    var upstream =
                        root.resolve(bind.get("screenplay").getAsString()).resolve("visual/history.json");
                    var history = read(upstream);
                    require(history.getAsJsonObject("approvals")
                                .get("loan")
                                .equals(eventState.get("loanApproval"))
                            && history.getAsJsonObject("versions")
                                .getAsJsonArray("loan")
                                .get(0)
                                .getAsJsonObject()
                                .get("after")
                                .equals(eventState.get("crossing")),
                        "Event-state revision changed");
                    var events = List.of(JSON.fromJson(eventState.get("events"), Crossing.Event[].class));
                    for (String cut : List.of("A", "B")) {
                        var row = crossing(studio, cut);
                        var seq = sequence(cut, row, season, events);
                        if (edit == null) {
                            var scene = DirectionFrames.generate(seq, dir);
                            scene.put("period", row.visual().period());
                            scene.put("placement", row.key());
                            scene.put("revision", row.revision());
                            scene.put("designs", row.visual().current());
                            cuts.put(cut, scene);
                        }
                        var detail = new ArrayList<JsonObject>();
                        for (var shot : seq.shots) detail.add(shotRecord(seq, row, shot, edit));
                        handoff.put(cut, detail);
                    }
                    if (edit == null) {
                        var data = new LinkedHashMap<String, Object>();
                        data.put("cuts", cuts);
                        data.put("meshes", DirectionFrames.meshes());
                        data.put("palette", FerrySet.PALETTE);
                        data.put("modes", Crossing.MODES);
                        data.put("frameRate", List.of(season.numerator(), season.denominator()));
                        data.put("frameAspect", List.of(season.width(), season.height()));
                        data.put("edition", studio.editionHash);
                        var plan = DirectionFrames.PLAN;
                        data.put("anchorNames", DirectionFrames.ANCHORS);
                        data.put("plan",
                            new Space.Camera(plan.eye(), plan.aim(), plan.fov(), season.aspect()).values());
                        write(dir.resolve("sequence.json"), data);
                    } else
                        write(dir.resolve("selection.json"), edit);
                    write(dir.resolve("014-handoff.json"),
                        Map.of("cuts", handoff, "timebase",
                            season.numerator() + "/" + season.denominator()
                                + " fps; [start,end); proposed adaptation timing",
                            "unallocatedFrames", 0, "unresolved",
                            List.of("Author treatment selection", "Hem before contact",
                                "Rippled water and shadow recognition", "Final footage review")));
                }
                verify(root, bind, studio);
                require(bind.equals(read(root.resolve("binding.json"))), "Direction dependencies changed");
                if (approval != null)
                    require(approval.equals(read(root.resolve("shot-approval.json"))), "Shot grant changed");
                Files.move(dir, destination);
            }
            out.println("Local direction output ready.");
            return 0;
        } catch (Exception ex) {
            err.println("Direction unavailable: "
                + (ex instanceof IllegalArgumentException
                        ? ex.getMessage()
                        : "Check the synthetic inputs, grants and fresh destination."));
            return 2;
        } finally {
            if (stage != null)
                try (var files = Files.walk(stage)) {
                    for (var file : files.sorted(Comparator.reverseOrder()).toList())
                        Files.deleteIfExists(file);
                } catch (IOException ignored) { /* Private staging remains outside the released directory. */
                }
        }
    }
}
