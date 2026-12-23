package com.pocketmonitor.app.video;

/** Exposure for the super resolution shots, judged from the brightness of the live picture. */
public final class SuperMeter {
    /** Where the average of a balanced picture sits, 0 black to 1 white. */
    private static final double MIDDLE = 0.40;
    /** A picture is not darkened past this average to save highlights: a bare lamp stays white. */
    private static final double DARKEST = 0.24;
    /** The share of the picture that may be pure white. */
    private static final double WHITE_ALLOWED = 0.02;

    private SuperMeter() {}

    /**
     * How far to move the exposure, in thirds of a stop (positive is brighter), from the counts of
     * dark to bright pixels; 0 when it is right.
     */
    public static int correction(int[] bins) {
        double total = 0;
        double sum = 0;
        double white = 0;
        for (int i = 0; i < bins.length; i++) {
            total += bins[i];
            sum += bins[i] * (i + 0.5) / bins.length;
            if (i >= bins.length - 2) {
                white += bins[i];
            }
        }
        if (total == 0) {
            return 0;
        }
        double mean = Math.max(0.01, sum / total);
        // The picture is gamma encoded: a stop of light is much less than a doubling of its value.
        double stops = 2.2 * log2(MIDDLE / mean);
        if (white / total > WHITE_ALLOWED && mean > DARKEST) {
            stops = Math.min(stops, -Math.min(1.5, 0.5 + 0.5 * log2(white / total / WHITE_ALLOWED)));
        } else if (white / total > WHITE_ALLOWED) {
            stops = Math.min(stops, 0);
        }
        stops = Math.max(-2, Math.min(2, stops));
        return Math.abs(stops) < 0.3 ? 0 : (int) Math.round(stops * 3);
    }

    private static double log2(double v) {
        return Math.log(v) / Math.log(2);
    }
}
