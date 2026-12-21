package tomoe.direction;

import static org.junit.jupiter.api.Assertions.*;
import static tomoe.direction.Space.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class CrossingTest {
    static Crossing cut(String id) {
        return new Crossing(id, List.of("rope", "oar", "red", "hood", "breath", "last" + id),
            List.of(5, 4, 6, 5, 5, id.equals("A") ? 3 : 7));
    }
    @Test
    void sampledEndpointsAndClue() {
        Crossing c = cut("A");
        var out = new Crossing.Findings();
        for (int f = c.red; f < c.breath; f++) c.sample(f, c.set(f, "Safe"), out);
        var faces = out.all()
                        .stream()
                        .filter(x -> x.mode().equals("Far mark") && x.rule().equals("Direct face"))
                        .toList();
        assertEquals(1, faces.size());
        var span = faces.getFirst();
        for (int f : new int[] {span.start() - 1, span.start(), span.end() - 1, span.end()}) {
            var subject = c.set(f, "Safe");
            var lens = c.camera(f, subject, "Far mark");
            long pixels =
                Arrays.stream(FrameArt.render(subject, lens, false).material)
                    .filter(i -> i == "concealed face".hashCode() || i == "concealed eye".hashCode())
                    .count();
            assertEquals(pixels, FrameArt.facePixels(subject, lens));
            assertEquals(f >= span.start() && f < span.end(), pixels > 0);
        }
        assertTrue(faces.getFirst().start() > c.red && faces.getFirst().end() < c.breath);
        assertTrue(out.all().stream().noneMatch(x -> x.mode().equals("Safe")));
        assertTrue(out.all().stream().anyMatch(x -> x.rule().equals("Witness occlusion")));
        assertTrue(out.all().stream().anyMatch(x -> x.rule().equals("Reflected face")));
        FerrySet s = c.set(c.clue, "Safe");
        assertEquals(5, Crossing.sight(s, c.witness(s), false, true).visible());
        assertEquals(0, Crossing.sight(s, c.witness(s), true, true).visible());
    }
    @Test
    void deckContactAndEventBeforeTelling() {
        var c = cut("B");
        var a = c.set(0, "Safe");
        var b = c.set(c.last, "Safe");
        assertEquals(a.foot.sub(a.deck).x(), b.foot.sub(b.deck).x(), 1e-9);
        assertTrue(a.foot.sub(b.foot).len() > 1);
        assertEquals(a.foot.x(), c.set(c.last, "Foot slide").foot.x(), 1e-9);
        var events = List.of(new Crossing.Event(5, "cloak", "borrower", "keeper"),
            new Crossing.Event(2, "cloak", "keeper", "borrower"));
        assertEquals("borrower", Crossing.ownerAt(events, 3));
        assertEquals("keeper", Crossing.ownerAt(events, 7));
        assertEquals("unknown", c.wetness(c.last, "Safe"));
        assertEquals("dry", c.wetness(c.last, "Dry boarding"));
        assertEquals("wet", c.wetness(c.last, "Water contact"));
        assertTrue(
            Crossing.hemHeight(c.set(c.last, "Water contact")) > 0, "Wetness survives leaving the water");
    }
    @Test
    void rateAndHalfOpenCuts() {
        var a = cut("A");
        var b = cut("B");
        assertEquals(672, a.end);
        assertEquals(96, b.end - a.end);
        assertEquals("03", a.shot(a.red).id());
        assertEquals("02", a.shot(a.red - 1).id());
        assertThrows(NoSuchElementException.class, () -> a.shot(a.end));
        var rate = new Season(24000, 1001, 16, 9, 1);
        assertEquals(2398, rate.boundary(100));
        var ntsc = new Crossing("A", List.of("rope", "oar", "red", "hood", "breath", "lastA"),
            List.of(5, 4, 6, 5, 5, 3), rate, a.events);
        assertEquals(rate.boundary(28), ntsc.end);
        assertThrows(IllegalArgumentException.class, () -> new Season(25, 0, 16, 9, 1));
    }
    @Test
    void projectionAndLockedLook() {
        Camera cam = new Camera(v(0, 1, 4), v(0, 1, 0), 90);
        assertArrayEquals(new double[] {0, 0, 4}, cam.project(v(0, 1, 0)), 1e-12);
        assertEquals(9.0 / 16, cam.project(v(4, 1, 0))[0], 1e-12);
        var c = cut("A");
        var s = c.set(c.clue, "Safe");
        cam = c.camera(c.clue, s, "Safe");
        var paint = FrameArt.render(s, cam, false);
        var ink = FrameArt.render(s, cam, true);
        assertArrayEquals(paint.depth, ink.depth);
        assertArrayEquals(paint.material, ink.material);
        assertFalse(Arrays.equals(paint.rgb, ink.rgb));
        assertEquals(false, paint.separation().get("review"));
        assertEquals(true, ink.separation().get("review"));
        assertEquals(0L, paint.separation().get("visibleFacePixels"));
        assertEquals(0L, ink.separation().get("visibleFacePixels"));
    }
    @Test
    void axisAndSoundControls() {
        var c = cut("B");
        var out = new Crossing.Findings();
        var s = c.set(c.breath, "Safe");
        c.sample(c.breath, s, out);
        c.sample(c.last, c.set(c.last, "Safe"), out);
        var modes = out.all().stream().map(Crossing.Finding::mode).toList();
        for (var mode : List.of("Reverse axis", "Hand conflict", "Foot slide", "Oar over silence",
                 "Missing transfer", "Dropped frame", "Duplicate frame", "Unsupported dry cut"))
            assertTrue(modes.contains(mode), mode);
        assertFalse(modes.contains("Neutral reset"));
        var neutral = c.camera(c.breath, s, "Neutral reset");
        assertEquals(0, Crossing.screenMotion(neutral, neutral.aim()), 1e-9);
    }
}
