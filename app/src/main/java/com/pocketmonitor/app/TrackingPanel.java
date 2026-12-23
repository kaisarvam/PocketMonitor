package com.pocketmonitor.app;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.DumlFrame;

import java.util.function.Consumer;

/**
 * One sheet for everything about following a subject and focusing: tracking status with a stop
 * button, face suggestions, the focus mode, and what continuous focus should favour.
 * Each setting is a segmented control that shows the camera's own current choice.
 */
final class TrackingPanel {
    interface Host {
        boolean tracking();

        void stopTracking();

        void suggestFaces(boolean on);

        boolean suggestingFaces();
    }

    private static final String[] PRIORITY_NAMES = {"Default", "Product showcase", "Subject lock",
        "Registered subject priority"};
    private static final String[] PRIORITY_HINTS = {
        "Balanced autofocus for everyday shooting",
        "Quickly refocus on a product held up to the lens",
        "Stay on the subject you chose, even when others pass in front",
        "Favour people you registered on the camera"};

    private final Context context;
    private final View root;
    private final Consumer<DumlFrame> send;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final Demo demo;
    private final TextView state;
    private final Button stop;
    private final TextView[] focusSegments = new TextView[2];
    private final LinearLayout[] priorityRows = new LinearLayout[4];
    private final TextView[] priorityMarks = new TextView[4];
    private final Switch faces;
    private final Switch flip;
    private CameraStatus camera = new CameraStatus();
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            show();
            if (root.getVisibility() == View.VISIBLE) {
                handler.postDelayed(this, 400);
            }
        }
    };

    TrackingPanel(Context context, ViewGroup root, Consumer<DumlFrame> send, Host host) {
        this.context = context;
        this.root = root;
        this.send = send;
        this.host = host;
        density = context.getResources().getDisplayMetrics().density;
        root.findViewById(R.id.trackScrim).setOnClickListener(v -> hide());
        LinearLayout sheet = root.findViewById(R.id.trackSheet);
        LinearLayout head = root.findViewById(R.id.trackHead);

        // Header
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("Tracking & focus", 19, true);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button close = new Button(context);
        Icons.set(close, R.drawable.ic_close, "");
        close.setContentDescription("Close");
        close.setTextColor(0xFFFFFFFF);
        close.setBackgroundResource(R.drawable.bg_chip);
        close.setMinWidth(0);
        close.setMinHeight(0);
        close.setPadding(dp(14), 0, dp(14), 0);
        close.setOnClickListener(v -> hide());
        header.addView(close, new LinearLayout.LayoutParams(dp(44), dp(36)));
        head.addView(header);
        demo = new Demo(context);
        demo.compact(130);
        demo.show("Tracking", "", 0, 1);
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dp.setMargins(0, dp(10), 0, 0);
        head.addView(demo, dp);

        // Subject tracking
        LinearLayout tracking = card(sheet, "Subject tracking");
        state = text("", 15, true);
        tracking.setOnClickListener(v -> demo.show("Tracking", "", 0, 1));
        tracking.addView(state);
        TextView how = text("Tap a face, or drag a box around anything on the picture.", 12, false);
        how.setAlpha(0.7f);
        how.setPadding(0, dp(2), 0, dp(10));
        tracking.addView(how);
        stop = chip("Stop tracking");
        Icons.set(stop, R.drawable.ic_stop);
        stop.setOnClickListener(v -> {
            host.stopTracking();
            show();
        });
        tracking.addView(stop, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        faces = toggle("Suggest faces to track");
        faces.setChecked(host.suggestingFaces());
        faces.setOnCheckedChangeListener((b, on) -> {
            host.suggestFaces(on);
            demo.show("Faces", "", 0, 1);
        });
        tracking.addView(faces, spaced());

        // Focus mode
        LinearLayout focus = card(sheet, "Focus mode");
        LinearLayout segments = new LinearLayout(context);
        String[] names = {"Single", "Continuous"};
        for (int i = 0; i < 2; i++) {
            int mode = i + 1;
            TextView segment = segment(names[i]);
            segment.setOnClickListener(v -> {
                send.accept(CameraSettings.focusMode(mode));
                demo.show("Focus", names[mode - 1], mode, 3);
                camera.focusMode = mode; // show it at once; the camera's report corrects it
                show();
            });
            focusSegments[i] = segment;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(40), 1);
            p.setMargins(i == 0 ? 0 : dp(6), 0, 0, 0);
            segments.addView(segment, p);
        }
        focus.addView(segments);
        TextView single = text("Single locks focus where you tap. Continuous keeps following.", 12, false);
        single.setAlpha(0.7f);
        single.setPadding(0, dp(8), 0, 0);
        focus.addView(single);

        // Continuous focus priority
        LinearLayout priority = card(sheet, "Continuous focus priority");
        for (int i = 0; i < 4; i++) {
            int choice = i;
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            TextView mark = text("○", 18, true);
            mark.setMinWidth(dp(28));
            priorityMarks[i] = mark;
            row.addView(mark);
            LinearLayout words = new LinearLayout(context);
            words.setOrientation(LinearLayout.VERTICAL);
            words.addView(text(PRIORITY_NAMES[i], 14, true));
            TextView hint = text(PRIORITY_HINTS[i], 11, false);
            hint.setAlpha(0.65f);
            words.addView(hint);
            row.addView(words, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.setOnClickListener(v -> {
                send.accept(CameraSettings.subjectPriority(choice));
                send.accept(CameraSettings.readParam(0x3B));
                demo.show("Priority", PRIORITY_NAMES[choice], choice, 4);
                camera.subjectPriority = choice;
                show();
            });
            priorityRows[i] = row;
            priority.addView(row);
        }

        // Camera
        LinearLayout other = card(sheet, "Camera");
        flip = toggle("Selfie flip (mirror the picture)");
        flip.setOnCheckedChangeListener((b, on) -> {
            if (b.isPressed()) {
                demo.show("Gimbal", "Selfie flip: " + (on ? "On" : "Off"), 0, 1);
                send.accept(CameraSettings.selfieFlip(on));
                send.accept(CameraSettings.readParam(0x38));
            }
        });
        other.addView(flip);
    }

    void open() {
        root.setVisibility(View.VISIBLE);
        if (CameraControls.panelWatcher != null) {
            CameraControls.panelWatcher.accept(true); // nothing stays half covered
        }
        send.accept(CameraSettings.readParam(0x3B));
        send.accept(CameraSettings.readParam(0x38));
        handler.removeCallbacks(refresh);
        refresh.run();
    }

    void hide() {
        root.setVisibility(View.GONE);
        if (CameraControls.panelWatcher != null) {
            CameraControls.panelWatcher.accept(false); // nothing stays half covered
        }
        handler.removeCallbacks(refresh);
    }

    boolean isOpen() {
        return root.getVisibility() == View.VISIBLE;
    }

    void update(CameraStatus status) {
        camera = status;
        if (isOpen()) {
            show();
        }
    }

    private void show() {
        boolean on = host.tracking();
        state.setText(on ? "● Tracking a subject" : "○ Not tracking");
        state.setTextColor(on ? 0xFF35E06A : 0xFFFFFFFF);
        stop.setEnabled(on);
        stop.setAlpha(on ? 1f : 0.4f);
        for (int i = 0; i < 2; i++) {
            boolean selected = camera.focusMode == i + 1;
            focusSegments[i].setBackgroundResource(selected ? R.drawable.bg_segment_on : R.drawable.bg_segment_off);
            focusSegments[i].setTextColor(selected ? 0xFF000000 : 0xFFFFFFFF);
        }
        boolean continuous = camera.focusMode == 2;
        for (int i = 0; i < 4; i++) {
            boolean selected = camera.subjectPriority == i;
            priorityMarks[i].setText(selected ? "◉" : "○");
            priorityMarks[i].setTextColor(selected ? 0xFFFFB300 : 0xFFFFFFFF);
            priorityRows[i].setAlpha(continuous ? 1f : 0.4f);
            priorityRows[i].setEnabled(continuous);
        }
        if (camera.selfieFlip >= 0 && flip.isChecked() != (camera.selfieFlip == 1)) {
            flip.setChecked(camera.selfieFlip == 1);
        }
    }

    private LinearLayout card(LinearLayout parent, String name) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setPadding(dp(14), dp(12), dp(14), dp(14));
        TextView label = text(name.toUpperCase(java.util.Locale.ROOT), 11, true);
        label.setAlpha(0.6f);
        label.setLetterSpacing(0.08f);
        label.setPadding(0, 0, 0, dp(8));
        card.addView(label);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(12), 0, 0);
        parent.addView(card, p);
        return card;
    }

    private TextView text(String value, int size, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(0xFFFFFFFF);
        if (bold) {
            view.setTypeface(null, Typeface.BOLD);
        }
        return view;
    }

    private TextView segment(String name) {
        TextView view = text(name, 14, true);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private Button chip(String name) {
        Button button = new Button(context);
        button.setText(name);
        button.setAllCaps(false);
        button.setTextColor(0xFFFFFFFF);
        button.setTypeface(null, Typeface.BOLD);
        button.setBackgroundResource(R.drawable.bg_chip);
        button.setStateListAnimator(null);
        return button;
    }

    private Switch toggle(String name) {
        Switch view = new Switch(context);
        view.setText(name);
        view.setTextColor(0xFFFFFFFF);
        view.setTextSize(14);
        return view;
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(12), 0, 0);
        return p;
    }

    private int dp(int value) {
        return (int) (value * density);
    }
}
