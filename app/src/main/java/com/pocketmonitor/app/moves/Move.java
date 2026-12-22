package com.pocketmonitor.app.moves;

/**
 * One camera move: what the tutorial says and how its animation runs. The world is in metres,
 * with x to the right, y up and z away from where the camera starts.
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
        /** Where the subject faces, in degrees: 0 towards where the camera starts, 90 to the right. */
        public double facing;
        /** How far the subject has walked, for the swing of the legs. */
        public double walked;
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

    interface Path {
        void at(double t, Pose pose);
    }

    public String name;
    public String summary;
    public String level;
    public boolean monopod;
    /** Gimbal actions, as numbered in {@code CameraSettings.GIMBAL_ACTIONS}. */
    public int follow;
    public int speed;
    public double zoom = 1;
    /** How high the camera points while filming, in degrees above level. */
    public double tilt;
    /** The turn the gimbal makes by itself, in degrees to the right of where it started; 0 to 0 holds. */
    public double panFrom;
    public double panTo;
    /** How long the camera's own part takes. */
    public double seconds = 8;
    /** The zoom the camera ends on, when it zooms by itself; the same as {@link #zoom} otherwise. */
    public double zoomTo = 1;
    /** What the camera does during the move, in words. */
    public String cameraPart = "holds steady and level while you move.";
    public String[] before;
    public Step[] steps;
    /** True when the map is drawn from the side, to show height. */
    public boolean sideMap;
    /** Things standing near the camera: {x, z, width, height}. */
    double[][] blocks = new double[0][];
    Path path;

    /** True when the gimbal or the zoom moves by itself, so there is something to start. */
    public boolean moves() {
        return panFrom != panTo || zoomTo != zoom;
    }

    /** The pose {@code progress} (0..1) of the way through the move, eased in and out. */
    public Pose pose(double progress) {
        double t = Math.max(0, Math.min(1, progress));
        Pose pose = new Pose();
        path.at(t * t * (3 - 2 * t), pose);
        return pose;
    }
}
