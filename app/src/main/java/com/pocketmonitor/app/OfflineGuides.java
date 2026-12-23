package com.pocketmonitor.app;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** What the app's settings do, with the same animations the live view shows, readable without a camera. */
final class OfflineGuides {
    /** {title, animation, its label, what to do in the app} */
    private static final String[][] TOPICS = {
        {"Video", "Mode", "Video", "Choose Video on the mode bar, then tap the red button to start and stop."},
        {"Slow motion", "Mode", "Slow Motion", "Choose Slow Motion on the mode bar. Film in bright light."},
        {"Timelapse", "Mode", "Timelapse", "Choose Timelapse, put the camera on something solid and record."},
        {"Hyperlapse", "Mode", "Hyperlapse", "Choose Hyperlapse and walk steadily while recording."},
        {"Exposure", "Exposure", "Manual", "Open Exposure on the left and choose Auto or Manual."},
        {"Zoom", "Zoom", "", "Tap 1\u00d7, 3\u00d7 or 6\u00d7, drag the zoom bar, or push the left stick."},
        {"Subject tracking", "Tracking", "", "Tap a face, or drag a box around anything on the picture."},
        {"Face boxes", "Faces", "", "Open Tracking on the left and switch on Suggest faces to track."},
        {"Follow mode: Follow", "Gimbal", "Follow", "Open Gimbal on the left and tap Follow."},
        {"Follow mode: Tilt locked", "Gimbal", "Tilt locked", "Open Gimbal on the left and tap Tilt locked."},
        {"Follow mode: FPV", "Gimbal", "FPV", "Open Gimbal on the left and tap FPV."},
        {"Follow mode: Direction lock", "Gimbal", "Direction lock", "Open Gimbal on the left and tap Direction lock."},
        {"HDR", "HDR", "", "In Photo mode, tap HDR above the picture, then Start. Keep the camera still."},
        {"PRO settings", "PRO", "", "On the camera, swipe left and tap PRO. The app then shows PRO on, and unlocks ISO, shutter and white balance."},
    };

    private final Activity activity;
    private final FrameLayout screen;
    private final Demo demo;
    private final TextView title;
    private final TextView how;
    private final Button[] items = new Button[TOPICS.length];
    private final Runnable play = new Runnable() {
        @Override public void run() {
            if (isOpen()) {
                demo.invalidate();
                screen.postDelayed(this, 33);
            }
        }
    };

    OfflineGuides(Activity activity, ViewGroup root, View below) {
        this.activity = activity;
        screen = new FrameLayout(activity);
        screen.setBackgroundColor(0xFF0D0E12);
        screen.setClickable(true);
        screen.setVisibility(View.GONE);
        screen.setTag("ownCutout");

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(phone() ? 10 : 20), dp(phone() ? 6 : 12), dp(phone() ? 10 : 20), dp(phone() ? 8 : 16));
        screen.addView(column, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = text(phone() ? 17 : 22, 0xFFFFFFFF);
        Icons.set(heading, R.drawable.ic_pro, "App guides");
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Button close = button("Close", v -> close());
        Icons.set(close, R.drawable.ic_close);
        header.addView(close, new LinearLayout.LayoutParams(-2, dp(phone() ? 34 : 44)));
        column.addView(header);

        LinearLayout body = new LinearLayout(activity);
        body.setBaselineAligned(false);
        LinearLayout.LayoutParams below2 = new LinearLayout.LayoutParams(-1, 0, 1);
        below2.topMargin = dp(phone() ? 4 : 10);
        column.addView(body, below2);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView names = new ScrollView(activity);
        names.addView(list);
        body.addView(names, new LinearLayout.LayoutParams(dp(phone() ? 220 : 260), -1));
        for (int i = 0; i < TOPICS.length; i++) {
            int which = i;
            Button item = button(TOPICS[i][0], v -> choose(which));
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            items[i] = item;
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, dp(phone() ? 34 : 40));
            size.bottomMargin = dp(phone() ? 3 : 6);
            list.addView(item, size);
        }

        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setBackgroundResource(R.drawable.bg_card);
        page.setPadding(dp(16), dp(phone() ? 10 : 20), dp(16), dp(phone() ? 10 : 20));
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(0, -1, 1);
        side.leftMargin = dp(16);
        body.addView(page, side);
        title = text(phone() ? 17 : 22, 0xFFFFFFFF);
        page.addView(title);
        demo = new Demo(activity);
        demo.compact(phone() ? 260 : 330);
        LinearLayout.LayoutParams picture = new LinearLayout.LayoutParams(dp(phone() ? 460 : 560), -2);
        picture.topMargin = dp(phone() ? 8 : 16);
        page.addView(demo, picture);
        how = text(16, 0xFFFFFFFF);
        how.setGravity(Gravity.CENTER);
        how.setPadding(0, dp(phone() ? 8 : 16), 0, 0);
        page.addView(how);

        Screen.runToEdge(screen, column, names);
        int index = root.indexOfChild(below);
        root.addView(screen, index < 0 ? root.getChildCount() : index, new FrameLayout.LayoutParams(-1, -1));
    }

    boolean isOpen() {
        return screen.getVisibility() == View.VISIBLE;
    }

    void open() {
        screen.setVisibility(View.VISIBLE);
        choose(0);
        screen.removeCallbacks(play);
        screen.post(play);
    }

    void close() {
        screen.setVisibility(View.GONE);
        screen.removeCallbacks(play);
    }

    private void choose(int which) {
        for (int i = 0; i < items.length; i++) {
            items[i].setActivated(i == which);
        }
        title.setText(TOPICS[which][0]);
        demo.show(TOPICS[which][1], TOPICS[which][2], 0, 1);
        how.setText(TOPICS[which][3]);
    }

    private boolean phone() {
        return activity.getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    private TextView text(int size, int colour) {
        TextView view = new TextView(activity);
        view.setTextSize(size);
        view.setTextColor(colour);
        return view;
    }

    private Button button(String words, View.OnClickListener tap) {
        Button button = new Button(activity, null, 0, R.style.Chip);
        button.setText(words);
        button.setOnClickListener(tap);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
