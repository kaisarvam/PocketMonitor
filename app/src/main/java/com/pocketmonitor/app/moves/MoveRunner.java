package com.pocketmonitor.app.moves;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.Locale;
import java.util.function.Consumer;

/** Sets the camera up for a move and performs the camera's part of it, checking what the camera reports. */
final class MoveRunner {
    private static final String TAG = "PocketMonitor";
    /** One zoom step for each frame of a 24 or 30 fps picture; the gimbal is told less often. */
    private static final long TICK_MS = 20;
    /** The run-up to a move's start: its shortest time, and its average speed in degrees a second. */
    private static final long GLIDE_MS = 1_800;
    private static final double GLIDE_SPEED = 7;
    /** A change of follow mode moves the gimbal by itself and drops angles sent meanwhile. */
    private static final long SETTLE_MS = 1_200;
    private static final int COUNTDOWN = 3;

    private final MoveGuide.Camera camera;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Consumer<String> status;
    private int ticks;

    MoveRunner(MoveGuide.Camera camera) {
        this.camera = camera;
    }

    boolean running() {
        return status != null;
    }

    /** Follow mode, speed, zoom and tilt; {@code result} then says whether the camera got there. */
    void setUp(Move move, Consumer<String> result) {
        stop();
        if (Float.isNaN(camera.pan())) {
            result.accept("The camera has not reported its gimbal position yet. Try again.");
            return;
        }
        camera.setUp(move.follow, move.speed, move.zoom);
        handler.postDelayed(() -> {
            float start = (float) new CameraMove(move, camera.pan()).pan(0);
            long glide = glide(start, (float) move.tilt);
            handler.postDelayed(() -> result.accept(check(move.name, start, move.tilt, move.zoom)), glide + 1_200);
        }, SETTLE_MS);
    }

    private String check(String name, double pan, double tilt, double zoom) {
        report(name + " set up", pan, tilt, zoom);
        boolean there = Math.abs(camera.pan() - pan) < 4 && Math.abs(camera.tilt() - tilt) < 4
                && Math.abs(camera.zoom() - zoom) < 0.15;
        return there ? "Camera ready." : "The camera did not reach the setup. Check nothing blocks the gimbal.";
    }

    /** Glides to the start, counts down, then turns or zooms. {@code to} is told what to show. */
    void start(Move move, Consumer<String> to, Runnable ended) {
        stop();
        if (Float.isNaN(camera.pan())) {
            to.accept("The camera has not reported its gimbal position yet. Try again.");
            ended.run();
            return;
        }
        status = to;
        camera.setUp(move.follow, move.speed, move.zoom);
        to.accept("Positioning");
        handler.postDelayed(() -> {
            CameraMove path = new CameraMove(move, camera.pan());
            long glide = glide((float) path.pan(0), (float) move.tilt);
            for (int i = 0; i < COUNTDOWN; i++) {
                int left = COUNTDOWN - i;
                handler.postDelayed(() -> to.accept("Ready " + left), glide + i * 1_000L);
            }
            handler.postDelayed(() -> {
                ticks = 0;
                tick(move, path, SystemClock.uptimeMillis(), ended);
            }, glide + COUNTDOWN * 1_000L);
        }, SETTLE_MS);
    }

    /** Eases the gimbal over to a pose in small steps, however far it is, and says how long it takes. */
    private long glide(float pan, float tilt) {
        float fromPan = camera.pan();
        float fromTilt = camera.tilt();
        long ms = Math.max(GLIDE_MS, Math.round(Math.hypot(pan - fromPan, tilt - fromTilt) / GLIDE_SPEED * 1_000));
        long began = SystemClock.uptimeMillis();
        handler.post(new Runnable() {
            @Override public void run() {
                double t = Math.min(1, (SystemClock.uptimeMillis() - began + 200) / (double) ms);
                float eased = (float) (t * t * (3 - 2 * t));
                camera.point(fromPan + (pan - fromPan) * eased, fromTilt + (tilt - fromTilt) * eased, 2);
                if (t < 1) {
                    handler.postDelayed(this, 100);
                }
            }
        });
        return ms;
    }

    private void tick(Move move, CameraMove path, long began, Runnable ended) {
        double seconds = (SystemClock.uptimeMillis() - began) / 1000.0;
        // The gimbal is told where to be shortly, the zoom where to be now.
        double progress = Math.min(1, seconds / move.seconds);
        if (move.panFrom != move.panTo && ticks % 5 == 0) {
            camera.point((float) path.pan((seconds + 0.3) / move.seconds), (float) move.tilt, 3);
        }
        if (move.zoomTo != move.zoom) {
            camera.zoomTo(path.zoom(progress));
        }
        if (ticks % 50 == 0) {
            report(move.name, path.pan(progress), move.tilt, path.zoom(progress));
        }
        ticks++;
        status.accept(Math.max(0, (int) Math.ceil(move.seconds - seconds)) + " s");
        if (progress < 1) {
            handler.postDelayed(() -> tick(move, path, began, ended), TICK_MS);
            return;
        }
        handler.postDelayed(() -> {
            report(move.name + " end", path.pan(1), move.tilt, path.zoom(1));
            Consumer<String> done = status;
            status = null;
            done.accept("Run again");
            ended.run();
        }, 800);
    }

    /** Lets go of the gimbal and the zoom where they are. */
    void stop() {
        handler.removeCallbacksAndMessages(null);
        if (status != null) {
            status = null;
            camera.halt();
        }
    }

    private void report(String what, double pan, double tilt, double zoom) {
        Log.i(TAG, String.format(Locale.ROOT, "move %s: asked pan %.1f tilt %.1f zoom %.2f, camera pan %.1f tilt %.1f zoom %.2f",
                what, pan, tilt, zoom, camera.pan(), camera.tilt(), camera.zoom()));
    }
}
