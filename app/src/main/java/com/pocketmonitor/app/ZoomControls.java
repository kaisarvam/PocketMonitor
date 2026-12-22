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

/** 1×, 3× and 6× buttons and a slider from 1× to 18×. */
final class ZoomControls {
    private static final double MAX = CameraSettings.MAX_ZOOM;
    private static final int STEPS = 1_000;
    private static final long SEND_MS = 50;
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

    private long lastSent;
    private long quietUntil;
    private boolean dragging;
    private double current = 1;
    private long lastNudge;

    ZoomControls(Context context, LinearLayout row, Consumer<DumlFrame> send) {
        this.send = send;
        for (int stop : new int[] {1, 3, 6}) {
            float scale = context.getResources().getDisplayMetrics().density;
            Button button = new Button(context);
            button.setText(stop + "×");
            button.setAllCaps(false);
            button.setBackgroundResource(R.drawable.bg_chip);
            button.setTextColor(0xFFFFFFFF);
            button.setTextSize(13);
            button.setTypeface(null, android.graphics.Typeface.BOLD);
            button.setMinWidth(0);
            button.setMinHeight(0);
            button.setStateListAnimator(null);
            button.setPadding((int) (14 * scale), 0, (int) (14 * scale), 0);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, (int) (36 * scale));
            params.setMargins((int) (4 * scale), 0, (int) (4 * scale), 0);
            button.setOnClickListener(v -> choose(stop));
            row.addView(button, params);
        }
        float density = context.getResources().getDisplayMetrics().density;
        slider = new SeekBar(context);
        slider.setMax(STEPS);
        row.addView(slider, new LinearLayout.LayoutParams((int) (240 * density),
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
                    double factor = factor(value);
                    show(factor);
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastSent >= SEND_MS) {
                        lastSent = now;
                        send.accept(CameraSettings.zoom(factor));
                    }
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS;
                send.accept(CameraSettings.zoom(factor(bar.getProgress())));
            }
        });
    }

    /** The zoom stick: pushed further, it zooms faster; full throw covers 1×–18× in 3 s. */
    void stick(float y) {
        long now = SystemClock.elapsedRealtime();
        if (y == 0) {
            lastNudge = 0;
            return;
        }
        // The first report of a push counts as one repeat interval.
        double seconds = lastNudge == 0 ? SEND_MS / 1000.0 : Math.min(0.2, (now - lastNudge) / 1000.0);
        lastNudge = now;
        double factor = current * Math.exp(Math.log(MAX) / 3 * y * Math.abs(y) * seconds);
        factor = Math.max(1, Math.min(MAX, factor));
        show(factor);
        slider.setProgress(progress(factor));
        quietUntil = now + SETTLE_MS;
        send.accept(CameraSettings.zoom(factor));
    }

    private void choose(int stop) {
        show(stop);
        slider.setProgress(progress(stop));
        quietUntil = SystemClock.elapsedRealtime() + SETTLE_MS;
        send.accept(CameraSettings.zoom(stop));
    }

    /** Follows the camera, except while the operator is choosing. */
    void update(int lens) {
        if (lens > 0 && !dragging && SystemClock.elapsedRealtime() >= quietUntil) {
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
}
