package tomoe.direction;

import com.google.gson.*;
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** New private key poses for the three scenes outside the directed crossing. */
public final class StoryDrawings {
    final Graphics2D g;
    final BufferedImage image = new BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB);
    StoryDrawings() {
        g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(2.0 / 3, 2.0 / 3);
    }
    Color c(String hex) {
        return Color.decode("#" + hex);
    }
    void rect(String col, int x, int y, int w, int h) {
        g.setColor(c(col));
        g.fillRect(x, y, w, h);
    }
    void oval(String col, double x, double y, double w, double h) {
        g.setColor(c(col));
        g.fill(new Ellipse2D.Double(x, y, w, h));
    }
    void poly(String col, double... pts) {
        var p = new Path2D.Double();
        p.moveTo(pts[0], pts[1]);
        for (int i = 2; i < pts.length; i += 2) p.lineTo(pts[i], pts[i + 1]);
        p.closePath();
        g.setColor(c(col));
        g.fill(p);
    }
    void line(String col, double w, double x, double y, double xx, double yy) {
        g.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(c(col));
        g.draw(new Line2D.Double(x, y, xx, yy));
    }
    void sky(String top, String bottom) {
        g.setPaint(new GradientPaint(0, 0, c(top), 0, 430, c(bottom)));
        g.fillRect(0, 0, 960, 540);
    }
    void hills(boolean dawn) {
        sky(dawn ? "849898" : "706579", dawn ? "f3d9aa" : "efb27f");
        oval(dawn ? "ead2a4" : "f3c79b", 134, 99, 52, 52);
        poly("7e8582", 0, 242, 95, 169, 175, 212, 263, 149, 407, 222, 496, 185, 599, 228, 748, 159, 851, 213,
            960, 160, 960, 335, 0, 335);
        poly("546a69", 0, 259, 141, 200, 239, 240, 365, 195, 493, 250, 584, 203, 680, 254, 801, 219, 960, 251,
            960, 349, 0, 349);
        rect("768d89", 0, 292, 960, 145);
        for (int i = 0; i < 38; i++) {
            int x = i * 127 % 950, y = 304 + i * 23 % 107;
            line("99a59a", 2, x, y, x + 18 + i % 40, y);
        }
        poly("414d44", 0, 386, 177, 368, 336, 395, 490, 374, 652, 427, 960, 425, 960, 540, 0, 540);
    }
    void boards(String bg, String seam, int left, int right) {
        rect(bg, left, 0, right - left, 540);
        for (int x = left + 7; x < right; x += 62) {
            line(seam, 3, x, 0, x + 3, 540);
            line(seam, 1, x + 13, 91, x + 10, 264);
        }
    }
    void figure(double x, double foot, double size, int face, String robe, String sash, double armX,
        double armY, boolean bun) {
        var old = g.getTransform();
        g.translate(x, foot);
        g.scale(face * size, size);
        oval("383d38", -47, -8, 111, 18);
        poly("373d3c", -28, -91, 24, -91, 38, -11, 20, -5, 2, -62, -9, -6, -30, -5);
        line("423b35", 12, -28, -4, -7, -4);
        line("423b35", 12, 18, -4, 39, -4);
        poly(robe, -29, -182, 6, -190, 31, -167, 27, -124, 49, -46, 13, -39, -42, -43, -29, -118);
        poly("373e3d", -23, -176, -12, -180, 13, -140, -15, -123, -27, -133);
        poly(sash, -29, -126, 28, -131, 31, -116, -30, -109);
        poly("c59873", -2, -195, 16, -202, 16, -180, 6, -173, -7, -182);
        poly("cbab88", -19, -221, -12, -245, 10, -249, 26, -235, 26, -224, 33, -217, 26, -215, 23, -200, 9,
            -195, -11, -202);
        poly("383835", -24, -221, -21, -244, -6, -254, 13, -251, 25, -239, 25, -232, 17, -235, 9, -225, -4,
            -223, -9, -207, -18, -203);
        if (bun) {
            oval("383835", -35, -247, 22, 25);
            line("887a63", 2, -27, -239, -44, -242);
        }
        line("554738", 2, 17, -224, 23, -224);
        line(robe, 19, 4, -168, armX * .43 - 3, armY * .38 - 90);
        line(robe, 15, armX * .43 - 3, armY * .38 - 90, armX - 3, armY + 3);
        oval("caa080", armX - 6, armY - 5, 14, 11);
        g.setTransform(old);
    }
    void cloak(double x, double y, double w, double v) {
        poly("823f3a", x, y, x + 18, y - 3, x + w * .35, y + 17, x + w, y + 15 + v, x + w * .88, y + 58 + v,
            x + w * .49, y + 85, x + 11, y + 102, x - 7, y + 76);
        poly("a45248", x + 5, y + 2, x + 20, y, x + w * .6, y + 24, x + w, y + 15 + v, x + w * .82,
            y + 35 + v, x + w * .27, y + 47, x + 9, y + 90);
        line("bc7460", 2, x + 12, y + 5, x + w * .7, y + 27);
    }
    void dusk(String key, double t) {
        hills(false);
        boards("594d42", "493d34", 0, 294);
        boards("52483e", "423b34", 688, 961);
        rect("393a32", 0, 0, 960, 38);
        rect("3f382f", 265, 0, 31, 457);
        rect("403a32", 670, 0, 30, 457);
        poly("6f5b47", 0, 443, 960, 413, 960, 540, 0, 540);
        for (int i = 0; i < 7; i++) line("514838", 2, i * 183 - 100, 540, 341 + i * 72, 432);
        double close = key.equals("latch") ? t : .12;
        int edge = (int) (324 + 315 * close);
        boards("6b5644", "514438", 295, edge);
        rect("473b32", edge - 9, 0, 10, 440);
        rect("4b4035", 714, 190, 151, 13);
        line("c09e71", 8, 745, 193, 754, 183);
        double x = key.equals("hook") ? 514 - 24 * Math.sin(t * Math.PI) : key.equals("fold") ? 500 : 615;
        double hand = key.equals("peg") ? 80 : 52;
        figure(x, 462, 1.33, 1, "686e60", "958461", hand, key.equals("peg") ? -195 : -137, false);
        if (key.equals("hook"))
            cloak(x - 29, 214, 97 + 27 * t, 27);
        if (key.equals("fold"))
            cloak(x + 27, 271, 64 + 86 * Math.sin(t * Math.PI), -35 * Math.sin(t * Math.PI));
        if (key.equals("peg"))
            cloak(745, 191, 22 + 32 * (1 - t), 10);
        if (key.equals("latch"))
            cloak(745, 191, 23, 10);
        line("b19d77", 7, edge - 25, 290, edge + 6, 290 + close * 8);
    }
    void watch(String key, double t) {
        sky("31434a", "746957");
        boards("444644", "353b3b", 0, 385);
        boards("565146", "44443e", 599, 960);
        rect("293b3e", 360, 30, 266, 392);
        rect("78908c", 382, 52, 221, 310);
        for (int i = 0; i < 4; i++) rect("414e4c", 390 + i * 65, 52, 6, 315);
        rect("393f3b", 0, 416, 960, 124);
        rect("373c38", 0, 0, 960, 42);
        figure(253, 425, 1.19, 1, "758b87", "bd9b70", 41, -143, true);
        double hand = key.equals("still") ? Math.min(1, t * 2.5) : 0;
        figure(700, 411, 1.21, -1, "646e66", "a39673", 52 + 29 * hand, -103 + 14 * hand, false);
        poly("74634e", 320, 349, 775, 329, 908, 375, 407, 407);
        poly("48473b", 407, 407, 908, 375, 903, 400, 411, 432);
        poly("3e4137", 436, 423, 462, 420, 453, 526, 431, 528);
        poly("414438", 835, 397, 864, 394, 880, 506, 858, 511);
        double rock = key.equals("cup") ? Math.sin(t * 17) * .13 * (1 - t) : 0;
        var prev = g.getTransform();
        g.rotate(rock, 601, 353);
        poly("697a76", 580, 328, 623, 326, 621, 354, 585, 356);
        oval("b2b5a0", 578, 323, 47, 10);
        oval("52615c", 582, 325, 38, 5);
        g.setTransform(prev);
        if (hand > 0) {
            line("697468", 14, 666, 306, 609, 322 + hand * 2);
            line("cfac84", 5, 610, 320, 602, 320 + hand * 6);
        }
    }
    void dawn(String key, double t) {
        hills(true);
        boards("615548", "50483c", 488, 960);
        rect("383b34", 543, 67, 261, 394);
        rect("47453a", 567, 88, 212, 353);
        rect("8c7859", 677, 165, 83, 9);
        line("c0a67e", 6, 712, 166, 720, 157);
        poly("4a4a3f", 424, 73, 538, 12, 944, 0, 960, 62, 770, 77);
        poly("a09275", 0, 507, 234, 427, 562, 404, 771, 451, 405, 501, 268, 540, 0, 540);
        double walk = key.equals("step") ? Math.min(1, t) : 1;
        figure(288 + 82 * walk, 473, 1.2, 1, "646e66", "a39673", 32 + walk * 12, -108, false);
        figure(632, 448, 1.15, key.equals("door") && t > .48 ? 1 : -1, "686e60", "958461", 36, -134, false);
    }
    public static void main(String[] args) throws Exception {
        var jobs = AnimaticFrames.read(Path.of(args[0])).getAsJsonArray("drawingJobs");
        Path root = Path.of(args[1]);
        for (var j : jobs) {
            var row = j.getAsJsonObject();
            String key = row.get("key").getAsString(), scene = row.get("scene").getAsString();
            int frames = row.get("frames").getAsInt();
            var dir = Files.createDirectories(root.resolve(key));
            for (int f = 0; f < frames; f += 2) {
                var a = new StoryDrawings();
                double t = (double) f / Math.max(1, frames - 2);
                switch (scene) {
                    case "dusk" -> a.dusk(key, t);
                    case "account" -> a.watch(key, t);
                    case "dawn" -> a.dawn(key, t);
                    default -> throw new IllegalArgumentException("Unstaged scene");
                }
                a.g.dispose();
                ImageIO.write(a.image, "png", dir.resolve(AnimaticFrames.name(f)).toFile());
            }
        }
    }
}
