package tomoe.direction;

import static tomoe.direction.Space.*;

import java.util.*;

/** Small articulated blocking rig. All invented distances and marks are provisional. */
public final class FerrySet {
    public static final double WATER_Y = 0;
    public record Node(String id, String parent, String mesh, String material, Pose local, boolean occludes) {
    }
    public static final Map<String, String> PALETTE = Map.ofEntries(Map.entry("water", "#395968"),
        Map.entry("ripple", "#779394"), Map.entry("shore", "#424f49"), Map.entry("mountain", "#526a73"),
        Map.entry("pine", "#354e54"), Map.entry("wood", "#866c56"), Map.entry("board", "#a08769"),
        Map.entry("rope", "#b19a76"), Map.entry("rail", "#725c4a"), Map.entry("cloak", "#424853"),
        Map.entry("hood", "#333841"), Map.entry("face", "#c49279"), Map.entry("hair", "#443937"),
        Map.entry("nia", "#758b87"), Map.entry("sash", "#bd9b70"), Map.entry("shoe", "#423e39"),
        Map.entry("cloth", "#A45248"), Map.entry("mirror", "#aac3c2"));
    final LinkedHashMap<String, Node> nodes = new LinkedHashMap<>();
    final Map<String, Pose> world = new HashMap<>();
    public final V deck, eye, face, cloth, foot, hand;
    private static final V FOOT_LOCAL = v(.18, .07, .08);
    public final double lift;
    public final List<String> rightHandProps;
    void node(String id, String parent, String mesh, String mat, Pose pose, boolean opaque) {
        nodes.put(id, new Node(id, parent, mesh, mat, pose, opaque));
        world.put(id, parent == null ? pose : world.get(parent).child(pose));
    }
    void shape(String id, String parent, String mesh, String mat, double x, double y, double z, double w,
        double h, double d) {
        node(id, parent, mesh, mat, box(v(x, y, z), w, h, d), true);
    }
    void bone(String id, String parent, String mat, V a, V b, double w, double d) {
        node(id, parent, "oval", mat, limb(a, b, w, d), true);
    }
    public FerrySet(
        int f, int redStart, int redEnd, int breathStart, int lastStart, int end, String fault, double fps) {
        double tick = 24.0 / fps, t = f / fps;
        deck = v(-2.0 + .125 * t, .48 + .025 * Math.sin(t * 1.2), 0);
        // The lighter panel responds after the shoulder turns into the wind.
        double gust =
            Math.sin(Math.PI * clamp(((f - redStart) * tick - 7.0) / ((redEnd - redStart) * tick - 7)));
        double finalFold = .46 * Math.sin(Math.PI * clamp((f - lastStart) * tick / 47.0));
        lift = Math.max(gust, finalFold);
        double sway = .042 * Math.sin(t * 1.3), step = clamp((f - redStart) * tick / 24.0);
        double raise = clamp((f - breathStart) * tick / 22.0)
            * (1 - clamp((f - lastStart - 4.0) / Math.max(16, end - lastStart - 10)));
        double nz = 3.65 - .32 * step;
        shape("shore", null, "box", "shore", 0, -.42, 8.8, 34, 1, 9.8);
        shape("landing", null, "box", "wood", 0, .22, 3.85, 1.48, .28, 3.05);
        for (int i = 0; i < 12; i++)
            shape("plank" + i, null, "box", "board", 0, .382, 2.49 + i * .25, 1.54, .055, .237);
        for (int side : new int[] {-1, 1})
            shape("pile" + side, null, "oval", "wood", side * .68, -.04, 2.51, .20, 1.5, .20);
        shape("mooring", null, "oval", "rope", -.64, .68, 2.54, .23, .15, .23);
        node("boat", null, null, null, box(deck, 1, 1, 1), false);
        shape("hull", "boat", "hull", "wood", 0, -.24, 0, 4.65, .52, 1.67);
        shape("deck", "boat", "hull", "board", 0, -.03, 0, 4.46, .13, 1.52);
        for (int i = -8; i <= 8; i++) {
            double x = i * .216, width = 1.37 * Math.sqrt(1 - Math.pow(x / 2.16, 2));
            shape(
                "deckBoard" + i, "boat", "box", i % 3 == 0 ? "wood" : "board", x, .045, 0, .209, .032, width);
        }
        for (int side : new int[] {-1, 1}) {
            for (int n = -1; n <= 1; n++)
                shape(
                    "stanchion" + side + n, "boat", "box", "rail", n * 1.25, .18, side * .62, .06, .38, .06);
            shape("rail" + side, "boat", "box", "rail", 0, .36, side * .62, 2.65, .065, .06);
            shape("seat" + side, "boat", "box", "wood", side * 1.05, .22, 0, .40, .10, 1.12);
        }
        bone("oar", "boat", "board", v(-1.1, .44, .38), v(-2.1, -.12, .99 + .16 * Math.sin(t * 1.3)), .11,
            .16);
        node("passenger", "boat", null, null, box(ZERO, 1, 1, 1), false);
        V pHip = v(sway, .84, 0), pShoulder = v(sway, .0 + 1.38, -.03);
        shape("p.gown", "passenger", "robe", "cloak", sway * .6, .88, 0, .74, 1.26, .51);
        shape("p.shoulder", "passenger", "oval", "cloak", pShoulder.x(), 1.36, 0, .57, .26, .42);
        for (int side : new int[] {-1, 1}) {
            V heel = v(.18 * side, .07, .08), knee = v(side * .15, .47, -.03);
            if (side == 1 && fault.equals("Foot slide"))
                heel = heel.add(v(-2 - deck.x(), .48 - deck.y(), 0));
            bone("p.thigh" + side, "passenger", "cloak", pHip, knee, .16, .17);
            bone("p.shin" + side, "passenger", "cloak", knee, heel, .13, .14);
            shape("p.foot" + side, "passenger", "oval", "shoe", heel.x(), heel.y(), heel.z(), .16, .11, .28);
            V shoulder = pShoulder.add(v(.23 * side, 0, 0)), elbow = shoulder.add(v(.05 * side, -.30, .05));
            V palm = elbow.add(v(-.09 * side, -.23, .08));
            bone("p.sleeve" + side, "passenger", "cloak", shoulder, elbow, .23, .21);
            bone("p.forearm" + side, "passenger", "cloak", elbow, palm, .15, .16);
        }
        shape("p.hood", "passenger", "hood", "hood", sway, 1.61, -.02, .57, .59, .54);
        shape("p.face", "passenger", "oval", "face", sway, 1.58, -.10, .29, .33, .25);
        for (int side : new int[] {-1, 1}) {
            shape("p.eye" + side, "passenger", "oval", "hair", sway + .067 * side, 1.62, -.214, .040, .018,
                .013);
            bone("p.seam" + side, "passenger", "hood", v(sway + .10 * side, 1.43, .16),
                v(.29 * side, .35, .18), .032, .03);
        }
        face = deck.add(v(sway, 1.60, -.225));
        shape("p.fold", "passenger", "fold", "cloth", .22 + sway + .08 * lift, .99 + .12 * lift,
            .115 + .20 * clamp(lift * 1.6), .13 + .40 * lift, .71 - .10 * lift, .13);
        cloth = world.get("p.fold").point(v(.07, -.03, .38));
        foot = world.get("p.foot1").origin();
        node("nia", null, null, null, box(v(0, .41, nz), 1, 1, 1), false);
        shape("n.gown", "nia", "robe", "nia", .005, .78, 0, .55, .99, .37);
        shape("n.sash", "nia", "oval", "sash", 0, .96, 0, .48, .14, .39);
        shape("n.head", "nia", "oval", "face", 0, 1.49, -.035, .29, .36, .28);
        shape("n.hair", "nia", "oval", "hair", 0, 1.56, .018, .32, .29, .31);
        shape("n.knot", "nia", "oval", "hair", 0, 1.62, .19, .17, .17, .17);
        for (int side : new int[] {-1, 1})
            shape("n.eye" + side, "nia", "oval", "hair", side * .062, 1.52, -.155, .036, .016, .015);
        eye = world.get("nia").point(v(.052, 1.52, -.17));
        for (int side : new int[] {-1, 1}) {
            double reach = side == 1 ? raise : 0;
            V shoulder = v(.20 * side, 1.23, 0),
              elbow = v(side * (.23 + .08 * reach), .97 + .11 * reach, -.06 - .15 * reach);
            V palm = v(side * (.22 - .13 * reach), .74 + .67 * reach, -.07 - .12 * reach);
            bone("n.sleeve" + side, "nia", "nia", shoulder, elbow, .23, .23);
            bone("n.forearm" + side, "nia", "nia", elbow, palm, .15, .14);
            shape("n.hand" + side, "nia", "oval", "face", palm.x(), palm.y(), palm.z(), .105, .14, .09);
            double stride = .26
                * (side == 1 ? clamp((f - redStart) * tick / 13.0)
                             : clamp(((f - redStart) * tick - 13) / 14.0));
            // Compensate root motion during the planted section of the step.
            double z = .11 * side + .32 * step - stride;
            V ankle = v(side * .13, .07 + .075 * Math.sin(Math.PI * stride / .26), z);
            bone("n.leg" + side, "nia", "cloak", v(side * .12, .77, 0), ankle, .16, .18);
            shape("n.shoe" + side, "nia", "oval", "shoe", ankle.x(), ankle.y(), ankle.z() - .055, .15, .10,
                .27);
        }
        hand = world.get("n.hand1").origin();
        rightHandProps = fault.equals("Hand conflict") && f >= breathStart && f < lastStart
            ? List.of("oar", "rope")
            : List.of();
        if (!rightHandProps.isEmpty()) {
            bone("inspection.rope", null, "rope", hand, hand.add(v(.04, -.48, .07)), .06, .06);
            bone("inspection.shaft", null, "board", hand, hand.add(v(.55, .12, -.37)), .07, .07);
        }
        if (Set.of("Dry boarding", "Water contact", "Unsupported dry cut").contains(fault)) {
            double dip = fault.equals("Dry boarding")
                ? 0
                : clamp((f - redStart) * tick / 22.0) * (1 - clamp(((f - redStart) * tick - 52) / 20.0));
            V top = deck.add(v(.2, .57, .73)), tip = v(top.x() + .13, .17 - .23 * dip, top.z() + .15);
            node("inspection.hem", null, "fold", "cloak", limb(tip, top, .31, .07), true);
        }
        if (fault.equals("Sightline post"))
            shape("inspection.post", null, "box", "wood", -.06, 1.12, 1.96, .40, 2.24, .21);
        if (fault.equals("Planar mirror"))
            shape("inspection.mirror", null, "box", "mirror", deck.x() + .45, 1.94, -1.5, 3.3, 1.9, .025);
    }
    public boolean clear(V a, V b, Set<String> ignore) {
        if ((a.y() - WATER_Y) * (b.y() - WATER_Y) < 0)
            return false;
        V delta = b.sub(a);
        for (Node node : nodes.values()) {
            if (!node.occludes || ignore.contains(node.id))
                continue;
            Pose pose = world.get(node.id);
            // Broad phase in world space, with a conservative bounding sphere.
            double radius = .51
                * Math.sqrt(
                    pose.right().dot(pose.right()) + pose.up().dot(pose.up()) + pose.back().dot(pose.back()));
            double u = clamp(pose.origin().sub(a).dot(delta) / delta.dot(delta));
            if (a.add(delta.mul(u)).sub(pose.origin()).len() > radius)
                continue;
            var mesh = MESHES.get(node.mesh);
            var verts = mesh.vertices().stream().map(pose::point).toList();
            for (var tri : mesh.triangles()) {
                double t = hit(a, delta, verts.get(tri[0]), verts.get(tri[1]), verts.get(tri[2]));
                if (t > .002 && t < .998)
                    return false;
            }
        }
        return true;
    }
}
