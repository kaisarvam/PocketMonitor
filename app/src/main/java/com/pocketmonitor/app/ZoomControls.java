package com.pocketmonitor.app;

import android.content.Context;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.DumlFrame;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * 1×, 3× and 6× buttons, a slider from 1× to 18× and the zoom stick. The camera jumps to each zoom it
 * is sent, so every change is fed to it as a small step for each frame of the picture.
 */
final class ZoomControls {
    private static final double MAX = CameraSettings.MAX_ZOOM;
    private static final int STEPS = 1_000;
    private static final long FRAME_MS = 20;
    /** Seconds for the stick, pushed fully, to cover 1×–18×. */
    private static final double STICK_SECONDS = 14;
    /** How quickly the zoom picks up speed and settles, in seconds. */
    private static final double SOFTNESS = 0.45;
    /** Seconds a button takes for each tripling of the zoom. */
    private static final double BUTTON_SECONDS = 4;
    private static final long SETTLE_MS = 1_500;

    private final Consumer<DumlFrame> send;
    private final SeekBar slider;
    private final TextView label;

    void onHelp(Runnable r) {
        label.setOnLongClickListener(v -> {
            r.run();
            return true;
        });
    }

    private enum Mode { IDLE, STICK, SLIDER, BUTTON }

    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable frame = this::step;
    private Mode mode = Mode.IDLE;
    private Runnable touched = () -> { };
    private long stepped;
    private int sentLens;
    private float push;
    private double speed;
    private double target;
    private double from;
    private long began;
    private double seconds;

    /** Told whenever the operator takes hold of the zoom. */
    void onTouched(Runnable r) {
        touched = r;
    }
    private long quietUntil;
    private boolean dragging;
    private double current = 1;

    ZoomControls(Context context, LinearLayout row, Consumer<DumlFrame> send) {
        this.send = send;
        for (int stop : new int[] {1, 3, 6}) {
            float scale = size(context);
            Button button = new Button(context);
            button.setText(stop + "×");
            button.setAllCaps(false);
            button.setBackgroundResource(R.drawable.bg_option);
            button.setTextColor(0xFFFFFFFF);
            button.setTextSize(13);
            button.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setStateListAnimator(null);
            button.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams((int) (40 * scale), (int) (40 * scale));
            params.setMargins((int) (3 * scale), 0, (int) (3 * scale), 0);
            button.setOnClickListener(v -> glide(stop));
            row.addView(button, params);
        }
        float density = size(context);
        slider = new SeekBar(context);
        slider.setMax(STEPS);
        // Shorter on a narrow phone, so the row never reaches under the gimbal stick.
        android.content.res.Resources res = context.getResources();
        float room = res.getDisplayMetrics().widthPixels - res.getDimension(R.dimen.centre_start)
                - res.getDimension(R.dimen.centre_end) - 240 * density;
        row.addView(slider, new LinearLayout.LayoutParams((int) Math.max(100 * density, Math.min(240 * density, room)),
                LinearLayout.LayoutParams.WRAP_CONTENT));
        label = new TextView(context);
        label.setTextColor(0xFFFFFFFF);
        label.setShadowLayer(4, 0, 0, 0xFF000000);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setMinWidth((int) (52 * density));
        android.graphics.drawable.Drawable zoomIcon = context.getDrawable(R.drawable.ic_zoom);
        zoomIcon.setBounds(0, 0, (int) (18 * density), (int) (18 * density));
        label.setCompoundDrawablesRelative(zoomIcon, null, null, null);
        label.setCompoundDrawablePadding((int) (6 * density));
        row.addView(label);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    target = factor(value);
                    run(Mode.SLIDER);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
                touched.run();
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                target = factor(bar.getProgress());
                run(Mode.SLIDER);
            }
        });
    }

    /** The zoom stick: pushed further, it zooms faster; it starts and stops softly. */
    void stick(float y) {
        push = y;
        if (y != 0 && mode != Mode.STICK) {
            speed = 0;
            run(Mode.STICK);
        }
    }

    private void glide(double to) {
        touched.run();
        from = current;
        target = to;
        seconds = Math.max(0.8, Math.abs(Math.log(to / from)) / Math.log(3) * BUTTON_SECONDS);
        began = SystemClock.elapsedRealtime();
        run(Mode.BUTTON);
    }

    /** Goes straight to {@code factor}: for a special move, which paces the zoom itself. */
    void set(double factor) {
        mode = Mode.IDLE;
        handler.removeCallbacks(frame);
        sentLens = 0; // the camera may have been zoomed by hand since the last one sent
        apply(factor);
    }

    private void run(Mode next) {
        boolean running = mode != Mode.IDLE;
        mode = next;
        if (!running) {
            sentLens = 0;
            stepped = SystemClock.elapsedRealtime();
            handler.postDelayed(frame, FRAME_MS);
        }
    }

    private void step() {
        long now = SystemClock.elapsedRealtime();
        double passed = Math.min(0.1, (now - stepped) / 1000.0);
        stepped = now;
        double soft = Math.min(1, passed / SOFTNESS);
        boolean done;
        if (mode == Mode.STICK) {
            double wanted = Math.log(MAX) / STICK_SECONDS * push * Math.abs(push);
            speed += (wanted - speed) * soft;
            apply(current * Math.exp(speed * passed));
            done = push == 0 && Math.abs(speed) < 0.02;
        } else if (mode == Mode.SLIDER) {
            double left = Math.log(target / current);
            done = !dragging && Math.abs(left) < 0.004;
            apply(done ? target : current * Math.exp(left * soft));
        } else {
            double t = Math.min(1, (now - began) / 1000.0 / seconds);
            apply(from * Math.pow(target / from, t * t * (3 - 2 * t)));
            done = t >= 1;
        }
        if (done) {
            mode = Mode.IDLE;
        } else {
            handler.postDelayed(frame, FRAME_MS);
        }
    }

    private void apply(double factor) {
        double next = Math.max(1, Math.min(MAX, factor));
        show(next);
        if (!dragging) {
            slider.setProgress(progress(next));
        }
        quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS;
        DumlFrame command = CameraSettings.zoom(next);
        int lens = (command.payload[2] & 0xFF) | (command.payload[3] & 0xFF) << 8;
        if (lens != sentLens) {
            sentLens = lens;
            send.accept(command);
        }
    }

    /** Follows the camera, except while the operator is choosing. */
    void update(int lens) {
        if (lens > 0 && mode == Mode.IDLE && !dragging && SystemClock.elapsedRealtime() >= quietUntil) {
            double factor = Math.max(1, Math.min(MAX, CameraSettings.zoomFactor(lens)));
            show(factor);
            slider.setProgress(progress(factor));
        }
    }

    private void show(double factor) {
        current = factor;
        label.setText(String.format(Locale.ROOT, "%.1f×", factor));
    }

    // Logarithmic, so the short end is as easy to set as the long end.
    private static double factor(int progress) {
        return Math.pow(MAX, progress / (double) STEPS);
    }

    private static int progress(double factor) {
        return (int) Math.round(Math.log(factor) / Math.log(MAX) * STEPS);
    }

    /** Pixels per unit of the zoom bar. A phone draws everything smaller; this bar keeps its size. */
    private static float size(Context context) {
        android.content.res.Resources res = context.getResources();
        float density = res.getDisplayMetrics().density;
        return res.getConfiguration().smallestScreenWidthDp < 600 ? density * 1.08f : density;
    }
}
