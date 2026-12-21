package tomoe.direction;

/** Season timing and lens defaults. Round absolute boundaries only, never individual block lengths. */
public record Season(int numerator, int denominator, int width, int height, double fovScale) {
    public static final Season DEFAULT = new Season(24, 1, 16, 9, 1);
    public Season {
        double rate = (double) numerator / denominator;
        if (denominator < 1 || numerator < 1 || rate < 12 || rate > 60 || width < 1 || height < 1
            || (double) width / height < .5 || (double) width / height > 3
            || !(fovScale >= .7 && fovScale <= 1.4))
            throw new IllegalArgumentException("Invalid season camera or timebase");
    }
    public double fps() {
        return (double) numerator / denominator;
    }
    public double aspect() {
        return (double) width / height;
    }
    public int boundary(long seconds) {
        return Math.toIntExact(Math.round(Math.multiplyExact(seconds, numerator) / (double) denominator));
    }
}
