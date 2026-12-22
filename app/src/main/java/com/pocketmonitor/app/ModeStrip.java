package com.pocketmonitor.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.pocketmonitor.app.protocol.CameraSettings;

import java.util.function.IntConsumer;

/** A swipeable list of shooting modes that sits above the shutter; tap one to switch. */
final class ModeStrip {
    private static final int[] ICONS = {R.drawable.ic_video, R.drawable.ic_photo, R.drawable.ic_iso,
        R.drawable.ic_moon, R.drawable.ic_slowmo, R.drawable.ic_timelapse, R.drawable.ic_hyperlapse};
    private final TextView[] labels = new TextView[CameraSettings.MODES.length];
    private final View view;
    private int current = -1;

    ModeStrip(Context context, ScrollView scroll, IntConsumer chosen) {
        view = scroll;
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        float density = context.getResources().getDisplayMetrics().density;
        for (int i = 0; i < labels.length; i++) {
            int mode = CameraSettings.MODES[i];
            TextView label = new TextView(context);
            label.setText(CameraSettings.modeLabel(mode));
            android.graphics.drawable.Drawable icon = context.getDrawable(ICONS[i]);
            int size = (int) (18 * density);
            icon.setBounds(0, 0, size, size);
            label.setCompoundDrawablesRelative(icon, null, null, null);
            label.setCompoundDrawablePadding((int) (8 * density));
            label.setTextSize(13);
            label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            label.setPadding((int) (10 * density), (int) (5 * density), (int) (10 * density),
                    (int) (5 * density));
            label.setShadowLayer(4, 0, 0, 0xFF000000);
            label.setOnClickListener(v -> chosen.accept(mode));
            label.setOnLongClickListener(v -> {
                Demo demo = new Demo(context);
                demo.show("Mode", CameraSettings.modeLabel(mode), 0, 1);
                CameraControls.present(new android.app.AlertDialog.Builder(context)
                        .setTitle(CameraSettings.modeLabel(mode))
                        .setView(demo)
                        .setPositiveButton("Close", null));
                return true;
            });
            column.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            labels[i] = label;
        }
        scroll.addView(column);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        show(-1, true);
    }

    /** Highlights the camera's mode and scrolls it into view. */
    void show(int mode, boolean enabled) {
        view.setAlpha(enabled ? 1f : 0.4f);
        for (TextView label : labels) {
            label.setEnabled(enabled);
        }
        if (mode == current) {
            return;
        }
        current = mode;
        for (int i = 0; i < labels.length; i++) {
            boolean on = CameraSettings.MODES[i] == mode || (mode == 0x05 && CameraSettings.MODES[i] == CameraSettings.MODE_PHOTO);
            labels[i].setTextColor(on ? 0xFFFFB300 : 0xFFFFFFFF);
            labels[i].setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(on ? 0xFFFFB300 : 0xFFFFFFFF));
            labels[i].setTypeface(null, android.graphics.Typeface.BOLD);
            if (on) {
                TextView found = labels[i];
                ((ScrollView) view).post(() -> ((ScrollView) view).smoothScrollTo(0,
                        found.getTop() - (view.getHeight() - found.getHeight()) / 2));
            }
        }
    }
}
