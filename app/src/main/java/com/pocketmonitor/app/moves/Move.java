package com.pocketmonitor.app.moves;

import java.util.ArrayList;
import java.util.List;

/**
 * One camera move as a tutorial: what to do, which buttons of the app to use, and how its animation runs.
 * Nothing here drives the camera; the operator does. The world is in metres, with x to the right, y up and
 * z away from where the camera starts.
 */
public final class Move {
    /** Where the camera and the subject are at one moment of the move. */
    public static final class Pose {
        public double camX;
        public double camY = 1.4;
        public double camZ = -3;
        public double aimX;
        public double aimY = 1.1;
        public double aimZ;
        public double zoom = 1;
        public double subjectX;
        public double subjectZ;
        /** The subject's height against a person's 1.7 m: small for a thing on a table. */
        public double size = 1;
        /** Where the subject faces, in degrees: 0 towards where the camera starts, 90 to the right. */
        public double facing;
        /** How far the subject has walked, for the swing of the legs. */
        public double walked;
        /** How far the picture leans, in degrees. */
        public double roll;
        /** How much of the picture is blacked out by something on the lens, 0 to 1. */
        public double cover;
        /** How much the picture smears sideways, 0 to 1. */
        public double blur;
    }

    /** One typed instruction and the part of the move that plays while it is shown. */
    public static final class Step {
        public final String text;
        final double from;
        final double to;
        final double seconds;

        Step(String text, double from, double to, double seconds) {
            this.text = text;
            this.from = from;
            this.to = to;
            this.seconds = seconds;
        }
    }

    /** What the hands do in the app while the move is being filmed. */
    public enum Key {
        NONE, PAN_LEFT, PAN_RIGHT, TILT_UP, TILT_DOWN, ZOOM_IN, ZOOM_OUT, SNAP_ZOOM, FLICK_RIGHT
    }

    interface Path {
        void at(double t, Pose pose);
    }

    public final String name;
    public final String category;
    public final String summary;
    public final Step[] steps;
    public String level = "Easy";
    public boolean monopod;
    /** The shooting mode to film in, as the app's mode bar names it. */
    public String mode = "Video";
    /** Gimbal settings, as numbered in {@code CameraSettings.GIMBAL_ACTIONS}. */
    public int follow = 2;
    public int speed = 7;
    /** The zoom button to start on: 1, 3 or 6. */
    public int zoom = 1;
    /** True to turn the camera towards yourself before starting. */
    public boolean selfie;
    /** True to tell the camera to follow the subject before recording. */
    public boolean track;
    /** The keys used in the first and the second half of the move. */
    public Key first = Key.NONE;
    public Key second = Key.NONE;
    /** A stick to hold before recording, to aim the first view, and what to look for. */
    public Key aim = Key.NONE;
    public String aimFor = "";
    /** 0 for one clip; 1 when the clip is cut between the two halves, 2 when a second clip follows both. */
    public int cut;
    public final List<String> before = new ArrayList<>();
    /** True when the map is drawn from the side, to show height. */
    public boolean sideMap;
    /** Things standing near the camera: {x, z, width, height}. */
    double[][] blocks = new double[0][];
    final Path path;

    /** Get ready, two halves of the movement, then how to end it. */
    Move(String category, String name, String summary, String ready, String one, String two, String end, Path path) {
        this.category = category;
        this.name = name;
        this.summary = summary;
        this.path = path;
        steps = new Step[] {new Step(ready, 0, 0, 4), new Step(one, 0, 0.5, 4), new Step(two, 0.5, 1, 4),
            new Step(end, 1, 1, 3.5)};
    }

    Move practice() {
        level = "Needs practice";
        return this;
    }

    Move monopod() {
        monopod = true;
        return this;
    }

    Move mode(String name) {
        mode = name;
        return this;
    }

    Move gimbal(int followMode, int speedSetting) {
        follow = followMode;
        speed = speedSetting;
        return this;
    }

    Move zoom(int button) {
        zoom = button;
        return this;
    }

    Move selfie() {
        selfie = true;
        return this;
    }

    Move track() {
        track = true;
        return this;
    }

    Move keys(Key one, Key two) {
        first = one;
        second = two;
        return this;
    }

    Move aim(Key key, String until) {
        aim = key;
        aimFor = until;
        return this;
    }

    Move cutBetween() {
        cut = 1;
        return this;
    }

    Move cutAfter() {
        cut = 2;
        return this;
    }

    Move check(String... checks) {
        for (String check : checks) {
            before.add(check);
        }
        return this;
    }

    Move blocks(double[]... things) {
        blocks = things;
        return this;
    }

    Move side() {
        sideMap = true;
        return this;
    }

    /** The pose {@code progress} (0..1) of the way through the move, eased in and out. */
    public Pose pose(double progress) {
        double t = Math.max(0, Math.min(1, progress));
        Pose pose = new Pose();
        path.at(t * t * (3 - 2 * t), pose);
        return pose;
    }
}
