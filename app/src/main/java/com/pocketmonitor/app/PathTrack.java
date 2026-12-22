package com.pocketmonitor.app;

import java.util.ArrayList;
import java.util.List;

/**
 * A line of gimbal poses walked from one end to the other at a gentle pace. The gimbal is always told a
 * point on the line itself, so it traces the shape drawn and never cuts across it.
 */
final class PathTrack {
    /** How quickly the walk speeds up and slows down, in degrees per second each second. */
    private static final double GAIN = 5;
    private static final double SPACING = 0.5;

    private final List<double[]> points = new ArrayList<>(); // pan, tilt
    private final List<Double> along = new ArrayList<>();    // degrees from the start
    private double done;
    private double speed;

    PathTrack(double pan, double tilt) {
        points.add(new double[] {pan, tilt});
        along.add(0.0);
    }

    void add(double pan, double tilt) {
        double[] last = points.get(points.size() - 1);
        double far = Math.hypot(pan - last[0], tilt - last[1]);
        if (far < SPACING) {
            return;
        }
        points.add(new double[] {pan, tilt});
        along.add(length() + far);
    }

    /** The same line walked from its far end, not yet started. */
    PathTrack reversed() {
        double[] end = points.get(points.size() - 1);
        PathTrack back = new PathTrack(end[0], end[1]);
        for (int i = points.size() - 2; i >= 0; i--) {
            back.add(points.get(i)[0], points.get(i)[1]);
        }
        return back;
    }

    double length() {
        return along.get(along.size() - 1);
    }

    /** The pose {@code distance} degrees along the line. */
    double[] at(double distance) {
        int i = 1;
        while (i < points.size() - 1 && along.get(i) < distance) {
            i++;
        }
        if (points.size() == 1) {
            return points.get(0).clone();
        }
        double f = Math.max(0, Math.min(1, (distance - along.get(i - 1)) / (along.get(i) - along.get(i - 1))));
        double[] a = points.get(i - 1);
        double[] b = points.get(i);
        return new double[] {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f};
    }

    /**
     * Walks on for {@code seconds} at up to {@code pace} degrees per second, easing to a stop at the end,
     * and returns where to aim: {@code ahead} seconds further on, as the gimbal takes that long to arrive.
     */
    double[] step(double seconds, double pace, double ahead) {
        double left = Math.max(0, length() - done);
        double wanted = Math.min(pace / (1 + turn(done - 0.5, done + 2.5) / 35), Math.max(0.8, Math.sqrt(2 * GAIN * left)));
        speed += Math.max(-2 * GAIN * seconds, Math.min(GAIN * seconds, wanted - speed));
        done = Math.min(length(), done + speed * seconds);
        return at(done + speed * ahead);
    }

    /** How many degrees the line changes direction between two distances along it. */
    private double turn(double from, double to) {
        double total = 0;
        for (int i = 1; i < points.size() - 1; i++) {
            if (along.get(i) < from || along.get(i) > to) {
                continue;
            }
            double[] a = points.get(i - 1);
            double[] b = points.get(i);
            double[] c = points.get(i + 1);
            double change = Math.toDegrees(Math.atan2(c[1] - b[1], c[0] - b[0]) - Math.atan2(b[1] - a[1], b[0] - a[0]));
            total += Math.abs(change - 360 * Math.round(change / 360));
        }
        return total;
    }

    boolean finished() {
        return done >= length();
    }

    double done() {
        return done;
    }
}
