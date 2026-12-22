package com.pocketmonitor.app.moves;

import android.app.Activity;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.pocketmonitor.app.R;

/** The special moves screen, and the small reminder that stays on the live view while filming. */
public final class MoveGuide {
    /** What a move needs of the camera. */
    public interface Camera {
        void setUp(int follow, int speed, double zoom);

        /** Turns the gimbal to these angles, taking {@code tenths} of a second. */
        void point(float pan, float tilt, int tenths);

        void zoomTo(double factor);

        /** Stops the gimbal where it is. */
        void halt();

        /** The gimbal's reported angles, NaN before the first report, and the reported zoom. */
        float pan();

        float tilt();

        double zoom();
    }

    private static final long FRAME_MS = 33;
    private static final int ACCENT = 0xFFFFC83D;

    private final Activity activity;
    private final MoveRunner runner;
    private final Button start;
    private final FrameLayout screen;
    private final LinearLayout reminder;

    private final LinearLayout list;
    private final MoveView picture;
    private final MoveView map;
    private final TextView title;
    private final TextView facts;
    private final TextView checks;
    private final TextView[] lines = new TextView[4];
    private final ScrollView text;
    private final Button pause;

    private final MoveView small;
    private final TextView smallTitle;
    private final TextView smallStep;
    private final TextView smallCount;

    private Move move = Moves.ALL[0];
    private long started;
    private long pausedAt = -1;
    private int reminderStep;

    private final Runnable frame = this::tick;

    /** Adds the screen and the reminder to {@code parent}, just under {@code below}. */
    public MoveGuide(Activity activity, ViewGroup parent, View below, Camera camera) {
        this.activity = activity;
        runner = new MoveRunner(camera);

        screen = new FrameLayout(activity);
        screen.setBackgroundColor(0xFF0D0E12);
        screen.setClickable(true); // nothing behind it can be touched
        screen.setVisibility(View.GONE);

        LinearLayout column = box(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(28), dp(20), dp(16));
        screen.addView(column, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = box(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(label("Special moves", 22, 0xFFFFFFFF), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("Close", v -> close()), new LinearLayout.LayoutParams(-2, dp(44)));
        column.addView(header, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = box(LinearLayout.HORIZONTAL);
        column.addView(body, margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 12, 0, 0));

        list = box(LinearLayout.VERTICAL);
        ScrollView names = new ScrollView(activity);
        names.addView(list);
        body.addView(names, new LinearLayout.LayoutParams(dp(170), -1));
        for (int i = 0; i < Moves.ALL.length; i++) {
            Move choice = Moves.ALL[i];
            Button item = button((i + 1) + "  " + choice.name, v -> choose(choice));
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            list.addView(item, margins(new LinearLayout.LayoutParams(-1, dp(46)), 0, 0, 0, 8));
        }

        LinearLayout views = box(LinearLayout.VERTICAL);
        body.addView(views, margins(new LinearLayout.LayoutParams(0, -1, 1.2f), 16, 0, 0, 0));
        views.addView(label("What your camera sees", 12, 0xB3FFFFFF));
        picture = new MoveView(activity, false);
        views.addView(framed(picture), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 8));
        views.addView(label("Where you move", 12, 0xB3FFFFFF));
        map = new MoveView(activity, true);
        views.addView(framed(map), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 0));

        LinearLayout right = box(LinearLayout.VERTICAL);
        body.addView(right, margins(new LinearLayout.LayoutParams(0, -1, 1), 16, 0, 0, 0));
        LinearLayout words = box(LinearLayout.VERTICAL);
        title = label("", 20, 0xFFFFFFFF);
        words.addView(title);
        facts = label("", 13, 0xFFFFFFFF);
        words.addView(facts, margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
        checks = label("", 14, 0xFFFFFFFF);
        checks.setBackgroundResource(R.drawable.bg_card);
        checks.setPadding(dp(14), dp(10), dp(14), dp(12));
        words.addView(checks, margins(new LinearLayout.LayoutParams(-1, -2), 0, 12, 0, 8));
        for (int i = 0; i < lines.length; i++) {
            int index = i;
            lines[i] = label("", 15, 0xFFFFFFFF);
            lines[i].setPadding(dp(12), dp(8), dp(12), dp(8));
            lines[i].setOnClickListener(v -> jump(index));
            words.addView(lines[i], margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
        }
        text = new ScrollView(activity);
        text.addView(words);
        right.addView(text, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout actions = box(LinearLayout.HORIZONTAL);
        pause = button("Pause", v -> togglePause());
        actions.addView(pause, new LinearLayout.LayoutParams(0, dp(46), 0.8f));
        actions.addView(button("Set up camera", v -> setUp()),
                margins(new LinearLayout.LayoutParams(0, dp(46), 1.2f), 8, 0, 0, 0));
        actions.addView(button("Use while filming", v -> remind()),
                margins(new LinearLayout.LayoutParams(0, dp(46), 1.3f), 8, 0, 0, 0));
        right.addView(actions, margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));

        // One low strip above the zoom bar, so the picture stays clear while filming.
        reminder = box(LinearLayout.HORIZONTAL);
        reminder.setGravity(Gravity.CENTER_VERTICAL);
        reminder.setBackgroundResource(R.drawable.bg_sheet);
        reminder.setPadding(dp(8), dp(6), dp(8), dp(6));
        reminder.setVisibility(View.GONE);
        small = new MoveView(activity, false);
        reminder.addView(framed(small), new LinearLayout.LayoutParams(dp(68), dp(38)));
        LinearLayout beside = box(LinearLayout.VERTICAL);
        reminder.addView(beside, margins(new LinearLayout.LayoutParams(0, -2, 1), 10, 0, 8, 0));
        LinearLayout top = box(LinearLayout.HORIZONTAL);
        smallTitle = label("", 12, ACCENT);
        top.addView(smallTitle);
        smallCount = label("", 12, 0xB3FFFFFF);
        top.addView(smallCount, margins(new LinearLayout.LayoutParams(-2, -2), 8, 0, 0, 0));
        beside.addView(top);
        smallStep = label("", 12, 0xFFFFFFFF);
        smallStep.setLineSpacing(0, 1);
        beside.addView(smallStep);
        reminder.addView(button("Next", v -> remindStep(reminderStep + 1)), new LinearLayout.LayoutParams(-2, dp(36)));
        start = button("", v -> startOrStop());
        reminder.addView(start, margins(new LinearLayout.LayoutParams(-2, dp(36)), 6, 0, 0, 0));
        reminder.addView(button("✕", v -> closeReminder()), margins(new LinearLayout.LayoutParams(dp(40), dp(36)), 6, 0, 0, 0));

        int index = parent.indexOfChild(below);
        FrameLayout.LayoutParams card = new FrameLayout.LayoutParams(dp(560), -2,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        card.bottomMargin = dp(78);
        parent.addView(reminder, index, card);
        parent.addView(screen, index + 1, new FrameLayout.LayoutParams(-1, -1));
    }

    public boolean isOpen() {
        return screen.getVisibility() == View.VISIBLE;
    }

    public void open() {
        runner.stop();
        reminder.setVisibility(View.GONE);
        screen.setVisibility(View.VISIBLE);
        choose(move);
    }

    public void close() {
        screen.setVisibility(View.GONE);
        screen.removeCallbacks(frame);
    }

    /** The operator took the gimbal or the zoom, or the app left the screen: the move lets go. */
    public void interrupt() {
        if (runner.running()) {
            runner.stop();
            showStart("Run again");
        }
    }

    public void closeReminder() {
        runner.stop();
        reminder.setVisibility(View.GONE);
        screen.removeCallbacks(frame);
    }

    private void choose(Move next) {
        move = next;
        title.setText(next.name);
        String gear = next.monopod ? "Monopod required" : "Hand-held, no monopod needed";
        SpannableString line = new SpannableString(next.level + "  ·  " + gear + "\n" + next.summary);
        line.setSpan(new ForegroundColorSpan(ACCENT), 0, line.toString().indexOf('\n'), 0);
        facts.setText(line);
        StringBuilder before = new StringBuilder("Before you start");
        for (String check : next.before) {
            before.append("\n•  ").append(check);
        }
        before.append("\n•  Camera setup: ").append(setting(next));
        before.append("\n•  The camera ").append(next.cameraPart);
        SpannableString styled = new SpannableString(before);
        styled.setSpan(new ForegroundColorSpan(ACCENT), 0, "Before you start".length(), 0);
        checks.setText(styled);
        for (int i = 0; i < list.getChildCount(); i++) {
            list.getChildAt(i).setActivated(Moves.ALL[i] == next);
        }
        text.scrollTo(0, 0);
        jump(0);
    }

    private static String setting(Move move) {
        String follow = move.follow == 2 ? "Follow" : move.follow == 3 ? "Tilt locked" : "Direction lock";
        String speed = move.speed == 8 ? "slow" : "normal";
        return follow + ", " + speed + " speed, " + Math.round(move.zoom) + "× zoom.";
    }

    private void jump(int step) {
        started = SystemClock.uptimeMillis() - Timeline.startOf(move, step);
        pausedAt = -1;
        pause.setText("Pause");
        run();
    }

    private void togglePause() {
        if (pausedAt < 0) {
            pausedAt = SystemClock.uptimeMillis();
            pause.setText("Play");
        } else {
            started += SystemClock.uptimeMillis() - pausedAt;
            pausedAt = -1;
            pause.setText("Pause");
            run();
        }
    }

    private void run() {
        screen.removeCallbacks(frame);
        tick();
    }

    private void tick() {
        boolean full = isOpen();
        if (!full && reminder.getVisibility() != View.VISIBLE) {
            return;
        }
        long time = SystemClock.uptimeMillis() - started;
        if (full) {
            Timeline now = Timeline.at(move, time);
            picture.show(move, now.progress);
            map.show(move, now.progress);
            for (int i = 0; i < lines.length; i++) {
                type(lines[i], i, now);
            }
        } else {
            // The reminder keeps to the step chosen; only its little picture plays.
            small.show(move, (time % 7000) / 5000.0);
        }
        if (pausedAt < 0 || !full) {
            screen.postDelayed(frame, FRAME_MS);
        }
    }

    /** Steps before the current one are whole, the current one types itself, later ones wait, dimmed. */
    private void type(TextView line, int index, Timeline now) {
        String words = (index + 1) + ".  " + move.steps[index].text;
        int prefix = words.length() - move.steps[index].text.length();
        int shown = index == now.step ? prefix + now.letters : words.length();
        SpannableString styled = new SpannableString(words);
        if (shown < words.length()) {
            // Letters not yet typed keep their room, so nothing jumps.
            styled.setSpan(new ForegroundColorSpan(0x00000000), shown, words.length(), 0);
        }
        line.setText(styled);
        line.setAlpha(index <= now.step ? 1f : 0.4f);
        line.setBackgroundResource(index == now.step ? R.drawable.bg_card : 0);
        line.setPadding(dp(12), dp(8), dp(12), dp(8));
    }

    private void setUp() {
        say("Setting up the camera…");
        runner.setUp(move, this::say);
    }

    private void say(String words) {
        android.widget.Toast.makeText(activity, words, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void startOrStop() {
        if (runner.running()) {
            interrupt();
        } else {
            runner.start(move, this::showStart, () -> { });
        }
    }

    private void showStart(String words) {
        boolean running = runner.running();
        start.setText(running ? "Stop · " + words : words);
        start.setActivated(running);
    }

    private void remind() {
        close();
        smallTitle.setText(move.name + (move.monopod ? " · monopod required" : ""));
        reminder.setVisibility(View.VISIBLE);
        start.setVisibility(move.moves() ? View.VISIBLE : View.GONE);
        showStart("Start move");
        started = SystemClock.uptimeMillis();
        pausedAt = -1;
        remindStep(0);
        run();
    }

    private void remindStep(int step) {
        reminderStep = step % move.steps.length;
        smallCount.setText("Step " + (reminderStep + 1) + " of " + move.steps.length);
        smallStep.setText(move.steps[reminderStep].text);
    }

    private View framed(MoveView view) {
        view.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        return view;
    }

    private LinearLayout box(int orientation) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(orientation);
        box.setBaselineAligned(false);
        return box;
    }

    private TextView label(String words, int size, int colour) {
        TextView view = new TextView(activity);
        view.setText(words);
        view.setTextSize(size);
        view.setTextColor(colour);
        view.setLineSpacing(dp(2), 1);
        return view;
    }

    private Button button(String words, View.OnClickListener onClick) {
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
        button.setOnClickListener(onClick);
        return button;
    }

    private static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams params, int left, int top, int right,
            int bottom) {
        params.setMargins(dpOf(left), dpOf(top), dpOf(right), dpOf(bottom));
        return params;
    }

    private static int dpOf(int value) {
        return Math.round(value * android.content.res.Resources.getSystem().getDisplayMetrics().density);
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
