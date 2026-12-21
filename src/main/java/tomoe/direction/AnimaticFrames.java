package tomoe.direction;

import com.google.gson.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;

/** Render the versioned direction rig, proving its samples still describe the supplied handoff. */
public final class AnimaticFrames {
    static JsonObject read(Path p) throws Exception {
        try (var in = Files.newBufferedReader(p)) {
            return JsonParser.parseReader(in).getAsJsonObject();
        }
    }
    static void check(boolean ok, String reason) {
        if (!ok)
            throw new IllegalArgumentException(reason);
    }
    static void same(double[] actual, JsonArray expected) {
        check(actual.length == expected.size(), "Projection shape changed");
        for (int i = 0; i < actual.length; i++)
            check(Math.abs(actual[i] - expected.get(i).getAsDouble()) < 1e-8, "Directed sample changed");
    }
    static void save(FrameArt art, Path dest) throws Exception {
        art.write(dest);
    }
    static String name(int f) {
        return String.format(Locale.ROOT, "%04d.png", f);
    }
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), out = Path.of(args[1]);
        var sequence = read(root.resolve("viewer/sequence.json"));
        var handoff = read(root.resolve("viewer/014-handoff.json"));
        var binding = read(root.resolve("binding.json"));
        var plan = read(root.resolve(binding.get("screenplay").getAsString()).resolve("plan.json"));
        var season = new Gson().fromJson(read(root.resolve("season.json")), Season.class);
        var evidence = new TreeMap<String, Object>();
        for (String edition : List.of("A", "B", "B-short")) {
            String cut = edition.substring(0, 1);
            var shots = handoff.getAsJsonObject("cuts").getAsJsonArray(cut);
            var data = sequence.getAsJsonObject("cuts").getAsJsonObject(cut);
            var frames = data.getAsJsonArray("frames");
            var originalPoses = new HashMap<String, JsonArray>();
            for (var n : data.getAsJsonArray("nodes")) {
                var node = n.getAsJsonObject();
                originalPoses.put(node.get("id").getAsString(), node.getAsJsonArray("pose"));
            }
            var ids = new ArrayList<String>();
            var lengths = new ArrayList<Integer>();
            for (var el : shots)
                for (var block : el.getAsJsonObject().getAsJsonArray("blocks")) {
                    String key = block.getAsString();
                    ids.add(key);
                    lengths.add(
                        plan.getAsJsonObject("timing").getAsJsonObject(key).get("seconds").getAsInt());
                }
            boolean shortCut = edition.equals("B-short");
            var physicalEvents = List.of(new Crossing.Event(2, "cloak", "keeper", "borrower"));
            var sourceMotion = new Crossing(cut, ids, lengths, season, physicalEvents);
            if (shortCut)
                lengths.set(lengths.size() - 1, lengths.getLast() - 2);
            var seq = shortCut ? new Crossing(cut, ids, lengths, season, physicalEvents) : sourceMotion;
            for (int i = 0; i < seq.shots.size(); i++) {
                var sh = seq.shots.get(i);
                var src = shots.get(i).getAsJsonObject();
                check(sh.id().equals(src.get("id").getAsString()) && sh.start() == src.get("start").getAsInt()
                        && ((shortCut && i == 4) || sh.end() == src.get("end").getAsInt()),
                    "Shot interval differs");
            }
            Path dir = Files.createDirectories(out.resolve(edition));
            Path study = Files.createDirectories(out.resolve("studies"));
            int exposed = 0, firstClue = -1;
            var intervals = new ArrayList<List<Integer>>();
            int open = -1;
            var probes = new TreeMap<Integer, Integer>();
            for (int f = 0; f < seq.end; f++) {
                var rig = seq.set(f, "Safe");
                var cam = sourceMotion.camera(f, rig, "Safe");
                var frame = frames.get(f).getAsJsonObject();
                same(cam.values(), frame.getAsJsonObject("cameras").getAsJsonArray("Safe"));
                same(rig.deck.array(), frame.getAsJsonArray("deck"));
                if (!shortCut || f < seq.last) {
                    var motion = frame.getAsJsonObject("moves");
                    check(rig.nodes.size() == originalPoses.size(), "Directed topology changed");
                    for (var node : rig.nodes.values())
                        same(node.local().array(),
                            motion.has(node.id()) ? motion.getAsJsonArray(node.id())
                                                  : originalPoses.get(node.id()));
                    var points = List.of(rig.foot, rig.eye, rig.cloth, rig.face, rig.hand);
                    for (int i = 0; i < points.size(); i++)
                        same(cam.project(points.get(i)),
                            frame.getAsJsonArray("projection").get(i).getAsJsonArray());
                }
                // Select the first wind-open fold with a clear sightline for both viewpoints.
                var obs = frame.getAsJsonObject("observations").getAsJsonArray("Safe");
                if (firstClue < 0 && f >= seq.red && f < seq.hood && rig.lift > .35
                    && obs.get(0).getAsInt() > 0 && obs.get(2).getAsInt() > 0)
                    firstClue = f;
                exposed += FrameArt.facePixels(rig, cam);
                if (edition.equals("A") && seq.shot(f).id().equals("03")) {
                    int n = FrameArt.facePixels(rig, seq.camera(f, rig, "Far mark"));
                    if (n > 0 && open < 0)
                        open = f;
                    if (n == 0 && open >= 0) {
                        intervals.add(List.of(open, f));
                        open = -1;
                    }
                    if (List.of(264, 265, seq.clue, 432, 433).contains(f))
                        probes.put(f, n);
                    if (f == seq.clue) {
                        var painted = FrameArt.render(rig, cam, false);
                        var dark = FrameArt.render(rig, cam, true);
                        evidence.put("painted", painted.separation());
                        evidence.put("dark", dark.separation());
                        var mask = new BufferedImage(painted.w, painted.h, BufferedImage.TYPE_BYTE_GRAY);
                        for (int y = 0; y < painted.h; y++)
                            for (int x = 0; x < painted.w; x++)
                                if (painted.material[y * painted.w + x] == "cloth".hashCode())
                                    mask.getRaster().setSample(x, y, 0, 255);
                        ImageIO.write(mask, "png", study.resolve("cloth-mask.png").toFile());
                        save(FrameArt.render(rig, seq.witness(rig), false), study.resolve("witness.png"));
                        evidence.put("witnessFacePixels", FrameArt.facePixels(rig, seq.witness(rig)));
                        evidence.put("clueObservations", obs);
                    }
                    if (Math.abs(f - seq.clue) < season.boundary(1)) {
                        save(FrameArt.render(rig, cam, true), study.resolve(name(f)));
                        save(FrameArt.render(rig, seq.witness(rig), false), study.resolve("eye-" + name(f)));
                    }
                    if (n > 0 && f == open)
                        save(FrameArt.render(rig, seq.camera(f, rig, "Far mark"), false),
                            study.resolve("diagnostic.png"));
                }
                if (edition.equals("A") || f >= seq.last)
                    save(FrameArt.render(rig, cam, false), dir.resolve(name(f)));
            }
            check(exposed == 0, "Unsafe shore-side edition");
            evidence.put(edition,
                Map.of("safeFacePixels", exposed, "frames", seq.end, "firstReadable", firstClue, "clue",
                    seq.clue));
            if (edition.equals("A")) {
                if (open >= 0)
                    intervals.add(List.of(open, seq.breath));
                evidence.put("farIntervals", intervals);
                evidence.put("probes", probes);
            }
        }
        Files.writeString(out.resolve("evidence.json"), new Gson().toJson(evidence));
    }
}
