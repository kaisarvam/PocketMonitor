package com.pocketmonitor.app.moves;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.pocketmonitor.app.GimbalBar;
import com.pocketmonitor.app.Joystick;
import com.pocketmonitor.app.R;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The practice screen: the pretend camera's picture, its thumb controls, the map and the score. */
final class PracticeView extends FrameLayout {
    private static final int ACCENT = 0xFFFFC233;

    private final Activity activity;
    private final MoveView picture;
    private final MoveView map;
    private final TextView title;
    private final TextView hint;
    private final TextView line;
    private final TextView countdown;
    private final Button guide;
    private final Button auto;
    private final Button keep;
    private final LinearLayout you;
    private boolean padShown;
    private final Button settings;
    private final Button tracking;
    private final Button record;
    private final Button demo;
    private final Pad walk;
    private final Joystick zoomStick;
    private final Joystick gimbalStick;
    private final Button[] raise = new Button[2];
    private final Button[] turning = new Button[2];
    private final Button[] tipping = new Button[2];
    private final Button[] leaning = new Button[2];
    private final LinearLayout tipRow;
    private final LinearLayout leanRow;
    private final GimbalBar[] ranges = new GimbalBar[3];
    /** The app's {joystick top speed, follow mode, speed}, as in its Gimbal panel; -1 for not chosen. */
    java.util.function.Supplier<int[]> gimbalPanel = () -> new int[] {25, -1, -1};
    private final Button[] centres = new Button[2];
    private final SeekBar zoomBar;
    private final TextView zoomLabel;
    private final Subject subject;
    private final SetupPanel setup;
    private final LinearLayout card;
    private final TextView stars;
    private final TextView parts;
    private final TextView tips;
    private final Practice.Input held = new Practice.Input();
    private final BiConsumer<Move, Practice.Result> finished;
    private final Consumer<String> speak;
    private final Runnable closed;
    private boolean sliding;
    private long noticeUntil;
    private String notice = "";

    private Practice practice;
    private boolean guiding = true;
    private Practice.Stage shown;
    private String said = "";
    private long ticked;
    private long cutUntil;
    private final Runnable frame = this::tick;

    PracticeView(Activity activity, BiConsumer<Move, Practice.Result> finished, Consumer<String> speak,
            Runnable closed) {
        super(activity);
        this.activity = activity;
        this.finished = finished;
        this.speak = speak;
        this.closed = closed;
        setBackgroundColor(0xFF000000);
        setClickable(true);
        setVisibility(GONE);

        picture = new MoveView(activity, false);
        addView(picture, new LayoutParams(-1, -1));
        subject = new Subject();
        addView(subject, new LayoutParams(-1, -1));

        FrameLayout controls = new FrameLayout(activity);
        addView(controls, new LayoutParams(-1, -1));
        controls.setOnApplyWindowInsetsListener((view, insets) -> {
            DisplayCutout cut = insets.getDisplayCutout();
            int left = cut == null ? 0 : cut.getSafeInsetLeft();
            int right = cut == null ? 0 : cut.getSafeInsetRight();
            view.setPadding(left + dp(10), dp(8), right + dp(10), dp(10));
            return insets;
        });
        controls.setPadding(dp(10), dp(8), dp(10), dp(10));
        int stick = getResources().getDimensionPixelSize(R.dimen.stick_size);

        LinearLayout name = row();
        Button back = button("\u2039  Tutorial", v -> close());
        name.addView(back, new LinearLayout.LayoutParams(-2, dp(44)));
        title = text(15, 0xFFFFFFFF);
        title.setShadowLayer(dp(3), 0, 1, 0xFF000000);
        title.setMaxWidth(dp(150));
        title.setMaxLines(2);
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
        beside.leftMargin = dp(8);
        name.addView(title, beside);
        controls.addView(name, at(-2, -2, Gravity.TOP | Gravity.START, 0, 0));

        // The camera's controls, laid out as on the shooting screen.
        zoomStick = new Joystick(activity, null);
        zoomStick.setVertical();
        zoomStick.setContentDescription("Zoom stick");
        zoomStick.setListener((x, y) -> held.zoom = y);
        controls.addView(zoomStick, at(stick, stick, Gravity.BOTTOM | Gravity.START, 0, 0));
        // What the person does with their own feet and hand. The camera has no buttons for this, so it is
        // set apart from the camera's controls and says so. It sits beside the zoom stick, under the thumb.
        you = column();
        you.setGravity(Gravity.CENTER_HORIZONTAL);
        you.setPadding(dp(8), dp(3), dp(8), dp(4));
        android.graphics.drawable.GradientDrawable frameOf = new android.graphics.drawable.GradientDrawable();
        frameOf.setColor(0xB0102436);
        frameOf.setCornerRadius(dp(14));
        frameOf.setStroke(dp(1), 0xFF5AC8FA, dp(5), dp(4));
        you.setBackground(frameOf);
        TextView whose = text(11, 0xFF5AC8FA);
        whose.setText("YOU \u00b7 practice only");
        you.addView(whose, new LinearLayout.LayoutParams(-2, -2));
        auto = button("Face the subject", v -> practice.faceSubject = !practice.faceSubject);
        auto.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 12);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(dp(137), dp(36));
        wide.bottomMargin = dp(4);
        you.addView(auto, wide);
        leanRow = pair(leaning, "\u21ba Lean", "Lean \u21bb", v -> held.twist = -v, v -> held.twist = v);
        you.addView(leanRow, new LinearLayout.LayoutParams(-2, -2));
        tipRow = pair(tipping, "Tip up", "Tip down", v -> held.tip = v, v -> held.tip = -v);
        you.addView(tipRow, new LinearLayout.LayoutParams(-2, -2));
        you.addView(pair(turning, "\u21b6 Turn", "Turn \u21b7", v -> held.turn = -v, v -> held.turn = v),
                new LinearLayout.LayoutParams(-2, -2));
        you.addView(pair(raise, "Raise", "Lower", v -> held.lift = v, v -> held.lift = -v),
                new LinearLayout.LayoutParams(-2, -2));
        // One thumb cannot walk and zoom at once, as feet and a thumb can: this leaves the walking going.
        keep = button("Keep walking", v -> toggleWalk());
        keep.setTextSize(12);
        you.addView(keep, new LinearLayout.LayoutParams(dp(137), dp(36)));
        walk = new Pad("WALK", (x, y) -> {
            held.side = x;
            held.forward = -y;
        });
        LinearLayout.LayoutParams feet = new LinearLayout.LayoutParams(dp(130), dp(130));
        feet.topMargin = dp(4);
        you.addView(walk, feet);
        controls.addView(you, at(dp(153), -2, Gravity.BOTTOM | Gravity.START, stick + dp(34), 0));
        LinearLayout gauges = column(); // the shooting screen's own range bars
        gauges.setBackgroundResource(R.drawable.bg_float);
        String[][] ends = {{"Left", "Right"}, {"Down", "Up"}, {"Lean left", "Lean right"}};
        int[][] reach = {{-48, 225}, {-44, 70}, {-45, 45}};
        for (int i = 0; i < 3; i++) {
            ranges[i] = new GimbalBar(activity, null);
            ranges[i].configure(reach[i][0], reach[i][1], i, ends[i][0], ends[i][1]);
            gauges.addView(ranges[i], new LinearLayout.LayoutParams(-1, dp(i == 0 ? 34 : 31)));
        }
        controls.addView(gauges, at(dp(172), -2, Gravity.BOTTOM | Gravity.START, 0, stick + dp(6)));
        gimbalStick = new Joystick(activity, null);
        gimbalStick.setContentDescription("Gimbal stick");
        gimbalStick.setListener((x, y) -> {
            held.pan = x;
            held.tilt = y;
        });
        controls.addView(gimbalStick, at(stick, stick, Gravity.BOTTOM | Gravity.END, 0, 0));

        record = button("", v -> take());
        record.setBackgroundResource(R.drawable.bg_shutter);
        record.setContentDescription("Record take");
        controls.addView(record, at(dp(72), dp(72), Gravity.TOP | Gravity.END, 0, 0));
        map = new MoveView(activity, true);
        map.setAlpha(0.92f);
        map.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        map.setClipToOutline(true);
        controls.addView(map, at(dp(170), dp(112), Gravity.TOP | Gravity.END, dp(82), 0));

        LinearLayout side = column();
        side.setGravity(Gravity.END);
        settings = button("Setup", v -> openSetup());
        tracking = button("Tracking off", v -> practice.tracking = false);
        centres[0] = button("Center front", v -> practice.center(false));
        centres[1] = button("Center back", v -> practice.center(true));
        for (Button button : new Button[] {settings, tracking, centres[0], centres[1]}) {
            button.setTextSize(13);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(150), dp(42));
            size.topMargin = dp(6);
            side.addView(button, size);
        }
        controls.addView(side, at(-2, -2, Gravity.BOTTOM | Gravity.END, 0, stick + dp(8)));

        LinearLayout advice = column();
        advice.setGravity(Gravity.CENTER_HORIZONTAL);
        hint = text(19, 0xFFFFFFFF);
        hint.setGravity(Gravity.CENTER);
        hint.setMaxWidth(dp(340));
        hint.setBackgroundResource(R.drawable.bg_float);
        hint.setPadding(dp(16), dp(5), dp(16), dp(5));
        advice.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        line = text(13, 0xFFFFFFFF);
        line.setGravity(Gravity.CENTER);
        line.setShadowLayer(dp(3), 0, 1, 0xFF000000);
        line.setMaxWidth(dp(340));
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
        under.topMargin = dp(5);
        advice.addView(line, under);
        controls.addView(advice, at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 0));

        LinearLayout bottom = column();
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout takes = row();
        demo = button("Watch demo", v -> {
            if (practice.stage() == Practice.Stage.DEMO) {
                practice.reset();
            } else {
                practice.demo();
            }
        });
        takes.addView(demo, new LinearLayout.LayoutParams(dp(130), dp(44)));
        guide = button("Guide", v -> guiding = !guiding);
        LinearLayout.LayoutParams after = new LinearLayout.LayoutParams(-2, dp(44));
        after.leftMargin = dp(8);
        takes.addView(guide, after);
        bottom.addView(takes);
        LinearLayout lens = row();
        lens.setBackgroundResource(R.drawable.bg_float);
        lens.setPadding(dp(6), dp(3), dp(10), dp(3));
        for (int times : new int[] {1, 3, 6}) {
            Button stop = button(times + "\u00d7", v -> practice.zoomTo(times));
            stop.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(40), dp(40));
            size.rightMargin = dp(5);
            lens.addView(stop, size);
        }
        zoomBar = new SeekBar(activity);
        zoomBar.setMax(1000);
        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser) {
                    practice.slideTo(Math.pow(Practice.MAX_ZOOM, value / 1000.0));
                }
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                sliding = true;
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                sliding = false;
            }
        });
        lens.addView(zoomBar, new LinearLayout.LayoutParams(dp(140), -2));
        zoomLabel = text(14, 0xFFFFFFFF);
        zoomLabel.setMinWidth(dp(44));
        lens.addView(zoomLabel);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-2, -2);
        row.topMargin = dp(8);
        bottom.addView(lens, row);
        // Centred in what the thumbs' corners leave free.
        LayoutParams between = new LayoutParams(-1, -2, Gravity.BOTTOM);
        between.leftMargin = stick + dp(34) + dp(153);
        between.rightMargin = stick;
        controls.addView(bottom, between);

        countdown = text(96, 0xFFFFFFFF);
        countdown.setShadowLayer(dp(8), 0, 2, 0xFF000000);
        controls.addView(countdown, at(-2, -2, Gravity.CENTER, 0, 0));

        card = column();
        card.setBackgroundResource(R.drawable.bg_sheet);
        card.setPadding(dp(22), dp(16), dp(22), dp(16));
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        stars = text(30, ACCENT);
        card.addView(stars);
        parts = text(14, 0xFFFFFFFF);
        parts.setGravity(Gravity.CENTER);
        card.addView(parts);
        tips = text(14, 0xFFFFFFFF);
        tips.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = dp(8);
        card.addView(tips, gap);
        LinearLayout choices = row();
        choices.addView(button("Try again", v -> take()), new LinearLayout.LayoutParams(dp(120), dp(42)));
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(dp(130), dp(42));
        next.leftMargin = dp(8);
        choices.addView(button("My replay", v -> practice.replay()), next);
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(dp(100), dp(42));
        last.leftMargin = dp(8);
        choices.addView(button("Close", v -> practice.reset()), last);
        LinearLayout.LayoutParams foot = new LinearLayout.LayoutParams(-2, -2);
        foot.topMargin = dp(12);
        card.addView(choices, foot);
        controls.addView(card, at(dp(430), -2, Gravity.CENTER, 0, 0));

        setup = new SetupPanel(activity, this::close, () -> {
            closeSetup();
            practice.ready();
            speak.accept(practice.move.steps[0].text);
        });
        addView(setup, new LayoutParams(-1, -1));
    }

    private void closeSetup() {
        setup.setVisibility(GONE);
    }

    private void toggleWalk() {
        walk.lock(!walk.locked);
    }

    private void openSetup() {
        release();
        practice.reset();
        setup.show(practice);
    }

    /** The record button: starts a take from the first position, or stops one. */
    private void take() {
        Practice.Stage stage = practice.stage();
        if (stage == Practice.Stage.COUNTDOWN || stage == Practice.Stage.TAKE || stage == Practice.Stage.REPLAY) {
            practice.reset();
        } else if (practice.setup.track && !practice.tracking) {
            say("Drag a box around your subject first");
        } else {
            walk.lock(false);
            practice.record();
        }
    }

    private void say(String words) {
        notice = words;
        noticeUntil = SystemClock.uptimeMillis() + 2500;
    }

    private void release() {
        held.forward = held.side = held.lift = held.pan = held.tilt = held.zoom = 0;
        held.turn = held.tip = held.twist = 0;
        walk.lock(false);
    }

    boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    void open(Move move) {
        practice = new Practice(move);
        title.setText(move.name);
        boolean leans = false;
        boolean tips = false;
        for (int i = 0; i <= 20; i++) {
            Practice.Rig rig = Practice.rig(move.pose(i / 20.0));
            leans |= Math.abs(rig.roll) > 1;
            tips |= rig.pitch > Practice.TILT_HIGH || rig.pitch < Practice.TILT_LOW;
        }
        leanRow.setVisibility(leans ? VISIBLE : GONE);
        tipRow.setVisibility(tips ? VISIBLE : GONE);
        auto.setVisibility(practice.faceSubject ? VISIBLE : GONE);
        shown = null;
        said = "";
        cutUntil = noticeUntil = 0;
        release();
        setVisibility(VISIBLE);
        setKeepScreenOn(true);
        requestApplyInsets();
        int[] panel = gimbalPanel.get();
        practice.setup.top = panel[0];
        practice.setup.follow = panel[1] < 0 ? 2 : panel[1];
        practice.setup.speed = panel[2] < 0 ? 7 : panel[2];
        practice.ready();
        setup.inApp(panel);
        setup.show(practice);
        ticked = SystemClock.uptimeMillis();
        removeCallbacks(frame);
        tick();
    }

    void close() {
        if (!isOpen()) {
            return;
        }
        pause();
        removeCallbacks(frame);
        setKeepScreenOn(false);
        setVisibility(GONE);
        closed.run();
    }

    /** Abandons a take when the app leaves the screen, so none is scored with nobody there. */
    void pause() {
        if (practice != null && practice.stage() != Practice.Stage.DONE) {
            practice.reset();
        }
        release();
    }

    private void tick() {
        if (!isOpen()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        Practice.Stage before = practice.stage();
        practice.step((now - ticked) / 1000.0, held);
        ticked = now;
        if (practice.takeCut()) {
            cutUntil = now + 1200;
        }
        if (before == Practice.Stage.TAKE && practice.stage() == Practice.Stage.DONE) {
            finished.accept(practice.move, practice.result());
        }
        refresh();
        postDelayed(frame, 16);
    }

    private void refresh() {
        Practice.Stage stage = practice.stage();
        Move move = practice.move;
        Move.Pose mine = practice.view();
        Move.Pose wanted = practice.wanted();
        boolean settingUp = setup.getVisibility() == VISIBLE;
        boolean following = guiding && (stage == Practice.Stage.TAKE || stage == Practice.Stage.TRY
                || stage == Practice.Stage.COUNTDOWN);
        picture.live(move, practice.progress(), mine, wanted, following);
        map.live(move, practice.progress(), mine, wanted, guiding);
        subject.invalidate();
        ranges[0].setValue((float) practice.pan());
        ranges[1].setValue((float) practice.tilt());
        ranges[2].setValue((float) mine.roll);
        boolean centring = practice.centring();
        for (int i = 0; i < 2; i++) {
            centres[i].setEnabled(!centring);
            centres[i].setAlpha(centring ? 0.5f : 1);
        }
        set(centres[0], centring && !practice.setup.back ? "Centering\u2026" : "Center front");
        set(centres[1], centring && practice.setup.back ? "Centering\u2026" : "Center back");

        String step = move.steps[stage == Practice.Stage.TRY || stage == Practice.Stage.COUNTDOWN ? 0
                : stage == Practice.Stage.DONE ? 3 : practice.progress() < 0.5 ? 1 : 2].text;
        if (!settingUp && !step.equals(said) && stage != Practice.Stage.DONE && stage != Practice.Stage.TRY) {
            said = step;
            speak.accept(step);
        }
        line.setVisibility(stage == Practice.Stage.DONE ? GONE : VISIBLE); // the score card says enough
        set(line, stage == Practice.Stage.TRY ? step + "\nTry the controls, then press the red button to record."
                : step);
        long now = SystemClock.uptimeMillis();
        String tip = now < noticeUntil ? notice : now < cutUntil ? "Cut: a new shot"
                : stage == Practice.Stage.DEMO ? "Demo: watch the sticks"
                : stage == Practice.Stage.REPLAY ? "Your take"
                : !following ? ""
                : practice.setup.track && !practice.tracking && stage == Practice.Stage.TRY
                        ? "Drag a box around your subject" : practice.hint();
        set(hint, tip);
        hint.setVisibility(tip.isEmpty() ? GONE : VISIBLE);
        hint.setTextColor(tip.startsWith("On target") ? 0xFF4CD964 : ACCENT);

        set(countdown, stage == Practice.Stage.COUNTDOWN ? String.valueOf(practice.countdown()) : "");
        record.setActivated(stage == Practice.Stage.TAKE || stage == Practice.Stage.COUNTDOWN
                || stage == Practice.Stage.REPLAY);
        set(demo, stage == Practice.Stage.DEMO ? "Stop demo" : "Watch demo");
        demo.setEnabled(stage == Practice.Stage.TRY || stage == Practice.Stage.DEMO || stage == Practice.Stage.DONE);
        demo.setAlpha(demo.isEnabled() ? 1 : 0.4f);
        guide.setActivated(guiding);
        auto.setActivated(practice.faceSubject);
        boolean right = practice.setup.suits(move);
        set(settings, right ? "Setup \u2713" : "Setup \u2715 check");
        settings.setTextColor(right ? 0xFFFFFFFF : ACCENT);
        settings.setEnabled(stage == Practice.Stage.TRY || stage == Practice.Stage.DONE);
        set(tracking, practice.tracking ? "Tracking \u2715 stop" : "Tracking off");
        tracking.setActivated(practice.tracking);

        set(zoomLabel, String.format(java.util.Locale.ROOT, "%.1f\u00d7", practice.zoomNow()));
        if (!sliding) {
            zoomBar.setProgress((int) Math.round(Math.log(practice.zoomNow()) / Math.log(Practice.MAX_ZOOM) * 1000));
        }
        // During the demo the sticks and keys move by themselves, to show what the hands would do.
        Practice.Input shows = practice.demonstrated();
        boolean showing = stage == Practice.Stage.DEMO;
        zoomStick.show(0, showing ? (float) shows.zoom : 0);
        gimbalStick.show(showing ? (float) shows.pan : 0, showing ? (float) shows.tilt : 0);
        if (showing || padShown) {
            walk.show(showing ? (float) shows.side : 0, showing ? (float) -shows.forward : 0);
            padShown = showing;
        }
        keep.setActivated(walk.locked);
        light(raise, showing ? shows.lift : 0, showing);
        light(turning, showing ? -shows.turn : 0, showing);

        if (stage != shown) {
            shown = stage;
            if (stage == Practice.Stage.DONE || stage == Practice.Stage.DEMO) {
                walk.lock(false);
            }
            Practice.Result result = practice.result();
            boolean done = stage == Practice.Stage.DONE && result != null;
            card.setVisibility(done ? VISIBLE : GONE);
            you.setVisibility(done ? INVISIBLE : VISIBLE); // the score card has the screen to itself
            if (done) {
                StringBuilder marks = new StringBuilder();
                for (int i = 0; i < 3; i++) {
                    marks.append(i < result.stars ? '\u2605' : '\u2606');
                }
                stars.setText(marks + "   " + result.score + " / 100");
                parts.setText("Position " + result.place + "  \u00b7  Framing " + result.framing + "  \u00b7  Zoom "
                        + result.zoom + "\nSmoothness " + result.smooth
                        + (result.level < 0 ? "" : "  \u00b7  Lean " + result.level));
                String words = String.join("\n", result.tips);
                for (int i = 0; i < Practice.ROWS; i++) {
                    String problem = practice.setup.problem(move, i);
                    if (problem != null) {
                        words += "\nSetting: " + problem;
                    }
                }
                int inApp = gimbalPanel.get()[0];
                if (inApp < Practice.topNeeded(move)) {
                    words += "\nYour app's joystick top speed is " + inApp + "%: raise it in Gimbal first.";
                }
                tips.setText(words + "\n\nOn the camera: " + move.mode + " \u00b7 " + Practice.followName(move.follow)
                        + " \u00b7 " + Practice.speedName(move.speed) + " \u00b7 stick " + Practice.topNeeded(move)
                        + "% \u00b7 " + move.zoom + "\u00d7" + (move.track ? " \u00b7 tracking" : ""));
            }
        }
    }

    private static void light(Button[] pair, double value, boolean showing) {
        if (showing || pair[0].getTag() != null) {
            pair[0].setPressed(value > 0.25);
            pair[1].setPressed(value < -0.25);
            pair[0].setTag(showing ? "shown" : null);
        }
    }

    private static void set(TextView view, String words) {
        if (!words.contentEquals(view.getText())) {
            view.setText(words);
        }
    }

    private static LayoutParams at(int width, int height, int gravity, int side, int up) {
        LayoutParams params = new LayoutParams(width, height, gravity);
        if ((gravity & Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK) == Gravity.END) {
            params.rightMargin = side;
        } else {
            params.leftMargin = side;
        }
        params.bottomMargin = up;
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
        // In dp, not sp: these keys are a fixed size, like the camera's own, and larger system text would be cut.
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 14);
        button.setTextColor(0xFFFFFFFF);
        button.setBackgroundResource(R.drawable.bg_chip);
        button.setStateListAnimator(null);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setOnClickListener(click);
        return button;
    }

    private LinearLayout pair(Button[] into, String first, String second, Consumer<Integer> one,
            Consumer<Integer> two) {
        LinearLayout pair = row();
        pair.setGravity(Gravity.TOP); // centred, the gap below would push the keys past the row's top
        into[0] = hold(first, one);
        into[1] = hold(second, two);
        for (int i = 0; i < 2; i++) {
            into[i].setTextSize(12);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(66), dp(44));
            size.setMargins(i == 0 ? 0 : dp(5), 0, 0, dp(4));
            pair.addView(into[i], size);
        }
        return pair;
    }

    /** A button that acts for as long as it is held down. */
    private Button hold(String words, Consumer<Integer> pressed) {
        Button button = button(words, null);
        button.setPadding(0, 0, 0, 0);
        button.setLineSpacing(0, 0.95f);
        button.setOnTouchListener((view, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.setPressed(true);
                pressed.accept(1);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.setPressed(false);
                pressed.accept(0);
            }
            return true;
        });
        return button;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    /** The walking pad: {x, y} each -1 to 1, y downwards. Not a camera control. */
    private final class Pad extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String label;
        private final BiConsumer<Double, Double> moved;
        private float x;
        private float y;
        private boolean down;
        /** True to leave the walking going once the thumb lifts. */
        boolean locked;

        void lock(boolean on) {
            locked = on;
            if (!on && !down) {
                x = y = 0;
                moved.accept(0.0, 0.0);
                invalidate();
            }
        }

        Pad(String label, BiConsumer<Double, Double> moved) {
            super(activity);
            this.label = label;
            this.moved = moved;
            setContentDescription(label);
        }

        void show(float toX, float toY) {
            if (!down && (x != toX || y != toY)) {
                x = toX;
                y = toY;
                invalidate();
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            down = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
            if (!down && locked) {
                return true;
            }
            if (!down) {
                x = y = 0;
            } else {
                float reach = getWidth() * 0.34f;
                x = (event.getX() - getWidth() / 2f) / reach;
                y = (event.getY() - getHeight() / 2f) / reach;
                float far = (float) Math.hypot(x, y);
                if (far > 1) {
                    x /= far;
                    y /= far;
                }
            }
            moved.accept(Math.abs(x) < 0.12 ? 0.0 : x, Math.abs(y) < 0.12 ? 0.0 : y);
            invalidate();
            return true;
        }

        @Override protected void onDraw(Canvas canvas) {
            float middle = getWidth() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xD0143450);
            canvas.drawCircle(middle, middle, middle, paint);
            paint.setColor(0xFF5AC8FA);
            canvas.drawCircle(middle + x * getWidth() * 0.27f, middle + y * getWidth() * 0.27f, getWidth() * 0.16f,
                    paint);
            paint.setColor(0xCCFFFFFF);
            paint.setTextSize(dp(12));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, middle, getHeight() - dp(10), paint);
        }
    }

    /** The subject on the picture: drag a box round them to have the camera follow, as on the real screen. */
    private final class Subject extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float fromX;
        private float fromY;
        private float toX;
        private float toY;
        private boolean dragging;

        Subject() {
            super(activity);
            setContentDescription("Picture");
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                fromX = toX = event.getX();
                fromY = toY = event.getY();
                dragging = true;
            } else if (action == MotionEvent.ACTION_MOVE) {
                toX = event.getX();
                toY = event.getY();
            } else if (action == MotionEvent.ACTION_UP) {
                dragging = false;
                track();
            } else {
                dragging = false;
            }
            invalidate();
            return true;
        }

        private void track() {
            if (Math.abs(toX - fromX) < dp(24) || Math.abs(toY - fromY) < dp(24)) {
                return;
            }
            float[] box = practice.subjectBox(getWidth(), getHeight());
            float x = box == null ? 0 : (box[0] + box[2]) / 2;
            float y = box == null ? 0 : (box[1] + box[3]) / 2;
            if (box != null && x > Math.min(fromX, toX) && x < Math.max(fromX, toX)
                    && y > Math.min(fromY, toY) && y < Math.max(fromY, toY)) {
                practice.setup.track = true;
                practice.tracking = true;
            } else {
                say("Draw the box around your subject");
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            if (dragging) {
                paint.setColor(0xFFFFFFFF);
                canvas.drawRect(Math.min(fromX, toX), Math.min(fromY, toY), Math.max(fromX, toX),
                        Math.max(fromY, toY), paint);
            }
            if (practice != null && practice.tracking) {
                float[] box = practice.subjectBox(getWidth(), getHeight());
                if (box != null) {
                    float tall = Math.abs(box[3] - box[1]);
                    float middle = (box[0] + box[2]) / 2;
                    paint.setColor(0xFF4CD964);
                    canvas.drawRoundRect(middle - tall * 0.2f, box[1], middle + tall * 0.2f, box[3], dp(8), dp(8),
                            paint);
                }
            }
        }
    }
}
