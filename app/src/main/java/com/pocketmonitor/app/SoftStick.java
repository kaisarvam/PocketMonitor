package com.pocketmonitor.app;

import com.pocketmonitor.app.protocol.CameraSettings;

/**
 * What the gimbal is told while the joystick is held: it follows the thumb softly, so a move starts and
 * stops without a jolt, and stays below the gimbal's full speed, which looks rushed on film.
 */
public final class SoftStick {
    /** The share of the camera's full stick travel used with the joystick pushed to its edge. */
    static final double REACH = 0.5;
    private static final double SOFTNESS = 0.45; // seconds

    /** The distance from an end of the travel at which the joystick starts to brake. */
    private static final double BRAKE = 12; // degrees

    /**
     * The joystick's top speed, in percent of the camera's full stick speed: what the gimbal does with the
     * thumb at the edge. Nearer the middle it is slower, whatever the top speed is.
     */
    static final int LEAST = 5;
    static final int MOST = 100;
    static final int STEP = 5;
    /** A quarter of full, kept slow on purpose: the camera squares the stick, so this is REACH of its travel. */
    public static final int USUAL = 25;

    /** The top speed as a multiple of the usual one. */
    private double boost = 1;

    public double x;
    public double y;
    // Eased as speeds (the camera squares the stick), so the gimbal itself starts and stops softly.
    private double speedX;
    private double speedY;
    private double wantedX;
    private double wantedY;

    public void speed(int percent) {
        boost = percent / (double) USUAL;
    }

    /** One step up ({@code by} 1) or down (-1) from {@code percent}, stopping at either end. */
    static int next(int percent, int by) {
        return Math.max(LEAST, Math.min(MOST, percent + by * STEP));
    }

    public void push(double toX, double toY) {
        // The camera squares the stick, so its travel grows with the square root of the speed wanted.
        double reach = REACH * Math.sqrt(boost);
        wantedX = squared(toX * reach);
        wantedY = squared(toY * reach);
    }

    /**
     * Moves on by {@code seconds}, braking towards the ends of the travel; {@code pan} and {@code tilt}
     * are where the gimbal is, NaN if unknown. False once the thumb is off and the gimbal is at rest.
     */
    public boolean step(double seconds, float pan, float tilt) {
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
    private double room(double speed, float at, float low, float high) {
        if (Float.isNaN(at) || speed == 0) {
            return 1;
        }
        double left = speed > 0 ? high - at : at - low;
        // A faster gimbal starts to brake sooner, so it still settles before the end of its travel.
        return Math.max(0, Math.min(1, left / (BRAKE * Math.max(1, boost))));
    }

    private static double squared(double value) {
        return value * Math.abs(value);
    }

    private static double stick(double speed) {
        return Math.signum(speed) * Math.sqrt(Math.abs(speed));
    }

    public void stop() {
        x = 0;
        y = 0;
        speedX = 0;
        speedY = 0;
        wantedX = 0;
        wantedY = 0;
    }
}
