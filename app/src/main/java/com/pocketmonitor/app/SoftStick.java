package com.pocketmonitor.app;

import com.pocketmonitor.app.protocol.CameraSettings;

/**
 * What the gimbal is told while the joystick is held: it follows the thumb softly, so a move starts and
 * stops without a jolt, and stays below the gimbal's full speed, which looks rushed on film.
 */
final class SoftStick {
    /** The share of the camera's full stick travel used with the joystick pushed to its edge. */
    static final double REACH = 0.5;
    private static final double SOFTNESS = 0.45; // seconds

    /** The distance from an end of the travel at which the joystick starts to brake. */
    private static final double BRAKE = 12; // degrees

    double x;
    double y;
    // Eased as speeds (the camera squares the stick), so the gimbal itself starts and stops softly.
    private double speedX;
    private double speedY;
    private double wantedX;
    private double wantedY;

    void push(double toX, double toY) {
        wantedX = squared(toX * REACH);
        wantedY = squared(toY * REACH);
    }

    /**
     * Moves on by {@code seconds}, braking towards the ends of the travel; {@code pan} and {@code tilt}
     * are where the gimbal is, NaN if unknown. False once the thumb is off and the gimbal is at rest.
     */
    boolean step(double seconds, float pan, float tilt) {
        double share = 1 - Math.exp(-seconds / SOFTNESS);
        speedX += (wantedX - speedX) * share;
        speedY += (wantedY - speedY) * share;
        if (wantedX == 0 && wantedY == 0 && Math.hypot(speedX, speedY) < 0.02) {
            stop();
            return false;
        }
        x = stick(speedX * room(speedX, pan, CameraSettings.PAN_LOW, CameraSettings.PAN_HIGH));
        y = stick(speedY * room(speedY, tilt, CameraSettings.TILT_LOW, CameraSettings.TILT_HIGH));
        return true;
    }

    /** How much of the speed is allowed: none at or past the end being approached. */
    private static double room(double speed, float at, float low, float high) {
        if (Float.isNaN(at) || speed == 0) {
            return 1;
        }
        double left = speed > 0 ? high - at : at - low;
        return Math.max(0, Math.min(1, left / BRAKE));
    }

    private static double squared(double value) {
        return value * Math.abs(value);
    }

    private static double stick(double speed) {
        return Math.signum(speed) * Math.sqrt(Math.abs(speed));
    }

    void stop() {
        x = 0;
        y = 0;
        speedX = 0;
        speedY = 0;
        wantedX = 0;
        wantedY = 0;
    }
}
