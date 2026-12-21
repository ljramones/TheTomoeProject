package tomoe.direction;

import static tomoe.direction.Space.*;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;

/** A depth-buffered local look study. Outlines only use the nearest visible surface. */
public final class FrameArt {
    final int w, h, fullWidth, fullHeight, left, top;
    final int[] rgb, material;
    final double[] depth;
    final Camera cam;
    final boolean dark;
    static final V LIGHT = v(-.38, .82, .42).unit();
    private FrameArt(int fullWidth, int fullHeight, int left, int top, int w, int h, Camera cam, boolean dark,
        boolean scenery) {
        this.fullWidth = fullWidth;
        this.fullHeight = fullHeight;
        this.left = left;
        this.top = top;
        this.w = w;
        this.h = h;
        this.cam = cam;
        this.dark = dark;
        rgb = new int[w * h];
        material = new int[w * h];
        depth = new double[w * h];
        Arrays.fill(depth, Double.POSITIVE_INFINITY);
        if (!scenery)
            return;
        V forward = cam.aim().sub(cam.eye()).unit(), right = forward.cross(UP).unit(),
          up = right.cross(forward);
        double scale = 1 / Math.tan(Math.toRadians(cam.fov() / 2));
        for (int x = 0; x < w; x++) {
            V column = forward.add(right.mul(((x + .5) * 2 / w - 1) * cam.aspect() / scale));
            double bearing = Math.atan2(column.x(), -column.z());
            double near = .033 + .024 * Math.sin(bearing * 7) + .015 * Math.cos(bearing * 15)
                + .004 * Math.sin(bearing * 63);
            double far = .065 + .025 * Math.cos(bearing * 8) + .012 * Math.sin(bearing * 19);
            for (int y = 0; y < h; y++) {
                V ray = column.add(up.mul((1 - (y + .5) * 2 / h) / scale));
                double r, g, b;
                if (ray.y() < -.012) {
                    depth[y * w + x] = (FerrySet.WATER_Y - cam.eye().y()) / ray.y();
                    V water = cam.eye().add(ray.mul(-cam.eye().y() / ray.y()));
                    double wave = Math.sin(water.z() * 12 + Math.sin(water.x() * 1.3) * 1.6)
                        + .36 * Math.sin(water.z() * 31 + water.x() * 2.4);
                    double glint = wave > 1 ? 8 + 7 * Math.cos(water.x() * .5) : 0;
                    r = 49 + wave * 2.7 + glint;
                    g = 77 + wave * 3.9 + glint;
                    b = 86 + wave * 3.7 + glint;
                } else if (ray.y() < near) {
                    r = 46;
                    g = 66;
                    b = 71;
                } else if (ray.y() < far) {
                    r = 70;
                    g = 89;
                    b = 95;
                } else {
                    double height = Math.clamp(ray.y(), 0, .9);
                    r = 111 - 76 * height;
                    g = 137 - 81 * height;
                    b = 146 - 75 * height;
                    if (ray.sub(v(-.40, .105, -.92)).len() < .046) {
                        r = 227;
                        g = 222;
                        b = 187;
                    } else if (height > .14 && (x * 71 + y * 173) % 4177 == 3) {
                        r += 51;
                        g += 47;
                        b += 39;
                    }
                }
                double grain = ((x * 13 + y * 7 + (x * y) % 17) % 13 - 6) * .23;
                rgb[y * w + x] = color(
                    r * (dark ? .65 : 1) + grain, g * (dark ? .73 : 1) + grain, b * (dark ? .85 : 1) + grain);
            }
        }
    }
    static int color(double r, double g, double b) {
        return ((int) Math.clamp(r, 0, 255) << 16) | ((int) Math.clamp(g, 0, 255) << 8)
            | (int) Math.clamp(b, 0, 255);
    }
    static int shade(int rgb, double sun, boolean dark) {
        double light = dark ? .43 + Math.floor(sun * 3) * .12 : .68 + .32 * sun;
        return color(((rgb >> 16) & 255) * light * (dark ? .85 : 1.08), ((rgb >> 8) & 255) * light,
            (rgb & 255) * light * (dark ? 1.10 : 1.01));
    }
    void triangle(V a, V b, V c, double[] pa, double[] pb, double[] pc, int mat, int base) {
        if (pa[2] < .065 || pb[2] < .065 || pc[2] < .065)
            return;
        double ax = (pa[0] + 1) * fullWidth / 2 - left, ay = (1 - pa[1]) * fullHeight / 2 - top;
        double bx = (pb[0] + 1) * fullWidth / 2 - left, by = (1 - pb[1]) * fullHeight / 2 - top;
        double cx = (pc[0] + 1) * fullWidth / 2 - left, cy = (1 - pc[1]) * fullHeight / 2 - top;
        double det = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
        if (Math.abs(det) < .00001)
            return;
        double sun = Math.abs(b.sub(a).cross(c.sub(a)).unit().dot(LIGHT));
        int ink = shade(base, sun, dark);
        for (int y = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy))));
            y <= Math.min(h - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy)))); y++)
            for (int x = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx))));
                x <= Math.min(w - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx)))); x++) {
                double u = ((by - cy) * (x + .5 - cx) + (cx - bx) * (y + .5 - cy)) / det;
                double v = ((cy - ay) * (x + .5 - cx) + (ax - cx) * (y + .5 - cy)) / det, wgt = 1 - u - v;
                if (Math.min(u, Math.min(v, wgt)) < 0)
                    continue;
                int i = y * w + x;
                double z = 1 / (u / pa[2] + v / pb[2] + wgt / pc[2]);
                if (z < depth[i]) {
                    depth[i] = z;
                    rgb[i] = ink;
                    material[i] = mat;
                }
            }
    }
    private static boolean sensitive(int id) {
        return id == "concealed face".hashCode() || id == "concealed eye".hashCode();
    }
    private void geometry(FerrySet s) {
        for (var node : s.nodes.values()) {
            if (node.mesh() == null)
                continue;
            var mesh = MESHES.get(node.mesh());
            var pose = s.world.get(node.id());
            var points = mesh.vertices().stream().map(pose::point).toList();
            var projected = points.stream().map(cam::project).toList();
            double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = -minX, maxY = -minX;
            for (var p : projected)
                if (p[2] >= .065) {
                    double x = (p[0] + 1) * fullWidth / 2, y = (1 - p[1]) * fullHeight / 2;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                }
            if (maxX < left || maxY < top || minX >= left + w || minY >= top + h)
                continue;
            int base = Integer.parseInt(FerrySet.PALETTE.get(node.material()).substring(1), 16);
            String label = node.id().equals("p.face") ? "concealed face"
                : node.id().startsWith("p.eye")       ? "concealed eye"
                                                      : node.material();
            for (int[] t : mesh.triangles())
                triangle(points.get(t[0]), points.get(t[1]), points.get(t[2]), projected.get(t[0]),
                    projected.get(t[1]), projected.get(t[2]), label.hashCode(), base);
        }
    }
    /** Exact crop of the same 640-wide raster. Catch even a cheek edge between the five sight rays. */
    static int facePixels(FerrySet s, Camera cam) {
        int fw = 640, fh = (int) Math.round(fw / cam.aspect()), left = fw, top = fh, right = 0, bottom = 0;
        for (String id : List.of("p.face", "p.eye1", "p.eye-1")) {
            var pose = s.world.get(id);
            for (V v : MESHES.get("oval").vertices()) {
                var p = cam.project(pose.point(v));
                if (p[2] < .065)
                    continue;
                double x = (p[0] + 1) * fw / 2, y = (1 - p[1]) * fh / 2;
                left = Math.min(left, (int) Math.floor(x));
                top = Math.min(top, (int) Math.floor(y));
                right = Math.max(right, (int) Math.ceil(x));
                bottom = Math.max(bottom, (int) Math.ceil(y));
            }
        }
        left = Math.max(0, left);
        top = Math.max(0, top);
        right = Math.min(fw, right);
        bottom = Math.min(fh, bottom);
        if (right <= left || bottom <= top)
            return 0;
        var art = new FrameArt(fw, fh, left, top, right - left, bottom - top, cam, false, false);
        art.geometry(s);
        return (int) Arrays.stream(art.material).filter(FrameArt::sensitive).count();
    }
    public static FrameArt render(FerrySet s, Camera c, boolean dark) {
        int h = (int) Math.round(640 / c.aspect());
        FrameArt art = new FrameArt(640, h, 0, 0, 640, h, c, dark, true);
        art.geometry(s);
        for (int y = 1; y < art.h - 1; y++)
            for (int x = 1; x < art.w - 1; x++) {
                int i = y * art.w + x, id = art.material[i];
                if (id != 0 && (art.material[i - 1] != id || art.material[i - art.w] != id)
                    && (!dark || (x + y) % 7 > 1)) {
                    int c0 = art.rgb[i];
                    double k = dark ? .55 : .78;
                    art.rgb[i] = color((c0 >> 16 & 255) * k, (c0 >> 8 & 255) * k, (c0 & 255) * k);
                }
            }
        return art;
    }
    public void write(Path p) throws Exception {
        var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, rgb, 0, w);
        ImageIO.write(img, "png", p.toFile());
    }
    static double linear(int u) {
        double s = u / 255.0;
        return s <= .04045 ? s / 12.92 : Math.pow((s + .055) / 1.055, 2.4);
    }
    public Map<String, Object> separation() {
        double[] cloth = new double[3], surround = new double[3];
        int n = 0, m = 0;
        for (int i = 1; i < rgb.length - 1; i++)
            if (material[i] == "cloth".hashCode()) {
                n++;
                for (int k = 0; k < 3; k++) cloth[k] += linear((rgb[i] >> (16 - k * 8)) & 255);
                for (int j : new int[] {i - 1, i + 1, i - w, i + w})
                    if (j >= 0 && j < rgb.length && material[j] != material[i]) {
                        m++;
                        for (int k = 0; k < 3; k++) surround[k] += linear((rgb[j] >> (16 - k * 8)) & 255);
                    }
            }
        if (m == 0 || n == 0)
            return Map.of("pixels", n, "review", true);
        double distance = 0;
        for (int k = 0; k < 3; k++) {
            cloth[k] /= n;
            surround[k] /= m;
            distance += Math.pow(cloth[k] - surround[k], 2);
        }
        double luma = .2126 * cloth[0] + .7152 * cloth[1] + .0722 * cloth[2];
        double bg = .2126 * surround[0] + .7152 * surround[1] + .0722 * surround[2];
        return Map.of("pixels", n, "luminance", luma, "background", bg, "separation", Math.sqrt(distance),
            "review", Math.sqrt(distance) < .105, "visibleFacePixels",
            Arrays.stream(material).filter(FrameArt::sensitive).count());
    }
}
