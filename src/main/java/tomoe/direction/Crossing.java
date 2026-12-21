package tomoe.direction;

import static tomoe.direction.Space.*;

import java.util.*;

/** Source intervals are seconds from the scoped screenplay projection. Frame ends are exclusive. */
public final class Crossing {
    public record Shot(String id, String title, int start, int end, List<String> blocks, String viewpoint,
        String framing, String objective, String attention, String entry, String exit, String sound) {}
    public final List<Shot> shots;
    public final int red, hood, breath, last, end, clue;
    public final String cut;
    public final Season season;
    final int firstWaterContact;
    public final List<Event> events;
    public static final List<String> MODES =
        List.of("Safe", "Side mark", "Far mark", "Sightline post", "Reverse axis", "Neutral reset",
            "Foot slide", "Hand conflict", "Missing transfer", "Dry boarding", "Water contact",
            "Unsupported dry cut", "Planar mirror", "Dropped frame", "Duplicate frame", "Oar over silence");
    public Crossing(String cut, List<String> ids, List<Integer> seconds) {
        this(cut, ids, seconds, Season.DEFAULT, List.of(new Event(2, "cloak", "keeper", "borrower")));
    }
    public Crossing(String cut, List<String> ids, List<Integer> seconds, Season season, List<Event> events) {
        this.events = List.copyOf(events);
        this.season = season;
        this.cut = cut;
        if (!ids.equals(List.of("rope", "oar", "red", "hood", "breath", "last" + cut)) || seconds.size() != 6)
            throw new IllegalArgumentException("Crossing block order changed");
        int[] starts = new int[7];
        long elapsed = 0;
        for (int i = 0; i < 6; i++) {
            if (seconds.get(i) <= 0 || seconds.get(i) > 90)
                throw new IllegalArgumentException("Unassessed timing");
            elapsed += seconds.get(i);
            starts[i + 1] = season.boundary(elapsed);
        }
        red = starts[2];
        hood = starts[3];
        breath = starts[4];
        last = starts[5];
        end = starts[6];
        clue = (red + hood) / 2;
        int contact = -1;
        for (int f = red; f < hood && contact < 0; f++) {
            FerrySet staged = set(f, "Water contact");
            if (hemHeight(staged) <= 0)
                contact = f;
        }
        firstWaterContact = contact;
        shots = List.of(new Shot("01", "The landing", 0, starts[1], ids.subList(0, 1), "shore",
                            "wide / slow track", "Establish the crossing", "Mooring and deck", "Rope slack",
                            "Rope tight", "Knock through timber"),
            new Shot("02", "A turn toward water", starts[1], red, ids.subList(1, 2), "beside Nia",
                "medium / push", "Let the sound turn her eye", "Nia’s eyeline", "Feet on dry boards",
                "Weight forward", "Three drops, then one"),
            new Shot("03", "The red fold", red, breath, ids.subList(2, 4), "witness-adjacent",
                "medium close / lateral arc", "Read a colour while identity stays open", "Cloth under hood",
                "Fold closed", "Shoulder turns away", "Water under the hull"),
            new Shot("04", "Almost speaking", breath, last, ids.subList(4, 5), "shore", "medium close / hold",
                "Hold the unspoken decision", "Nia’s hand", "Hand at side", "Hand at mouth",
                "Intake of breath"),
            new Shot("05", "Out of the light", last, end, ids.subList(5, 6), "shore", "wide / drift",
                "Leave the question open", "Departing ferry", "Hand held", "Hand lowered",
                cut.equals("B") ? "Marked silence" : "One last drip"));
    }
    public Shot shot(int f) {
        return shots.stream().filter(s -> s.start <= f && f < s.end).findFirst().orElseThrow();
    }
    public FerrySet set(int f, String mode) {
        return new FerrySet(f, red, hood, breath, last, end, mode, season.fps());
    }
    public Camera witness(FerrySet s) {
        return new Camera(s.eye, s.cloth, 34 * season.fovScale(), season.aspect());
    }
    public Camera camera(int f, FerrySet s, String mode) {
        Shot shot = shot(f);
        double t = (f - shot.start) / (double) (shot.end - shot.start);
        V eye, aim;
        double fov;
        switch (shot.id) {
            case "01" -> {
                eye = v(-4.7 + t, .0 + 3.9, 8.0);
                aim = s.deck.mix(s.eye, .40);
                fov = 42;
            }
            case "02" -> {
                eye = s.eye.add(v(1.2 - .15 * t, .30, 1.30));
                aim = s.eye.mix(s.cloth, .26);
                fov = 48;
            }
            case "03" -> {
                double strength = mode.equals("Far mark") ? 2.60 : mode.equals("Side mark") ? 1.22 : 0;
                // Interpolated azimuth: the safe endpoints are unchanged by editing the middle mark.
                double angle = .39 + strength * Math.pow(Math.sin(Math.PI * t), 2);
                eye = s.deck.add(v(3.55 * Math.sin(angle), 1.98 + .14 * t, 3.55 * Math.cos(angle)));
                aim = s.deck.add(v(.16, 1.34, .04));
                fov = 32;
            }
            case "04" -> {
                eye = s.eye.add(v(1.40, .15, 1.14));
                aim = s.eye.mix(s.hand, .38);
                fov = 34;
                if (mode.equals("Reverse axis"))
                    eye = s.eye.add(v(1.1, .35, -1.80));
                if (mode.equals("Neutral reset"))
                    eye = aim.add(v(2.05, .03, 0));
            }
            default -> {
                eye = v(-2 + .4 * t, 2.85, 6.60);
                aim = s.deck.mix(s.eye, .14);
                fov = 39;
            }
        }
        return new Camera(eye, aim, fov * season.fovScale(), season.aspect());
    }
    public record Sight(int visible, int samples, double diameterPixels) {}
    static Sight sight(FerrySet s, Camera c, boolean face, boolean witness) {
        V target = face ? s.face : s.cloth;
        double width = face ? .21 : .11 + .30 * s.lift, height = face ? .20 : .28;
        var exclude = new HashSet<>(Set.of(face ? "p.face" : "p.fold"));
        if (witness)
            exclude.addAll(Set.of("n.head", "n.hair", "n.eye1", "n.eye-1"));
        double[] a = c.project(target), b = c.project(target.add(v(width / 2, 0, 0)));
        double pixels = Math.abs(b[0] - a[0]) * 960;
        boolean oriented = !face || target.z() - c.eye().z() > -.14;
        int clear = 0;
        if (oriented && pixels >= 2) {
            List<V> points = face
                ? List.of(target, target.add(v(-.075, 0, .018)), target.add(v(.075, 0, .018)),
                      target.add(v(0, .065, .015)), target.add(v(0, -.065, .015)))
                : List.of(6, 8, 12, 16, 18)
                      .stream()
                      .map(i -> s.world.get("p.fold").point(MESHES.get("fold").vertices().get(i)))
                      .toList();
            for (V p : points) {
                double[] screen = c.project(p);
                if (screen[2] > .08 && Math.abs(screen[0]) <= 1 && Math.abs(screen[1]) <= 1
                    && s.clear(c.eye(), p, exclude))
                    clear++;
            }
        }
        return new Sight(clear, 5, pixels);
    }
    static boolean reflected(FerrySet s, Camera c) {
        double plane = s.world.get("inspection.mirror").origin().z() + .0125;
        V virtual = v(c.eye().x(), c.eye().y(), 2 * plane - c.eye().z());
        for (double dx : new double[] {-.075, 0, .075}) {
            V point = s.face.add(v(dx, 0, 0)), ray = point.sub(virtual);
            double u = (plane - virtual.z()) / ray.z();
            V bounce = virtual.add(ray.mul(u));
            V center = s.world.get("inspection.mirror").origin();
            double[] projection = c.project(bounce);
            if (u > 0 && u < 1 && Math.abs(bounce.x() - center.x()) < 1.65
                && Math.abs(bounce.y() - center.y()) < .95 && projection[2] > .08
                && Math.abs(projection[0]) <= 1 && Math.abs(projection[1]) <= 1
                && s.clear(c.eye(), bounce, Set.of("inspection.mirror"))
                && s.clear(bounce, point, Set.of("inspection.mirror", "p.face")))
                return true;
        }
        return false;
    }
    public record Finding(String mode, String shot, String category, String rule, int start, int end,
        String evidence, String correction) {}
    public static final class Findings {
        private final LinkedHashMap<String, List<Finding>> intervals = new LinkedHashMap<>();
        void flag(String mode, Shot s, int f, String category, String rule, String evidence, String fix) {
            var rows = intervals.computeIfAbsent(mode + "/" + s.id + "/" + rule, k -> new ArrayList<>());
            int start = f;
            if (!rows.isEmpty() && rows.getLast().end == f)
                start = rows.removeLast().start;
            rows.add(new Finding(mode, s.id, category, rule, start, f + 1, evidence, fix));
        }
        public List<Finding> all() {
            return intervals.values().stream().flatMap(Collection::stream).toList();
        }
    }
    public record Event(int storyOrder, String item, String from, String to) {}
    static String ownerAt(List<Event> events, int when) {
        String owner = "keeper";
        for (Event e : events.stream().sorted(Comparator.comparingInt(Event::storyOrder)).toList())
            if (e.storyOrder <= when && e.item.equals("cloak") && owner.equals(e.from))
                owner = e.to;
        return owner;
    }
    public Map<String, Object> sample(int f, FerrySet safe, Findings out) {
        Shot shot = shot(f);
        Map<String, Object> probes = new LinkedHashMap<>();
        Camera witness = witness(safe);
        boolean readBeat = f >= red && f < hood && safe.lift > .35;
        Sight wCloth = sight(safe, witness, false, true), wFace = sight(safe, witness, true, true);
        for (String mode : MODES) {
            boolean changedView = switch (mode) {
                case "Side mark", "Far mark", "Sightline post", "Planar mirror" -> shot.id.equals("03");
                case "Reverse axis", "Neutral reset" -> shot.id.equals("04");
                default -> false;
            };
            if (mode.equals("Safe") || changedView) {
                FerrySet scene =
                    (mode.equals("Sightline post") || mode.equals("Planar mirror")) ? set(f, mode) : safe;
                Camera c = camera(f, scene, mode);
                Sight fc = sight(scene, c, true, false), cloth = sight(scene, c, false, false);
                int witnessRed = scene == safe ? wCloth.visible : sight(scene, witness, false, true).visible;
                int facePixels = FrameArt.facePixels(scene, c);
                probes.put(
                    mode, new int[] {cloth.visible, fc.visible, witnessRed, wFace.visible, facePixels});
                if (facePixels > 0)
                    out.flag(mode, shot, f, "Disclosure", "Direct face",
                        "The depth buffer contains exposed face or eye pixels inside the shot frustum.",
                        "Return the middle camera mark to the shore side.");
                if (readBeat && witnessRed == 0 && cloth.visible > 0)
                    out.flag(mode, shot, f, "Physical", "Witness occlusion",
                        "The camera sees the fold; all five witness rays are blocked.",
                        "Move the temporary post off the witness ray.");
                if (mode.equals("Planar mirror") && facePixels == 0 && reflected(scene, c))
                    out.flag(mode, shot, f, "Disclosure", "Reflected face",
                        "Two clear segments meet on the bounded mirror inside the camera view.",
                        "Remove the mirror from this setup.");
            }
        }
        if (shot.id.equals("04")) {
            Camera reverse = camera(f, safe, "Reverse axis");
            double sign = screenMotion(reverse, reverse.aim());
            FerrySet prior = set(shot.start - 1, "Safe");
            Camera exit = camera(shot.start - 1, prior, "Safe");
            double previous = screenMotion(exit, exit.aim());
            if (sign * previous < 0)
                out.flag("Reverse axis", shot, f, "Editorial", "Axis reversal",
                    "Projected eastward travel changes screen sign at the cut.",
                    "Insert the neutral-axis reset or restore the shore camera.");
        }
        V local = safe.foot.sub(safe.deck);
        V locked = set(f, "Foot slide").foot;
        if (Math.abs(locked.x() - safe.deck.x() - local.x()) > .025)
            out.flag("Foot slide", shot, f, "Physical", "Deck contact",
                "The planted foot drifts more than 0.025 m in deck space.",
                "Parent the shoe to the deck mark.");
        if (f >= breath && f < last) {
            List<String> assignments = set(f, "Hand conflict").rightHandProps;
            if (new HashSet<>(assignments).size() > 1)
                out.flag("Hand conflict", shot, f, "Physical", "Hand occupancy",
                    "The same right palm has overlapping oar and rope assignments.",
                    "Return the rope to the mooring.");
        }
        if (f >= last && !ownerAt(events, 3).equals("keeper"))
            out.flag("Missing transfer", shot, f, "Physical", "Wardrobe transfer",
                "The keeper wears a loaned item without a return in event order.",
                "Keep the prior owner state or stage a supported return.");
        if (f >= breath && wetness(f, "Water contact").equals("wet"))
            out.flag("Unsupported dry cut", shot, f, "Physical", "Wet hem continuity",
                "The hem touched water before this cut; the dry mark lacks a change event.",
                "Carry wetness across the cut.");
        if (f == shot.start && f > 0) {
            int previousEnd = shot(f - 1).end;
            for (String mode : List.of("Safe", "Dropped frame", "Duplicate frame")) {
                int incoming = shot.start + ((f == last) ? switch (mode) {
                    case "Dropped frame" -> 1;
                    case "Duplicate frame" -> -1;
                    default -> 0;
                } : 0);
                if (incoming != previousEnd)
                    out.flag(mode, shot, f, "Physical", "Cut interval",
                        incoming > previousEnd ? "Incoming interval starts one frame late."
                                               : "Incoming interval overlaps one frame.",
                        "Restore the half-open boundary.");
            }
        }
        if (shot.sound.equals("Marked silence")) {
            for (String mode : List.of("Safe", "Oar over silence")) {
                int cueEnd = mode.equals("Safe") ? last : last + season.boundary(1);
                if (shot.start < cueEnd && f < cueEnd)
                    out.flag(mode, shot, f, "Editorial", "Sound overlap",
                        "The oar cue overlaps the marked silence.",
                        "Trim the cue to the preceding interval.");
            }
        }
        return probes;
    }
    String wetness(int f, String mode) {
        if (mode.equals("Dry boarding"))
            return "dry";
        if (!mode.equals("Water contact") && !mode.equals("Unsupported dry cut"))
            return "unknown";
        return firstWaterContact >= 0 && f >= firstWaterContact ? "wet" : "unknown";
    }
    static double hemHeight(FerrySet scene) {
        var pose = scene.world.get("inspection.hem");
        return MESHES.get("fold").vertices().stream().map(pose::point).mapToDouble(V::y).min().orElseThrow();
    }
    public static double screenMotion(Camera cam, V deck) {
        return cam.project(deck.add(v(.2, 0, 0)))[0] - cam.project(deck)[0];
    }
}
