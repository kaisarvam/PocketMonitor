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
 * Draw a path, watch the gimbal follow it, play it back. The pad is a map of the gimbal's whole range:
 * left to right is its pan from stop to stop, bottom to top its tilt from lowest to highest.
 */
final class PathFollower {
    static final float PAN_MIN = -48;
    static final float PAN_MAX = 225;
    static final float TILT_MIN = -44;
    static final float TILT_MAX = 70;
    /**
     * Paths and live following stay this far inside the gimbal's mechanical stops. Asking for the very end of
     * the range makes the motor press on its stop and stutter, so that last strip cannot be drawn on.
     */
    static final float PAN_MARGIN = 10;
    static final float TILT_MARGIN = 8;
    private static final long LIVE_MS = 100;
    private static final long TICK_MS = 200;
    /** Seconds for the whole path; 0 is Auto, which picks a slow, smooth pace from the path's length. */
    private static final int[] LENGTHS = {0, 5, 10, 15, 20, 30, 45, 60, 90, 120};
    /** Auto pace in degrees per second: unhurried, like a camera operator's pan. */
    private static final float AUTO_SPEED = 7;
    /** The fastest the path may ask the gimbal to move, in degrees per second, whatever the chosen time. */
    private static final float MAX_SPEED = 40;
    /** Live following ignores a finger moving faster than this (degrees per second of gimbal travel). */
    private static final float LIVE_MAX_FINGER_SPEED = 45;
    /** Live commands never ask for more than this speed either. */
    private static final float LIVE_MAX_SPEED = 45;

    private final Consumer<DumlFrame> send;
    private final PathPad pad;
    private final View box;
    private final Button play;
    private final Button loop;
    private final Button live;
    private boolean liveOn = true;
    private float liveX = Float.NaN;
    private float liveY = Float.NaN;
    private long liveAt;
    private final android.content.Context context;
    private final TextView time;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<float[]> points = new ArrayList<>(); // x, y: 0..1 across the pad
    private float[][] plan;      // smoothed pan, tilt samples
    private float[] arc;         // cumulative degrees along the plan
    private float planLength;
    private float lastPan = Float.NaN;
    private float lastTilt = Float.NaN;
    private int length;
    private boolean looping;
    private boolean playing;
    private boolean drawing;
    private long lastSent;
    private long playStart;
    private float playSeconds;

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
                float x = clampX(rawX);
                float y = clampY(rawY);
                stopPlayback(true);
                points.clear();
                drawing = true;
                points.add(new float[] {x, y});
                liveX = Float.NaN;
                follow(x, y);
            }

            @Override public void onMove(float rawX, float rawY) {
                if (!drawing) {
                    return;
                }
                float x = clampX(rawX);
                float y = clampY(rawY);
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

    static float xOf(float pan) {
        return (pan - PAN_MIN) / (PAN_MAX - PAN_MIN);
    }

    static float yOf(float tilt) {
        return (tilt - TILT_MIN) / (TILT_MAX - TILT_MIN);
    }

    /** The usable part of the pad, 0..1 across, inside the margins. */
    static float safeX0() {
        return PAN_MARGIN / (PAN_MAX - PAN_MIN);
    }

    static float safeX1() {
        return 1 - PAN_MARGIN / (PAN_MAX - PAN_MIN);
    }

    static float safeY0() {
        return TILT_MARGIN / (TILT_MAX - TILT_MIN);
    }

    static float safeY1() {
        return 1 - TILT_MARGIN / (TILT_MAX - TILT_MIN);
    }

    static float clampX(float x) {
        return Math.max(safeX0(), Math.min(safeX1(), x));
    }

    static float clampY(float y) {
        return Math.max(safeY0(), Math.min(safeY1(), y));
    }

    private static float panOf(float x) {
        return PAN_MIN + clampX(x) * (PAN_MAX - PAN_MIN);
    }

    private static float tiltOf(float y) {
        return TILT_MIN + clampY(y) * (TILT_MAX - TILT_MIN);
    }

    /**
     * While drawing, the gimbal goes where the finger is, if Live follow is on. A finger that is moving
     * fast is skipped entirely (the path is still recorded), and no command ever asks for more than
     * {@link #LIVE_MAX_SPEED} degrees per second, so a quick scribble cannot work the gimbal hard.
     */
    private void follow(float x, float y) {
        if (!liveOn || playing) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastSent < LIVE_MS) {
            return;
        }
        float pan = panOf(x);
        float tilt = tiltOf(y);
        if (!Float.isNaN(liveX)) {
            float travel = Math.max(Math.abs(pan - panOf(liveX)), Math.abs(tilt - tiltOf(liveY)));
            float seconds = Math.max(0.001f, (now - liveAt) / 1000f);
            liveX = x;
            liveY = y;
            liveAt = now;
            if (travel / seconds > LIVE_MAX_FINGER_SPEED) {
                return; // drawing fast: skip, do not chase it
            }
        } else {
            liveX = x;
            liveY = y;
            liveAt = now;
        }
        lastSent = now;
        float dist = Float.isNaN(lastPan) ? 10 : Math.max(Math.abs(pan - lastPan), Math.abs(tilt - lastTilt));
        int tenths = (int) Math.ceil(dist / LIVE_MAX_SPEED * 10);
        send.accept(CameraSettings.gimbalAngle(pan, tilt, Math.max(2, Math.min(100, tenths))));
    }

    /** The drawn line, smoothed so a shaky finger becomes a flowing move, and measured in degrees. */
    private void buildPlan() {
        int n = points.size();
        float[][] p = new float[n][2];
        for (int i = 0; i < n; i++) {
            p[i][0] = panOf(points.get(i)[0]);
            p[i][1] = tiltOf(points.get(i)[1]);
        }
        for (int pass = 0; pass < 4; pass++) {
            float[][] q = new float[n][2];
            for (int i = 0; i < n; i++) {
                int a = Math.max(0, i - 2);
                int b = Math.min(n - 1, i + 2);
                float sx = 0;
                float sy = 0;
                for (int k = a; k <= b; k++) {
                    sx += p[k][0];
                    sy += p[k][1];
                }
                q[i][0] = sx / (b - a + 1);
                q[i][1] = sy / (b - a + 1);
            }
            q[0] = p[0];
            q[n - 1] = p[n - 1];
            p = q;
        }
        plan = p;
        arc = new float[n];
        for (int i = 1; i < n; i++) {
            arc[i] = arc[i - 1] + (float) Math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]);
        }
        planLength = arc[n - 1];
    }

    private float[] planAt(float distance) {
        int i = 1;
        while (i < plan.length - 1 && arc[i] < distance) {
            i++;
        }
        float span = Math.max(0.0001f, arc[i] - arc[i - 1]);
        float f = Math.max(0, Math.min(1, (distance - arc[i - 1]) / span));
        return new float[] {plan[i - 1][0] + (plan[i][0] - plan[i - 1][0]) * f,
            plan[i - 1][1] + (plan[i][1] - plan[i - 1][1]) * f};
    }

    /** How far along the path (0..1) at fraction {@code u} of the time: eases in and out, steady between. */
    private static float eased(float u) {
        float a = 0.18f; // share of the time spent speeding up, and again slowing down
        float peak = 1 / (1 - a);
        if (u < a) {
            return peak * u * u / (2 * a);
        }
        if (u > 1 - a) {
            float r = 1 - u;
            return 1 - peak * r * r / (2 * a);
        }
        return peak * (u - a / 2);
    }

    private void startPlayback() {
        if (points.size() < 2) {
            return;
        }
        buildPlan();
        float wanted = LENGTHS[length] > 0 ? LENGTHS[length]
                : Math.max(4, Math.min(120, planLength / AUTO_SPEED));
        float safest = planLength / MAX_SPEED;
        playSeconds = Math.max(wanted, safest);
        if (playSeconds > wanted + 0.4f) {
            android.widget.Toast.makeText(context, "Slowed to " + Math.round(playSeconds)
                    + " s: the gimbal should not go faster than that along this path",
                    android.widget.Toast.LENGTH_LONG).show();
        }
        playing = true;
        updateButtons();
        goToStart();
    }

    /** Glides to where the path begins before it starts, so the move never begins with a jump. */
    private void goToStart() {
        float pan = plan[0][0];
        float tilt = plan[0][1];
        float dist = Float.isNaN(lastPan) ? 30 : Math.max(Math.abs(pan - lastPan), Math.abs(tilt - lastTilt));
        float seconds = Math.max(1.5f, Math.min(8, dist / 12));
        send.accept(CameraSettings.gimbalAngle(pan, tilt, Math.round(seconds * 10)));
        pad.setTarget(points.get(0)[0], points.get(0)[1]);
        handler.postDelayed(() -> {
            playStart = SystemClock.uptimeMillis();
            tick();
        }, (long) (seconds * 1000) + 600);
    }

    private void tick() {
        if (!playing) {
            return;
        }
        float elapsed = (SystemClock.uptimeMillis() - playStart) / 1000f + TICK_MS / 1000f;
        float u = Math.min(1, elapsed / playSeconds);
        float[] at = planAt(eased(u) * planLength);
        send.accept(CameraSettings.gimbalAngle(at[0], at[1], 4));
        pad.setTarget(xOf(at[0]), yOf(at[1]));
        if (u >= 1) {
            handler.postDelayed(() -> {
                if (!playing) {
                    return;
                }
                if (looping) {
                    goToStart();
                } else {
                    stopPlayback(false);
                }
            }, 800);
            return;
        }
        handler.postDelayed(this::tick, TICK_MS);
    }

    private void stopPlayback(boolean halt) {
        boolean was = playing;
        playing = false;
        handler.removeCallbacksAndMessages(null);
        pad.setTarget(Float.NaN, Float.NaN);
        if (was && halt) {
            send.accept(CameraSettings.gimbalStop());
        }
        updateButtons();
    }

    private void updateButtons() {
        play.setText(playing ? "Stop" : "Play");
        play.setEnabled(playing || points.size() >= 2);
        play.setAlpha(play.isEnabled() ? 1f : 0.5f);
        time.setText(LENGTHS[length] == 0 ? "Auto" : LENGTHS[length] + " s");
        live.setText(liveOn ? "Live: On" : "Live: Off");
        live.setActivated(liveOn);
        loop.setActivated(looping);
        loop.setText(looping ? "Loop on" : "Loop off");
    }
}
