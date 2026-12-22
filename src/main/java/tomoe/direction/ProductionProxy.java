package tomoe.direction;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;

/** Invented rehearsal takes. Only this fixture supplies model-space ground truth. */
public final class ProductionProxy {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]), out = Path.of(args[1]);
        int start = Integer.parseInt(args[2]), count = Integer.parseInt(args[3]);
        var bind = AnimaticFrames.read(root.resolve("binding.json"));
        var season = new Gson().fromJson(AnimaticFrames.read(root.resolve("season.json")), Season.class);
        var timings =
            AnimaticFrames.read(root.resolve(bind.get("screenplay").getAsString()).resolve("plan.json"))
                .getAsJsonObject("timing");
        var ids = new ArrayList<String>();
        var lengths = new ArrayList<Integer>();
        var hand = AnimaticFrames.read(root.resolve("viewer/014-handoff.json"));
        for (var shot : hand.getAsJsonObject("cuts").getAsJsonArray("A"))
            for (var b : shot.getAsJsonObject().getAsJsonArray("blocks")) {
                ids.add(b.getAsString());
                lengths.add(timings.getAsJsonObject(b.getAsString()).get("seconds").getAsInt());
            }
        var seq = new Crossing("A", ids, lengths, season, List.of());
        var sh = seq.shots.stream()
                     .filter(shot -> shot.start() <= seq.clue && seq.clue < shot.end())
                     .findFirst()
                     .orElseThrow();
        AnimaticFrames.check(
            start >= sh.start() && count > 0 && start + count <= sh.end(), "Rehearsal exceeds directed shot");
        var events = new ArrayList<Map<String, Object>>();
        for (String take : List.of("usable", "exposure", "timing")) {
            Path dir = Files.createDirectories(out.resolve(take));
            for (int i = 0; i < count; i++) {
                int intended = start + i;
                boolean brief = intended >= seq.clue && intended < seq.clue + 4;
                int actual =
                    take.equals("timing") && i >= count / 2 && i < count / 2 + 12 ? intended - 12 : intended;
                var rig = seq.set(actual, "Safe");
                var cam = seq.camera(actual, rig, take.equals("exposure") && brief ? "Far mark" : "Safe");
                var art = FrameArt.render(rig, cam, false);
                // A small original colour trim makes the simulated return visibly distinct from the board.
                for (int p = 0; p < art.rgb.length; p++) {
                    int val = art.rgb[p];
                    int r = val >> 16 & 255, g = val >> 8 & 255, b = val & 255;
                    art.rgb[p] =
                        (Math.min(255, r + 5) << 16) | (Math.min(255, g + 2) << 8) | Math.max(0, b - 2);
                }
                art.write(dir.resolve(String.format(Locale.ROOT, "%05d.png", i)));
                int exposed = FrameArt.facePixels(rig, cam);
                if (exposed > 0 || actual != intended)
                    events.add(Map.of("take", take, "frame", i, "source", intended, "actual", actual,
                        "facePixels", exposed));
            }
        }
        Files.writeString(out.resolve("model-checks.json"), new Gson().toJson(events));
    }
}
