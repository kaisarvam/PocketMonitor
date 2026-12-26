package com.pocketmonitor.app.moves;

import android.app.Activity;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.pocketmonitor.app.R;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The step before practising: the camera is set up as it has to be for the move, with the same choices as the
 * real Gimbal panel and shooting screen, and each wrong one says what it would spoil.
 */
final class SetupPanel extends FrameLayout {
    private static final int ACCENT = 0xFFFFC233;
    private static final int GOOD = 0xFF4CD964;
    private static final int QUIET = 0xFFB8BCC6;
    private static final String[] LABELS = {"Mode", "Follow mode", "Speed", "Joystick top speed",
        "Lens faces", "Start zoom", "Tracking"};

    private final Activity activity;
    private final TextView title;
    private final TextView needs;
    private final Button start;
    private final ScrollView scroll;
    private final List<Runnable> refreshers = new ArrayList<>();
    private Practice practice;
    private int[] saved = {25, -1, -1};

    SetupPanel(Activity activity, Runnable back, Runnable go) {
        super(activity);
        this.activity = activity;
        setBackgroundColor(0xFF101218);
        setClickable(true);

        LinearLayout page = column();
        addView(page, new LayoutParams(-1, -1));
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            DisplayCutout cut = insets.getDisplayCutout();
            int left = cut == null ? 0 : cut.getSafeInsetLeft();
            int right = cut == null ? 0 : cut.getSafeInsetRight();
            view.setPadding(left + dp(18), dp(10), right + dp(18), dp(8));
            return insets;
        });
        page.setPadding(dp(18), dp(10), dp(18), dp(8));

        title = text(18, 0xFFFFFFFF);
        page.addView(title);
        needs = text(13, ACCENT);
        page.addView(needs, spaced(4));

        scroll = new ScrollView(activity);
        LinearLayout rows = column();
        scroll.addView(rows);
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(-1, 0, 1);
        middle.topMargin = dp(8);
        page.addView(scroll, middle);

        choice(rows, 0, Controls.MODES, () -> Math.max(0, java.util.Arrays.asList(Controls.MODES)
                .indexOf(practice.setup.mode)), i -> practice.setup.mode = Controls.MODES[i],
                () -> "Chosen on the mode bar at the bottom of the shooting screen.");
        topSpeed(rows); // the Gimbal panel's order
        choice(rows, 1, new String[] {"Follow", "Tilt locked", "FPV", "Direction lock"},
                () -> practice.setup.follow - 2, i -> practice.setup.follow = i + 2,
                () -> practice.setup.follow == 3 ? "The lens turns with you but keeps its up and down angle."
                        : practice.setup.follow == 4 ? "The lens turns, tilts and leans with your hand."
                        : practice.setup.follow == 5 ? "The lens keeps pointing the same way while you turn."
                        : "The lens turns and tilts after your hand, keeping the horizon level.");
        choice(rows, 2, new String[] {"Fast", "Default", "Slow"}, () -> practice.setup.speed - 6,
                i -> practice.setup.speed = i + 6,
                () -> practice.setup.speed == 6 ? "The head catches up with your turns almost at once."
                        : practice.setup.speed == 8 ? "The head trails gently behind, for slow cinematic turns."
                        : "The head follows your turns at a balanced pace.");
        choice(rows, 4, new String[] {"Away from me (Center front)", "Towards me (Center back)"},
                () -> practice.setup.back ? 1 : 0, i -> practice.setup.back = i == 1,
                () -> "The two Center buttons on the shooting screen.");
        choice(rows, 5, new String[] {"1\u00d7", "3\u00d7", "6\u00d7"},
                () -> practice.setup.zoom == 6 ? 2 : practice.setup.zoom == 3 ? 1 : 0,
                i -> practice.setup.zoom = new int[] {1, 3, 6}[i], () -> "The zoom you set before recording.");
        choice(rows, 6, new String[] {"Off", "On"}, () -> practice.setup.track ? 1 : 0,
                i -> practice.setup.track = i == 1,
                () -> practice.setup.track ? "In practice, drag a box around your subject, as on the real screen."
                        : "You aim the camera yourself.");

        LinearLayout foot = row();
        foot.addView(button("\u2039  Tutorial", v -> back.run()), new LinearLayout.LayoutParams(-2, dp(42)));
        foot.addView(new TextView(activity), new LinearLayout.LayoutParams(0, 1, 1));
        foot.addView(button("Set it all for me", v -> {
            fill(practice);
            refresh();
        }), new LinearLayout.LayoutParams(-2, dp(42)));
        start = button("Start practice", v -> go.run());
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(dp(190), dp(42));
        last.leftMargin = dp(10);
        foot.addView(start, last);
        page.addView(foot, spaced(8));
    }

    static void fill(Practice practice) {
        Move move = practice.move;
        practice.setup.mode = move.mode;
        practice.setup.follow = move.follow;
        practice.setup.speed = move.speed;
        if (practice.setup.problem(move, 3) != null) { // a top speed that already works is left as it is
            practice.setup.top = Practice.topNeeded(move);
        }
        practice.setup.back = move.selfie;
        practice.setup.zoom = move.zoom;
        practice.setup.track = move.track;
    }

    /** What the app's Gimbal panel holds now: {joystick top speed, follow mode or -1, speed or -1}. */
    void inApp(int[] panel) {
        saved = panel;
    }

    void show(Practice next) {
        practice = next;
        title.setText("First, set up the camera for \u201c" + next.move.name + "\u201d");
        refresh();
        scroll.scrollTo(0, 0);
        setVisibility(VISIBLE);
        requestApplyInsets();
    }

    private void refresh() {
        String words = "What this move needs. " + practice.needs();
        if (practice.move.aim != Move.Key.NONE) {
            words += " Before recording, push the gimbal stick "
                    + (practice.move.aim == Move.Key.TILT_UP ? "up" : "down") + " until " + practice.move.aimFor
                    + ".";
        }
        needs.setText(words);
        for (Runnable r : refreshers) {
            r.run();
        }
        int wrong = 0;
        for (int i = 0; i < Practice.ROWS; i++) {
            wrong += practice.setup.problem(practice.move, i) == null ? 0 : 1;
        }
        start.setEnabled(wrong == 0);
        start.setText(wrong == 0 ? "Start practice  \u203a" : wrong + " setting" + (wrong == 1 ? "" : "s") + " to fix");
        start.setBackgroundResource(wrong == 0 ? R.drawable.bg_go : R.drawable.bg_chip);
        start.setTextColor(wrong == 0 ? 0xFF14151A : QUIET);
    }

    private void choice(LinearLayout rows, int index, String[] names, IntSupplier chosen, IntConsumer choose,
            java.util.function.Supplier<String> about) {
        LinearLayout options = row();
        Button[] buttons = new Button[names.length];
        for (int i = 0; i < names.length; i++) {
            final int at = i;
            buttons[i] = button(names[i], v -> {
                choose.accept(at);
                refresh();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(40));
            params.rightMargin = dp(6);
            options.addView(buttons[i], params);
        }
        entry(rows, index, options, about, () -> {
            for (int i = 0; i < buttons.length; i++) {
                buttons[i].setActivated(i == chosen.getAsInt());
            }
        });
    }

    private void topSpeed(LinearLayout rows) {
        LinearLayout options = row();
        TextView value = text(16, 0xFFFFFFFF);
        value.setGravity(Gravity.CENTER);
        options.addView(button("\u2212", v -> {
            practice.setup.top = Math.max(5, practice.setup.top - 5);
            refresh();
        }), new LinearLayout.LayoutParams(dp(52), dp(40)));
        options.addView(value, new LinearLayout.LayoutParams(dp(70), dp(40)));
        options.addView(button("+", v -> {
            practice.setup.top = Math.min(100, practice.setup.top + 5);
            refresh();
        }), new LinearLayout.LayoutParams(dp(52), dp(40)));
        Button usual = button("Reset to 25%", v -> {
            practice.setup.top = 25;
            refresh();
        });
        LinearLayout.LayoutParams reset = new LinearLayout.LayoutParams(-2, dp(40));
        reset.leftMargin = dp(8);
        options.addView(usual, reset);
        entry(rows, 3, options, () -> String.format(java.util.Locale.ROOT,
                "Your app is set to %d%%. Stick at its edge: about %.0f\u00b0 a second.", saved[0],
                Practice.stickRate(practice.setup.top)), () -> {
            value.setText(practice.setup.top + "%");
            usual.setEnabled(practice.setup.top != 25);
            usual.setAlpha(usual.isEnabled() ? 1 : 0.45f);
        });
    }

    private void entry(LinearLayout rows, int index, LinearLayout options,
            java.util.function.Supplier<String> about, Runnable select) {
        LinearLayout entry = row();
        entry.setGravity(Gravity.TOP);
        TextView label = text(14, 0xFFFFFFFF);
        label.setPadding(0, dp(6), 0, 0);
        entry.addView(label, new LinearLayout.LayoutParams(dp(170), -2));
        LinearLayout right = column();
        HorizontalScrollView across = new HorizontalScrollView(activity);
        across.setHorizontalScrollBarEnabled(false);
        across.addView(options);
        right.addView(across);
        TextView note = text(12, QUIET);
        right.addView(note, spaced(2));
        entry.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        rows.addView(entry, spaced(3));
        refreshers.add(() -> {
            select.run();
            String problem = practice.setup.problem(practice.move, index);
            label.setText((problem == null ? "\u2713  " : "\u2715  ") + LABELS[index]);
            label.setTextColor(problem == null ? GOOD : ACCENT);
            note.setText(problem == null ? about.get() : problem);
            note.setTextColor(problem == null ? QUIET : ACCENT);
        });
    }

    private LinearLayout.LayoutParams spaced(int above) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(above);
        return params;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        return row;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView text(int size, int colour) {
        TextView view = new TextView(activity);
        view.setTextSize(size);
        view.setTextColor(colour);
        return view;
    }

    private Button button(String words, OnClickListener click) {
        Button button = new Button(activity);
        button.setText(words);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTextColor(0xFFFFFFFF);
        button.setBackgroundResource(R.drawable.bg_chip);
        button.setStateListAnimator(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setOnClickListener(click);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
