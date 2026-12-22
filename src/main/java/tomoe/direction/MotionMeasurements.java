package tomoe.direction;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import java.nio.file.Path;
import java.util.*;

/** Re-measure the archived camera and rig. Only scalar mask counts and coordinates leave this process. */
public final class MotionMeasurements {
    private static double[] pixel(Space.Camera camera, Space.V point) {
        double[] p = camera.project(point);
        return new double[] {(p[0] + 1) * 320, (1 - p[1]) * 180, p[2]};
    }

    public static void main(String[] args) throws Exception {
        var spec = AnimaticFrames.read(Path.of(args[0]));
        var source = AnimaticFrames.read(Path.of(args[1])).getAsJsonObject("cuts").getAsJsonObject("A");
        var season = new Gson().fromJson(AnimaticFrames.read(Path.of(args[2])), Season.class);
        List<String> ids = new ArrayList<>();
        List<Integer> seconds = new ArrayList<>();
        for (var element : spec.getAsJsonArray("blocks")) {
            var block = element.getAsJsonObject();
            ids.add(block.get("id").getAsString());
            seconds.add(block.get("seconds").getAsInt());
        }
        var crossing = new Crossing(
            "A", ids, seconds, season, List.of(new Crossing.Event(2, "cloak", "keeper", "borrower")));
        var rows = new ArrayList<Map<String, Object>>();
        var frames = source.getAsJsonArray("frames");
        for (int i = spec.get("start").getAsInt(); i < spec.get("end").getAsInt(); i++) {
            var archived = frames.get(i).getAsJsonObject();
            var rig = crossing.set(i, "Safe");
            var shore = crossing.camera(i, rig, "Safe");
            var far = crossing.camera(i, rig, "Far mark");
            var witness = crossing.witness(rig);
            var cameras = archived.getAsJsonObject("cameras");
            AnimaticFrames.same(shore.values(), cameras.getAsJsonArray("Safe"));
            AnimaticFrames.same(
                far.values(), cameras.getAsJsonArray(cameras.has("Far mark") ? "Far mark" : "Safe"));
            AnimaticFrames.same(rig.deck.array(), archived.getAsJsonArray("deck"));
            int index = 0;
            for (var p : List.of(rig.foot, rig.eye, rig.cloth, rig.face, rig.hand))
                AnimaticFrames.same(
                    shore.project(p), archived.getAsJsonArray("projection").get(index++).getAsJsonArray());
            int viewer = Crossing.sight(rig, shore, false, false).visible();
            int witnessSight = Crossing.sight(rig, witness, false, true).visible();
            JsonArray obs = archived.getAsJsonObject("observations").getAsJsonArray("Safe");
            AnimaticFrames.check(viewer == obs.get(0).getAsInt() && witnessSight == obs.get(2).getAsInt(),
                "Cloth rays differ");
            var row = new LinkedHashMap<String, Object>();
            row.put("source", i);
            row.put("shoreFace", FrameArt.facePixels(rig, shore));
            row.put("farFace", FrameArt.facePixels(rig, far));
            row.put("witnessRays", witnessSight);
            row.put("viewerRays", viewer);
            row.put("readable",
                i >= crossing.red && i < crossing.hood && rig.lift > .35 && viewer > 0 && witnessSight > 0);
            row.put("camera", shore.values());
            row.put("deckWorld", rig.deck.array());
            row.put("points",
                Map.of("fold", pixel(shore, rig.cloth), "hood",
                    pixel(shore, rig.world.get("p.hood").origin()), "hand", pixel(shore, rig.hand), "deck",
                    pixel(shore, rig.deck), "shore", pixel(shore, rig.world.get("mooring").origin()), "rail",
                    pixel(shore, rig.world.get("rail1").origin()), "sleeve",
                    pixel(shore, rig.world.get("p.forearm1").origin()), "shoulder",
                    pixel(shore, rig.world.get("p.shoulder").origin())));
            rows.add(row);
        }
        System.out.println(new Gson().toJson(rows));
    }
}
