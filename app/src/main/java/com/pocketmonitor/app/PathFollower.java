package com.pocketmonitor.app;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.DumlFrame;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Draw a path, watch the gimbal follow it, play it back. The pad is a map of everywhere the gimbal may be
 * sent: left to right is its pan from one end to the other, bottom to top its tilt. Nothing outside that
 * can be drawn.
 */
final class PathFollower {
    /** The gimbal's mechanical stops, and how far inside them the app stays. */
    static final float PAN_MIN = -48;
    static final float PAN_MAX = 225;
    static final float TILT_MIN = -44;
    static final float TILT_MAX = 70;
    static final float PAN_MARGIN = 10;
    static final float TILT_MARGIN = 8;
    private static final long TICK_MS = 100;
    /** Seconds for the whole path; 0 is Auto, which picks a slow, smooth pace from the path's length. */
    private static final int[] LENGTHS = {0, 5, 10, 15, 20, 30, 45, 60, 90, 120};
    /** Auto pace in degrees per second: slow enough for the gimbal to trace every bend. */
    private static final float AUTO_SPEED = 2;
    /** The fastest a chosen time may drive the path, in degrees per second. */
    private static final float MAX_SPEED = 6;
    /** While drawing, the gimbal follows along the line no faster than this. */
    private static final float LIVE_SPEED = 4;
    /** This close to the end of the path, in degrees, the way back is along the line. */
    private static final double AT_END = 4;
    /** How far ahead each command aims, to allow for the time the gimbal takes to arrive. */
    private static final double AHEAD = 0.2;

    private final Consumer<DumlFrame> send;
    private final PathPad pad;
    private final View box;
    private final Button play;
    private final Button loop;
    private final Button live;
    private boolean liveOn = true;
    private PathTrack track;
    private boolean gliding;
    private long stepped;
    private final Runnable glide = this::glide;
    private final android.content.Context context;
    private final TextView time;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<float[]> points = new ArrayList<>(); // x, y: 0..1 across the pad
    private float lastPan = Float.NaN;
    private float lastTilt = Float.NaN;
    private int length;
    private boolean looping;
    private boolean playing;
    private boolean drawing;
    private float pace;

    PathFollower(Consumer<DumlFrame> send, PathPad pad, View box, Button play, Button clear, Button loop,
            Button live, Button less, TextView time, Button more) {
        this.live = live;
        this.context = box.getContext();
        this.send = send;
        this.pad = pad;
        this.box = box;
        this.play = play;
        this.loop = loop;
        this.time = time;
        pad.setPoints(points);
        pad.setListener(new PathPad.Listener() {
            @Override public void onDown(float rawX, float rawY) {
                float x = clamp(rawX);
                float y = clamp(rawY);
                stopPlayback(true);
                points.clear();
                drawing = true;
                points.add(new float[] {x, y});
                follow(x, y);
            }

            @Override public void onMove(float rawX, float rawY) {
                if (!drawing) {
                    return;
                }
                float x = clamp(rawX);
                float y = clamp(rawY);
                float[] last = points.get(points.size() - 1);
                if (Math.abs(last[0] - x) + Math.abs(last[1] - y) < 0.004f) {
                    return;
                }
                points.add(new float[] {x, y});
                follow(x, y);
                pad.invalidate();
            }

            @Override public void onUp() {
                drawing = false;
                updateButtons();
            }
        });
        play.setOnClickListener(v -> {
            if (playing) {
                stopPlayback(true);
            } else {
                startPlayback();
            }
        });
        clear.setOnClickListener(v -> {
            stopPlayback(true);
            points.clear();
            pad.setPoints(points);
            updateButtons();
        });
        less.setOnClickListener(v -> {
            length = Math.max(0, length - 1);
            updateButtons();
        });
        more.setOnClickListener(v -> {
            length = Math.min(LENGTHS.length - 1, length + 1);
            updateButtons();
        });
        time.setOnClickListener(v -> {
            length = 0;
            updateButtons();
        });
        live.setOnClickListener(v -> {
            liveOn = !liveOn;
            updateButtons();
        });
        loop.setOnClickListener(v -> {
            looping = !looping;
            updateButtons();
        });
        updateButtons();
    }

    boolean isOpen() {
        return box.getVisibility() == View.VISIBLE;
    }

    void toggle() {
        if (isOpen()) {
            close();
        } else {
            box.setVisibility(View.VISIBLE);
            onGimbal(lastPan, lastTilt);
        }
    }

    /** The app left the screen or the camera went away: let go of the gimbal. */
    void halt() {
        stopPlayback(true);
    }

    void close() {
        stopPlayback(true);
        box.setVisibility(View.GONE);
    }

    /** Called for every gimbal reading so the dot on the pad tracks the real gimbal. */
    void onGimbal(float pan, float tilt) {
        lastPan = pan;
        lastTilt = tilt;
        if (isOpen() && !Float.isNaN(pan)) {
            pad.setLive(xOf(pan), yOf(tilt));
        }
    }

    /** The joystick was touched: the path lets go. */
    void interrupt() {
        if (playing) {
            stopPlayback(false);
        }
    }

    /** The ends of what can be drawn: the left, right, bottom and top edges of the pad. */
    static final float PAN_LOW = CameraSettings.PAN_LOW;
    static final float PAN_HIGH = CameraSettings.PAN_HIGH;
    static final float TILT_LOW = CameraSettings.TILT_LOW;
    static final float TILT_HIGH = CameraSettings.TILT_HIGH;

    /** Where a pan angle sits across the pad; an angle beyond the ends shows at the edge. */
    static float xOf(float pan) {
        return clamp((pan - PAN_LOW) / (PAN_HIGH - PAN_LOW));
    }

    static float yOf(float tilt) {
        return clamp((tilt - TILT_LOW) / (TILT_HIGH - TILT_LOW));
    }

    /** A finger outside the pad counts as its nearest edge. */
    static float clamp(float v) {
        return Math.max(0, Math.min(1, v));
    }

    static float panOf(float x) {
        return PAN_LOW + clamp(x) * (PAN_HIGH - PAN_LOW);
    }

    static float tiltOf(float y) {
        return TILT_LOW + clamp(y) * (TILT_HIGH - TILT_LOW);
    }

    /** While drawing, the gimbal traces the line behind the finger, if Live follow is on. */
    private void follow(float x, float y) {
        if (!liveOn || playing) {
            return;
        }
        if (track == null || !gliding) {
            // It first travels from where it is to where the line begins.
            track = Float.isNaN(lastPan) ? new PathTrack(panOf(x), tiltOf(y)) : new PathTrack(lastPan, lastTilt);
        }
        track.add(panOf(x), tiltOf(y));
        if (!gliding) {
            gliding = true;
            stepped = SystemClock.uptimeMillis();
            handler.postDelayed(glide, TICK_MS);
        }
    }

    private void glide() {
        advance(LIVE_SPEED);
        if (!drawing && track.finished()) {
            gliding = false;
            return;
        }
        handler.postDelayed(glide, TICK_MS);
    }

    /** Sends the gimbal the next point of the line. */
    private void advance(float speed) {
        long now = SystemClock.uptimeMillis();
        double seconds = Math.min(0.3, (now - stepped) / 1000.0);
        stepped = now;
        boolean resting = track.finished();
        double[] at = track.step(seconds, speed, AHEAD);
        if (!resting) {
            send.accept(CameraSettings.gimbalAngle(at[0], at[1], 2));
            pad.setTarget(xOf((float) at[0]), yOf((float) at[1]));
        }
    }

    /** The drawn line in degrees, with only the shake of the finger taken out of it. */
    private PathTrack drawn() {
        int n = points.size();
        PathTrack line = null;
        for (int i = 0; i < n; i++) {
            float[] a = points.get(Math.max(0, i - 1));
            float[] b = points.get(i);
            float[] c = points.get(Math.min(n - 1, i + 1));
            boolean end = i == 0 || i == n - 1;
            float pan = panOf(end ? b[0] : (a[0] + 6 * b[0] + c[0]) / 8);
            float tilt = tiltOf(end ? b[1] : (a[1] + 6 * b[1] + c[1]) / 8);
            if (line == null) {
                line = new PathTrack(pan, tilt);
            } else {
                line.add(pan, tilt);
            }
        }
        return line;
    }

    private void startPlayback() {
        if (points.size() < 2) {
            return;
        }
        double length = drawn().length();
        float wanted = LENGTHS[this.length] > 0 ? LENGTHS[this.length] : (float) length / AUTO_SPEED;
        float safest = (float) length / MAX_SPEED;
        pace = (float) length / Math.max(1, Math.max(wanted, safest));
        if (safest > wanted + 0.4f) {
            android.widget.Toast.makeText(context, "Slowed to " + Math.round(safest)
                    + " s: the gimbal should not go faster than that along this path",
                    android.widget.Toast.LENGTH_LONG).show();
        }
        playing = true;
        gliding = false;
        handler.removeCallbacksAndMessages(null);
        updateButtons();
        goToStart();
    }

    /**
     * Back to where the path begins, at the pace it is played. Looping, it retraces the line from the far
     * end; otherwise it goes there directly.
     */
    private void goToStart() {
        PathTrack back = drawn().reversed();
        double[] end = back.at(0);
        if (!looping || Float.isNaN(lastPan) || Math.hypot(lastPan - end[0], lastTilt - end[1]) > AT_END) {
            float x = points.get(0)[0];
            float y = points.get(0)[1];
            back = Float.isNaN(lastPan) ? new PathTrack(panOf(x), tiltOf(y)) : new PathTrack(lastPan, lastTilt);
            back.add(panOf(x), tiltOf(y));
        }
        track = back;
        stepped = SystemClock.uptimeMillis();
        walk(pace, () -> handler.postDelayed(this::playForward, 800));
    }

    private void playForward() {
        track = drawn();
        stepped = SystemClock.uptimeMillis();
        walk(pace, () -> handler.postDelayed(() -> {
            if (looping) {
                goToStart();
            } else {
                stopPlayback(false);
            }
        }, 800));
    }

    private void walk(float speed, Runnable then) {
        if (!playing) {
            return;
        }
        advance(speed);
        if (track.finished()) {
            then.run();
        } else {
            handler.postDelayed(() -> walk(speed, then), TICK_MS);
        }
    }

    private void stopPlayback(boolean halt) {
        boolean was = playing;
        playing = false;
        gliding = false;
        handler.removeCallbacksAndMessages(null);
        pad.setTarget(Float.NaN, Float.NaN);
        if (was && halt) {
            send.accept(CameraSettings.gimbalStop());
        }
        updateButtons();
    }

    private void updateButtons() {
        Icons.set(play, playing ? R.drawable.ic_stop : R.drawable.ic_play, playing ? "Stop" : "Play");
        play.setEnabled(playing || points.size() >= 2);
        play.setAlpha(play.isEnabled() ? 1f : 0.5f);
        time.setText(LENGTHS[length] == 0 ? "Auto" : LENGTHS[length] + " s");
        Icons.set(live, R.drawable.ic_video, liveOn ? "Live: On" : "Live: Off");
        live.setActivated(liveOn);
        loop.setActivated(looping);
        Icons.set(loop, R.drawable.ic_loop, looping ? "Loop on" : "Loop off");
    }
}
