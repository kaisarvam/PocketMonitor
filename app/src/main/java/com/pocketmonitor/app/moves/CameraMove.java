package com.pocketmonitor.app.moves;

/** Where the gimbal and the zoom should be during the part of a move the camera does by itself. */
final class CameraMove {
    static final double PAN_LOW = com.pocketmonitor.app.protocol.CameraSettings.PAN_LOW;
    static final double PAN_HIGH = com.pocketmonitor.app.protocol.CameraSettings.PAN_HIGH;

    private final Move move;
    private final double centre;

    /** {@code pan} is where the gimbal points now; it is shifted if the turn would not fit from there. */
    CameraMove(Move move, double pan) {
        this.move = move;
        double low = PAN_LOW - Math.min(move.panFrom, move.panTo);
        double high = PAN_HIGH - Math.max(move.panFrom, move.panTo);
        centre = Math.max(low, Math.min(high, pan));
    }

    double pan(double progress) {
        return centre + move.panFrom + (move.panTo - move.panFrom) * eased(progress);
    }

    double zoom(double progress) {
        return move.zoom + (move.zoomTo - move.zoom) * eased(progress);
    }

    /** The same easing as the animation, so the camera matches what was shown. */
    private static double eased(double progress) {
        double t = Math.max(0, Math.min(1, progress));
        return t * t * (3 - 2 * t);
    }
}
