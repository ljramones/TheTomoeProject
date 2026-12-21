package tomoe.direction;

import static tomoe.direction.Space.*;

import java.nio.file.*;
import java.util.*;

public final class DirectionFrames {
    static final List<String> CAMERA_MODES =
        List.of("Safe", "Side mark", "Far mark", "Reverse axis", "Neutral reset");
    public static final List<String> ANCHORS =
        List.of("deck foot", "witness eye", "red fold", "passenger face", "witness hand");
    public static final Camera PLAN = new Camera(v(0, 14, 1.001), v(0, 0, 1), 42);
    static Map<String, Object> node(FerrySet.Node n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.id());
        m.put("parent", n.parent());
        m.put("mesh", n.mesh());
        m.put("material", n.material());
        m.put("pose", n.local().array());
        return m;
    }
    public static Map<String, Object> generate(Crossing seq, Path out) throws Exception {
        var base = seq.set(0, "Safe");
        var nodes = base.nodes.values().stream().map(DirectionFrames::node).toList();
        var frames = new ArrayList<Map<String, Object>>();
        var findings = new Crossing.Findings();
        var variantNodes = new TreeMap<String, Object>();
        for (int f = 0; f < seq.end; f++) {
            FerrySet s = seq.set(f, "Safe");
            Map<String, Object> row = new LinkedHashMap<>(), moves = new LinkedHashMap<>(),
                                cams = new LinkedHashMap<>();
            for (var n : s.nodes.values())
                if (!n.local().equals(base.nodes.get(n.id()).local()))
                    moves.put(n.id(), n.local().array());
            var motion = new TreeMap<String, double[]>();
            FerrySet previous = f > seq.shot(f).start() ? seq.set(f - 1, "Safe") : null;
            for (String mode : CAMERA_MODES) {
                Camera camera = seq.camera(f, s, mode);
                if (previous != null) {
                    Camera prior = seq.camera(f - 1, previous, mode);
                    boolean onShore = List.of("02", "04").contains(seq.shot(f).id());
                    V before = onShore ? previous.hand : previous.cloth, now = onShore ? s.hand : s.cloth;
                    var a = prior.project(before);
                    var b = prior.project(now);
                    var c = camera.project(now);
                    if (a[2] > .065 && b[2] > .065 && c[2] > .065)
                        motion.put(mode, new double[] {480 * (b[0] - a[0]), 480 * (c[0] - a[0])});
                }
                if (mode.equals("Safe") || !camera.equals(seq.camera(f, s, "Safe")))
                    cams.put(mode, camera.values());
            }
            Camera cam = seq.camera(f, s, "Safe");
            List<V> anchors = List.of(s.foot, s.eye, s.cloth, s.face, s.hand);
            row.put("anchors", anchors.stream().map(V::array).toList());
            row.put("projection", anchors.stream().map(cam::project).toList());
            row.put("witness", seq.witness(s).values());
            row.put("cameras", cams);
            row.put("motion", motion);
            row.put("moves", moves);
            var variants = new LinkedHashMap<String, Object>();
            for (String mode : List.of("Foot slide", "Sightline post", "Planar mirror", "Hand conflict",
                     "Dry boarding", "Water contact", "Unsupported dry cut")) {
                FerrySet staged = seq.set(f, mode);
                var delta = new LinkedHashMap<String, Object>();
                for (var n : staged.nodes.values()) {
                    var original = s.nodes.get(n.id());
                    if (original == null) {
                        variantNodes.put(n.id(), node(n));
                        delta.put(n.id(), n.local().array());
                    } else if (!original.local().equals(n.local()))
                        delta.put(n.id(), n.local().array());
                }
                if (!delta.isEmpty())
                    variants.put(mode, delta);
                if (mode.equals("Foot slide")) {
                    row.put("lockedWorld", staged.foot.array());
                    row.put("lockedLocal", staged.foot.sub(staged.deck).array());
                }
            }
            row.put("variants", variants);
            row.put("observations", seq.sample(f, s, findings));
            row.put("axis", Crossing.screenMotion(cam, s.deck));
            row.put("hem", seq.wetness(f, "Water contact"));
            row.put("deck", s.deck.array());
            row.put("localFoot", s.foot.sub(s.deck).array());
            frames.add(row);
        }
        FerrySet peak = seq.set(seq.clue, "Safe");
        Camera cam = seq.camera(seq.clue, peak, "Safe");
        var painted = FrameArt.render(peak, cam, false);
        var dark = FrameArt.render(peak, cam, true);
        var result = new LinkedHashMap<String, Object>();
        result.put("shots", seq.shots);
        result.put("nodes", nodes);
        result.put("variantNodes", variantNodes);
        result.put("frames", frames);
        result.put("findings", findings.all());
        result.put("clue", seq.clue);
        result.put(
            "styleMetrics", Map.of("Painted Film", painted.separation(), "Dark Seinen", dark.separation()));
        result.put("coverage",
            Map.of("frames", seq.end, "cutBoundaries", seq.shots.size() - 1, "samplesPerTarget", 5,
                "contactToleranceMetres", .025, "rayEndpointFraction", .002, "minimumProjectedPixelsAt960", 2,
                "unassessed",
                List.of("Rippled-water reflections", "Recognition from shadow or performance",
                    "Final generated footage")));
        if (seq.cut.equals("A")) {
            painted.write(out.resolve("painted.png"));
            dark.write(out.resolve("seinen.png"));
            FrameArt.render(peak, PLAN, false).write(out.resolve("plan.png"));
        }
        return result;
    }
    public static Map<String, Object> meshes() {
        var result = new TreeMap<String, Object>();
        MESHES.forEach(
            (id, m)
                -> result.put(
                    id, Map.of("v", m.vertices().stream().map(V::array).toList(), "t", m.triangles())));
        return result;
    }
}
