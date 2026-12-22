package com.pocketmonitor.app.moves;

/** The camera of the animation: turns world points into points on a picture. */
final class Lens {
    /** Focal length as a share of the picture's width at 1×. */
    private static final double FOCAL = 0.7;
    static final double NEAR = 0.15;

    private final Move.Pose pose;
    private final double width;
    private final double height;
    private final double[] forward = new double[3];
    private final double[] right = new double[3];
    private final double[] up = new double[3];

    Lens(Move.Pose pose, double width, double height) {
        this.pose = pose;
        this.width = width;
        this.height = height;
        double x = pose.aimX - pose.camX;
        double y = pose.aimY - pose.camY;
        double z = pose.aimZ - pose.camZ;
        double length = Math.sqrt(x * x + y * y + z * z);
        forward[0] = x / length;
        forward[1] = y / length;
        forward[2] = z / length;
        double flat = Math.hypot(forward[0], forward[2]);
        right[0] = forward[2] / flat;
        right[2] = -forward[0] / flat;
        up[0] = forward[1] * right[2] - forward[2] * right[1];
        up[1] = forward[2] * right[0] - forward[0] * right[2];
        up[2] = forward[0] * right[1] - forward[1] * right[0];
    }

    /** The point as the camera sees it: {across, up, ahead} in metres. */
    double[] view(double x, double y, double z) {
        double dx = x - pose.camX;
        double dy = y - pose.camY;
        double dz = z - pose.camZ;
        return new double[] {dx * right[0] + dy * right[1] + dz * right[2],
            dx * up[0] + dy * up[1] + dz * up[2], dx * forward[0] + dy * forward[1] + dz * forward[2]};
    }

    /** A viewed point with {@code ahead >= NEAR}, placed on the picture: {x, y}. */
    float[] screen(double[] view) {
        double scale = FOCAL * width * pose.zoom / view[2];
        return new float[] {(float) (width / 2 + view[0] * scale), (float) (height / 2 - view[1] * scale)};
    }

    float horizon() {
        double flat = Math.hypot(forward[0], forward[2]);
        return (float) (height / 2 + FOCAL * width * pose.zoom * forward[1] / flat);
    }
}
