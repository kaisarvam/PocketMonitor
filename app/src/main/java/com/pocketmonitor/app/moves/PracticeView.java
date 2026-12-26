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
import android.widget.TextView;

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
    private final Button assist;
    private final Button record;
    private final Button demo;
    private final Pad walk;
    private final Pad aim;
    private final LinearLayout leaning;
    private final LinearLayout card;
    private final TextView stars;
    private final TextView parts;
    private final TextView tips;
    private final Practice.Input held = new Practice.Input();
    private final BiConsumer<Move, Practice.Result> finished;
    private final Consumer<String> speak;
    private final Runnable closed;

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

        LinearLayout name = row();
        Button back = button("\u2039  Tutorial", v -> close());
        name.addView(back, new LinearLayout.LayoutParams(-2, dp(38)));
        title = text(16, 0xFFFFFFFF);
        title.setShadowLayer(dp(3), 0, 1, 0xFF000000);
        title.setMaxWidth(dp(210));
        LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
        beside.leftMargin = dp(10);
        name.addView(title, beside);
        controls.addView(name, at(-2, -2, Gravity.TOP | Gravity.START, 0, 0));

        LinearLayout advice = column();
        advice.setGravity(Gravity.CENTER_HORIZONTAL);
        hint = text(20, 0xFFFFFFFF);
        hint.setBackgroundResource(R.drawable.bg_float);
        hint.setPadding(dp(18), dp(6), dp(18), dp(6));
        advice.addView(hint, new LinearLayout.LayoutParams(-2, -2));
        line = text(13, 0xFFFFFFFF);
        line.setGravity(Gravity.CENTER);
        line.setShadowLayer(dp(3), 0, 1, 0xFF000000);
        line.setMaxWidth(dp(440));
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
        under.topMargin = dp(6);
        advice.addView(line, under);
        controls.addView(advice, at(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 0));

        LinearLayout corner = column();
        corner.setGravity(Gravity.END);
        map = new MoveView(activity, true);
        map.setAlpha(0.92f);
        map.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        corner.addView(map, new LinearLayout.LayoutParams(dp(230), dp(160)));
        guide = button("Guide", v -> {
            guiding = !guiding;
            refresh();
        });
        assist = button("Aim assist", v -> {
            practice.assist = !practice.assist;
            refresh();
        });
        LinearLayout toggles = row();
        toggles.addView(guide, new LinearLayout.LayoutParams(-2, dp(36)));
        LinearLayout.LayoutParams after = new LinearLayout.LayoutParams(-2, dp(36));
        after.leftMargin = dp(6);
        toggles.addView(assist, after);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(-2, -2);
        below.topMargin = dp(8);
        corner.addView(toggles, below);
        controls.addView(corner, at(-2, -2, Gravity.TOP | Gravity.END, 0, 0));

        walk = new Pad("WALK", (x, y) -> {
            held.side = x;
            held.forward = -y;
        });
        controls.addView(walk, at(dp(150), dp(150), Gravity.BOTTOM | Gravity.START, 0, 0));
        aim = new Pad("AIM", (x, y) -> {
            held.pan = x;
            held.tilt = -y;
        });
        controls.addView(aim, at(dp(150), dp(150), Gravity.BOTTOM | Gravity.END, 0, 0));

        LinearLayout height = column();
        height.addView(hold("\u25b2\nRaise", v -> held.lift = v), new LinearLayout.LayoutParams(dp(62), dp(62)));
        LinearLayout.LayoutParams lower = new LinearLayout.LayoutParams(dp(62), dp(62));
        lower.topMargin = dp(8);
        height.addView(hold("\u25bc\nLower", v -> held.lift = -v), lower);
        controls.addView(height, at(-2, -2, Gravity.BOTTOM | Gravity.START, dp(158), 0));

        leaning = column();
        leaning.addView(hold("\u21bb\nLean", v -> held.lean = v), new LinearLayout.LayoutParams(dp(62), dp(62)));
        LinearLayout.LayoutParams other = new LinearLayout.LayoutParams(dp(62), dp(62));
        other.topMargin = dp(8);
        leaning.addView(hold("\u21ba\nLean", v -> held.lean = -v), other);
        controls.addView(leaning, at(-2, -2, Gravity.BOTTOM | Gravity.END, dp(158), 0));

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
        takes.addView(demo, new LinearLayout.LayoutParams(dp(130), dp(46)));
        record = button("Record take", v -> {
            Practice.Stage stage = practice.stage();
            if (stage == Practice.Stage.TRY || stage == Practice.Stage.DONE || stage == Practice.Stage.DEMO) {
                practice.record();
            } else {
                practice.reset();
            }
        });
        LinearLayout.LayoutParams main = new LinearLayout.LayoutParams(dp(170), dp(46));
        main.leftMargin = dp(10);
        takes.addView(record, main);
        bottom.addView(takes);
        LinearLayout lens = row();
        lens.addView(hold("\u2212", v -> held.zoom = -v), new LinearLayout.LayoutParams(dp(58), dp(42)));
        for (int times : new int[] {1, 3, 6}) {
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(54), dp(42));
            size.leftMargin = dp(8);
            lens.addView(button(times + "\u00d7", v -> practice.zoomTo(times)), size);
        }
        LinearLayout.LayoutParams plus = new LinearLayout.LayoutParams(dp(58), dp(42));
        plus.leftMargin = dp(8);
        lens.addView(hold("+", v -> held.zoom = v), plus);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(-2, -2);
        row.topMargin = dp(8);
        bottom.addView(lens, row);
        controls.addView(bottom, at(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, 0));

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
        tips = text(15, 0xFFFFFFFF);
        tips.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = dp(10);
        card.addView(tips, gap);
        LinearLayout choices = row();
        choices.addView(button("Try again", v -> practice.record()), new LinearLayout.LayoutParams(dp(120), dp(42)));
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(dp(130), dp(42));
        next.leftMargin = dp(8);
        choices.addView(button("My replay", v -> practice.replay()), next);
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(dp(100), dp(42));
        last.leftMargin = dp(8);
        choices.addView(button("Close", v -> practice.reset()), last);
        LinearLayout.LayoutParams foot = new LinearLayout.LayoutParams(-2, -2);
        foot.topMargin = dp(14);
        card.addView(choices, foot);
        controls.addView(card, at(dp(430), -2, Gravity.CENTER, 0, 0));
    }

    boolean isOpen() {
        return getVisibility() == VISIBLE;
    }

    void open(Move move) {
        practice = new Practice(move);
        title.setText(move.name);
        boolean leans = false;
        for (int i = 0; i <= 10; i++) {
            leans |= Math.abs(move.pose(i / 10.0).roll) > 1;
        }
        leaning.setVisibility(leans ? VISIBLE : GONE);
        shown = null;
        said = "";
        cutUntil = 0;
        setVisibility(VISIBLE);
        setKeepScreenOn(true);
        requestApplyInsets();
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
        held.forward = held.side = held.lift = held.pan = held.tilt = held.zoom = held.lean = 0;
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
        boolean following = guiding && (stage == Practice.Stage.TAKE || stage == Practice.Stage.TRY
                || stage == Practice.Stage.COUNTDOWN);
        picture.live(move, practice.progress(), mine, wanted, following);
        map.live(move, practice.progress(), mine, wanted, guiding);

        String step = move.steps[stage == Practice.Stage.TRY || stage == Practice.Stage.COUNTDOWN ? 0
                : stage == Practice.Stage.DONE ? 3 : practice.progress() < 0.5 ? 1 : 2].text;
        if (!step.equals(said) && stage != Practice.Stage.DONE) {
            said = step;
            speak.accept(step);
        }
        line.setVisibility(stage == Practice.Stage.DONE ? GONE : VISIBLE); // the score card says enough
        set(line, stage == Practice.Stage.TRY ? step + "\nTry the controls freely. A take starts from the first position."
                : step);
        boolean cutting = SystemClock.uptimeMillis() < cutUntil;
        String tip = cutting ? "Cut: a new shot" : stage == Practice.Stage.DEMO ? "Demo: watch how it is done"
                : stage == Practice.Stage.REPLAY ? "Your take"
                : following ? practice.hint() : "";
        set(hint, tip);
        hint.setVisibility(tip.isEmpty() ? GONE : VISIBLE);
        hint.setTextColor(tip.startsWith("On target") ? 0xFF4CD964 : ACCENT);

        set(countdown, stage == Practice.Stage.COUNTDOWN ? String.valueOf(practice.countdown()) : "");
        set(record, stage == Practice.Stage.TAKE || stage == Practice.Stage.COUNTDOWN ? "\u25a0  Stop"
                : stage == Practice.Stage.REPLAY ? "\u25a0  Stop replay" : "\u25cf  Record take");
        set(demo, stage == Practice.Stage.DEMO ? "Stop demo" : "Watch demo");
        demo.setEnabled(stage == Practice.Stage.TRY || stage == Practice.Stage.DEMO || stage == Practice.Stage.DONE);
        demo.setAlpha(demo.isEnabled() ? 1 : 0.4f);
        guide.setActivated(guiding);
        assist.setActivated(practice.assist);
        assist.setEnabled(stage == Practice.Stage.TRY);
        aim.setAlpha(practice.assist ? 0.3f : 1);

        if (stage != shown) {
            shown = stage;
            Practice.Result result = practice.result();
            boolean done = stage == Practice.Stage.DONE && result != null;
            card.setVisibility(done ? VISIBLE : GONE);
            if (done) {
                StringBuilder marks = new StringBuilder();
                for (int i = 0; i < 3; i++) {
                    marks.append(i < result.stars ? '\u2605' : '\u2606');
                }
                stars.setText(marks + "   " + result.score + " / 100");
                parts.setText("Position " + result.place + "  \u00b7  Framing " + result.framing + "  \u00b7  Zoom "
                        + result.zoom + "\nSmoothness " + result.smooth
                        + (result.level < 0 ? "" : "  \u00b7  Lean " + result.level)
                        + (practice.assist ? "  \u00b7  with aim assist" : ""));
                tips.setText(String.join("\n", result.tips));
            }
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
        button.setTextSize(14);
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

    /** A thumb stick that springs back to the middle: {x, y} each -1 to 1, y downwards. */
    private final class Pad extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String label;
        private final BiConsumer<Double, Double> moved;
        private float x;
        private float y;

        Pad(String label, BiConsumer<Double, Double> moved) {
            super(activity);
            this.label = label;
            this.moved = moved;
            setContentDescription(label);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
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
            paint.setColor(0xB0101218);
            canvas.drawCircle(middle, middle, middle, paint);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(middle + x * getWidth() * 0.27f, middle + y * getWidth() * 0.27f, getWidth() * 0.16f,
                    paint);
            paint.setColor(0xCCFFFFFF);
            paint.setTextSize(dp(12));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(label, middle, getHeight() - dp(10), paint);
        }
    }
}
