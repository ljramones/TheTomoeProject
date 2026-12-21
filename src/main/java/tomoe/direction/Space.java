package tomoe.direction;

import java.util.*;

/** Right-handed metres, east +X, up +Y, north -Z. Vertical FOV, 16:9. */
public final class Space {
    public record V(double x, double y, double z) {
        public V add(V b) {
            return v(x + b.x, y + b.y, z + b.z);
        }
        public V sub(V b) {
            return v(x - b.x, y - b.y, z - b.z);
        }
        public V mul(double k) {
            return v(x * k, y * k, z * k);
        }
        public double dot(V b) {
            return x * b.x + y * b.y + z * b.z;
        }
        public V cross(V b) {
            return v(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x);
        }
        public double len() {
            return Math.sqrt(dot(this));
        }
        public V unit() {
            double n = len();
            return n < 1e-10 ? ZERO : mul(1 / n);
        }
        public V mix(V b, double t) {
            return mul(1 - t).add(b.mul(t));
        }
        public double[] array() {
            return new double[] {x, y, z};
        }
    }
    public static V v(double x, double y, double z) {
        return new V(x, y, z);
    }
    public static final V ZERO = v(0, 0, 0), UP = v(0, 1, 0);
    public static double clamp(double x) {
        return Math.max(0, Math.min(1, x));
    }
    public record Pose(V origin, V right, V up, V back) {
        public V vector(V p) {
            return right.mul(p.x).add(up.mul(p.y)).add(back.mul(p.z));
        }
        public V point(V p) {
            return origin.add(vector(p));
        }
        public Pose child(Pose b) {
            return new Pose(point(b.origin), vector(b.right), vector(b.up), vector(b.back));
        }
        public double[] array() {
            return new double[] {origin.x, origin.y, origin.z, right.x, right.y, right.z, up.x, up.y, up.z,
                back.x, back.y, back.z};
        }
    }
    public static Pose box(V center, double w, double h, double d) {
        return new Pose(center, v(w, 0, 0), v(0, h, 0), v(0, 0, d));
    }
    public static Pose limb(V a, V b, double width, double depth) {
        V axis = b.sub(a), right = axis.unit().cross(v(0, 0, 1)).unit();
        if (right.len() < .01)
            right = v(1, 0, 0);
        return new Pose(a.mix(b, .5), right.mul(width), axis, right.cross(axis.unit()).mul(depth));
    }
    public record Camera(V eye, V aim, double fov, double aspect) {
        public Camera(V eye, V aim, double fov) {
            this(eye, aim, fov, 16.0 / 9);
        }
        public double[] project(V p) {
            V forward = aim.sub(eye).unit(), right = forward.cross(UP).unit(), up = right.cross(forward);
            V q = p.sub(eye);
            double depth = q.dot(forward), s = 1 / Math.tan(Math.toRadians(fov / 2));
            return new double[] {q.dot(right) * s / (depth * aspect), q.dot(up) * s / depth, depth};
        }
        public double[] values() {
            return new double[] {eye.x, eye.y, eye.z, aim.x, aim.y, aim.z, fov, aspect};
        }
    }
    public record Mesh(List<V> vertices, List<int[]> triangles) {}
    static Mesh cube() {
        var pts = new ArrayList<V>();
        for (int k = 0; k < 8; k++) pts.add(v((k & 1) - .5, ((k >> 1) & 1) - .5, ((k >> 2) & 1) - .5));
        return new Mesh(pts,
            List.of(new int[] {0, 2, 3}, new int[] {0, 3, 1}, new int[] {4, 5, 7}, new int[] {4, 7, 6},
                new int[] {0, 4, 6}, new int[] {0, 6, 2}, new int[] {1, 3, 7}, new int[] {1, 7, 5},
                new int[] {0, 1, 5}, new int[] {0, 5, 4}, new int[] {2, 6, 7}, new int[] {2, 7, 3}));
    }
    static Mesh rings(double[] ys, double[] radii, int sides, boolean hood) {
        var vertices = new ArrayList<V>();
        var triangles = new ArrayList<int[]>();
        for (int j = 0; j < ys.length; j++)
            for (int k = 0; k < sides; k++) {
                double a = 2 * Math.PI * k / sides;
                vertices.add(v(Math.cos(a) * radii[j], ys[j], Math.sin(a) * radii[j]));
            }
        for (int j = 0; j < ys.length - 1; j++)
            for (int k = 0; k < sides; k++) {
                if (hood && Math.sin((k + .5) * 2 * Math.PI / sides) < -.46 && ys[j] < .22)
                    continue;
                int a = j * sides + k, b = j * sides + (k + 1) % sides;
                triangles.add(new int[] {a, a + sides, b});
                triangles.add(new int[] {b, a + sides, b + sides});
            }
        for (int k = 1; k < sides - 1; k++) {
            triangles.add(new int[] {0, k + 1, k});
            int top = (ys.length - 1) * sides;
            triangles.add(new int[] {top, top + k, top + k + 1});
        }
        return new Mesh(vertices, triangles);
    }
    static Mesh cloth() {
        var pts = new ArrayList<V>();
        var tris = new ArrayList<int[]>();
        for (int j = 0; j < 5; j++)
            for (int i = 0; i < 5; i++) {
                double t = j / 4.0, u = i / 4.0;
                pts.add(v((u - .5) * (.42 + .58 * t) + .22 * t, .5 - t + .14 * t * Math.sin(u * 4.2),
                    .35 * Math.sin(u * 8 + .3 * j) + .15 * t));
                if (i > 0 && j > 0) {
                    int k = j * 5 + i;
                    tris.add(new int[] {k - 6, k - 1, k});
                    tris.add(new int[] {k - 6, k, k - 5});
                }
            }
        return new Mesh(pts, tris);
    }
    public static final Map<String, Mesh> MESHES = Map.of("box", cube(), "fold", cloth(), "oval",
        rings(new double[] {-.5, -.34, 0, .34, .5}, new double[] {.08, .37, .5, .37, .06}, 12, false), "robe",
        rings(new double[] {-.5, -.43, .23, .45, .5}, new double[] {.50, .49, .33, .38, .16}, 12, false),
        "hood",
        rings(new double[] {-.5, -.30, .03, .22, .42, .5}, new double[] {.46, .50, .5, .46, .30, .05}, 16,
            true),
        "hull", rings(new double[] {-.5, -.40, .36, .5}, new double[] {.20, .30, .46, .5}, 16, false), "pine",
        rings(new double[] {-.5, -.48, .5}, new double[] {.05, .5, .01}, 8, false));
    // Segment against the same triangles as the viewer. Return the segment parameter.
    static double hit(V origin, V direction, V a, V b, V c) {
        V ab = b.sub(a), ac = c.sub(a), p = direction.cross(ac);
        double det = ab.dot(p);
        if (Math.abs(det) < 1e-9)
            return 2;
        V s = origin.sub(a);
        double u = s.dot(p) / det;
        if (u < 0 || u > 1)
            return 2;
        V q = s.cross(ab);
        double w = direction.dot(q) / det;
        if (w < 0 || u + w > 1)
            return 2;
        return ac.dot(q) / det;
    }
}
