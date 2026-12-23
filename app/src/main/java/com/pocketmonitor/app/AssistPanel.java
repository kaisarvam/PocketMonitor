package com.pocketmonitor.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** Monitoring aids and the app's own settings, remembered between runs. */
final class AssistPanel {
    static final String GRID = "grid";
    static final String LEVEL = "level";
    static final String HISTOGRAM = "histogram";
    static final String ZEBRA = "zebra";
    static final String ZEBRA_HIGH = "zebraHigh";
    static final String PEAKING = "peaking";
    static final String FALSE_COLOUR = "falseColour";
    static final String AUTO_CONNECT = "autoConnect";
    static final String KEEP_AWAKE = "keepAwake";

    private AssistPanel() {}

    static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("monitor", Context.MODE_PRIVATE);
    }

    static boolean anyAid(Context context) {
        SharedPreferences s = settings(context);
        for (String key : new String[] {GRID, LEVEL, HISTOGRAM, ZEBRA, PEAKING, FALSE_COLOUR}) {
            if (s.getBoolean(key, false)) {
                return true;
            }
        }
        return false;
    }

    static void show(Context context, Runnable changed) {
        SharedPreferences s = settings(context);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 18);
        box.setPadding(pad, pad, pad, dp(context, 8));
        LinearLayout top = new LinearLayout(context);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView title = heading(context, "Monitor aids");
        title.setTextSize(20);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        top.addView(CameraControls.closeButton(context),
                new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        box.addView(top);
        box.addView(toggle(context, s, "Thirds grid", GRID, false, changed));
        box.addView(toggle(context, s, "Level (from the gimbal)", LEVEL, false, changed));
        box.addView(toggle(context, s, "Histogram", HISTOGRAM, false, changed));
        box.addView(toggle(context, s, "Zebra stripes", ZEBRA, false, changed));
        box.addView(toggle(context, s, "Zebra only near white (95%)", ZEBRA_HIGH, false, changed));
        box.addView(toggle(context, s, "Focus peaking", PEAKING, false, changed));
        box.addView(toggle(context, s, "False colour", FALSE_COLOUR, false, changed));
        TextView key = new TextView(context);
        key.setText("False colour: purple/blue dark, green mid-grey, pink skin, yellow near white, red clipped.");
        key.setTextSize(11);
        key.setTextColor(0x99FFFFFF);
        box.addView(key);
        TextView app = heading(context, "Settings");
        app.setPadding(0, dp(context, 14), 0, 0);
        box.addView(app);
        box.addView(toggle(context, s, "Connect to the last camera on launch", AUTO_CONNECT, true, changed));
        box.addView(toggle(context, s, "Keep the screen on", KEEP_AWAKE, true, changed));
        ScrollView scroll = new ScrollView(context);
        scroll.addView(box);
        CameraControls.sheet(context, scroll, null);
    }

    private static TextView heading(Context context, String text) {
        TextView title = new TextView(context);
        title.setText(text);
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(0xFFFFFFFF);
        return title;
    }

    private static Switch toggle(Context context, SharedPreferences s, String text, String key, boolean initial,
            Runnable changed) {
        Switch box = new Switch(context);
        box.setText(text);
        box.setTextSize(13);
        box.setTextColor(0xFFFFFFFF);
        box.setMinHeight(dp(context, 40));
        box.setChecked(s.getBoolean(key, initial));
        box.setOnCheckedChangeListener((view, on) -> {
            s.edit().putBoolean(key, on).apply();
            changed.run();
        });
        return box;
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density);
    }
}
