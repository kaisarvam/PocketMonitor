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

import com.pocketmonitor.app.Icons;
import com.pocketmonitor.app.R;
import com.pocketmonitor.app.Screen;

import java.util.ArrayList;
import java.util.List;

/**
 * The special moves tutorials, and the small reminder that can stay on the live view while filming. It only
 * teaches: nothing here moves the camera, and it works without one.
 */
public final class MoveGuide {
    private static final long FRAME_MS = 33;
    private static final int ACCENT = 0xFFFFC233;

    private final Activity activity;
    private final View live;
    private final FrameLayout screen;
    private final LinearLayout reminder;

    private final ScrollView names;
    private final Button[] items = new Button[Moves.ALL.length];
    private final Button shotTab;
    private final Button appTab;
    private final LinearLayout shotViews;
    private final LinearLayout appViews;
    private final MoveView picture;
    private final MoveView map;
    private final ControlView controls;
    private final TextView caption;
    private final TextView title;
    private final TextView facts;
    private final TextView checks;
    private final LinearLayout linesBox;
    private final List<TextView> lines = new ArrayList<>();
    private final ScrollView text;
    private final Button pause;
    private final Button film;

    private final MoveView small;
    private final TextView smallTitle;
    private final TextView smallStep;
    private final TextView smallCount;

    private Move move = Moves.ALL[0];
    private List<Controls.Action> actions = Controls.of(move);
    /** True while the tutorial shows the app's buttons rather than the shot. */
    private boolean inApp;
    private int shownAction = -1;
    private long started;
    private long pausedAt = -1;
    private int reminderStep;

    private final Runnable frame = this::tick;

    /**
     * @param root the whole window, so the tutorials open with or without a camera
     * @param below the view of {@code root} the tutorials sit under
     * @param live the live view, which holds the reminder
     */
    public MoveGuide(Activity activity, ViewGroup root, View below, FrameLayout live) {
        this.activity = activity;
        this.live = live;

        screen = new FrameLayout(activity);
        screen.setBackgroundColor(0xFF0D0E12);
        screen.setClickable(true); // nothing behind it can be touched
        screen.setVisibility(View.GONE);
        screen.setTag("ownCutout");

        LinearLayout column = box(LinearLayout.VERTICAL);
        column.setPadding(dp(phone() ? 10 : 20), dp(phone() ? 6 : 12), dp(phone() ? 10 : 20), dp(phone() ? 8 : 16));
        screen.addView(column, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = box(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading = label("", phone() ? 17 : 22, 0xFFFFFFFF);
        Icons.set(heading, R.drawable.ic_moves, "Special moves \u00b7 " + Moves.ALL.length + " tutorials");
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button("Close", R.drawable.ic_close, v -> close()), new LinearLayout.LayoutParams(-2, dp(phone() ? 34 : 44)));
        column.addView(header, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = box(LinearLayout.HORIZONTAL);
        column.addView(body, margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, phone() ? 4 : 10, 0, 0));

        LinearLayout list = box(LinearLayout.VERTICAL);
        names = new ScrollView(activity);
        names.addView(list);
        body.addView(names, new LinearLayout.LayoutParams(dp(phone() ? 200 : 230), -1));
        String category = "";
        for (int i = 0; i < Moves.ALL.length; i++) {
            Move choice = Moves.ALL[i];
            if (!choice.category.equals(category)) {
                category = choice.category;
                TextView group = label(category.toUpperCase(java.util.Locale.ROOT), 11, ACCENT);
                group.setLetterSpacing(0.08f);
                group.setPadding(dp(6), dp(i == 0 ? 0 : 10), 0, dp(6));
                list.addView(group);
            }
            Button item = button((i + 1) + "  " + choice.name, v -> choose(choice));
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            item.setMaxLines(1);
            item.setEllipsize(android.text.TextUtils.TruncateAt.END);
            items[i] = item;
            list.addView(item, margins(new LinearLayout.LayoutParams(-1, dp(phone() ? 34 : 40)), 0, 0, 0, phone() ? 3 : 6));
        }

        LinearLayout middle = box(LinearLayout.VERTICAL);
        body.addView(middle, margins(new LinearLayout.LayoutParams(0, -1, 1.7f), 16, 0, 0, 0));
        LinearLayout tabs = box(LinearLayout.HORIZONTAL);
        tabs.setBackgroundResource(R.drawable.bg_float);
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        shotTab = button("The shot", R.drawable.ic_video, v -> show(false));
        appTab = button("In the app", R.drawable.ic_monitor, v -> show(true));
        for (Button tab : new Button[] {shotTab, appTab}) {
            tab.setBackgroundResource(R.drawable.bg_segment);
            tabs.addView(tab, new LinearLayout.LayoutParams(0, dp(phone() ? 30 : 38), 1));
        }
        middle.addView(tabs, new LinearLayout.LayoutParams(-1, -2));

        shotViews = box(LinearLayout.VERTICAL);
        middle.addView(shotViews, margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 8, 0, 0));
        shotViews.addView(label("What your camera sees", 12, 0xB3FFFFFF));
        picture = new MoveView(activity, false);
        shotViews.addView(framed(picture), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 8));
        shotViews.addView(label("Where you move", 12, 0xB3FFFFFF));
        map = new MoveView(activity, true);
        shotViews.addView(framed(map), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 0));

        appViews = box(LinearLayout.VERTICAL);
        appViews.setGravity(Gravity.CENTER);
        middle.addView(appViews, margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 8, 0, 0));
        controls = new ControlView(activity);
        appViews.addView(framed(controls), new LinearLayout.LayoutParams(-1, -2));
        caption = label("", 16, 0xFFFFFFFF);
        caption.setGravity(Gravity.CENTER);
        caption.setMinLines(2);
        caption.setBackgroundResource(R.drawable.bg_card);
        caption.setPadding(dp(14), dp(10), dp(14), dp(10));
        appViews.addView(caption, margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));

        LinearLayout right = box(LinearLayout.VERTICAL);
        body.addView(right, margins(new LinearLayout.LayoutParams(0, -1, 1), 16, 0, 0, 0));
        LinearLayout words = box(LinearLayout.VERTICAL);
        title = label("", phone() ? 17 : 20, 0xFFFFFFFF);
        words.addView(title);
        facts = label("", 13, 0xFFFFFFFF);
        words.addView(facts, margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
        checks = label("", 14, 0xFFFFFFFF);
        checks.setBackgroundResource(R.drawable.bg_card);
        checks.setPadding(dp(14), dp(10), dp(14), dp(12));
        words.addView(checks, margins(new LinearLayout.LayoutParams(-1, -2), 0, 12, 0, 8));
        linesBox = box(LinearLayout.VERTICAL);
        words.addView(linesBox);
        text = new ScrollView(activity);
        text.addView(words);
        right.addView(text, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout buttons = box(LinearLayout.HORIZONTAL);
        pause = button("Pause", R.drawable.ic_pause, v -> togglePause());
        buttons.addView(pause, new LinearLayout.LayoutParams(0, dp(phone() ? 36 : 46), 1));
        film = button("Use while filming", R.drawable.ic_video, v -> remind());
        buttons.addView(film, margins(new LinearLayout.LayoutParams(0, dp(phone() ? 36 : 46), 1.5f), 8, 0, 0, 0));
        right.addView(buttons, margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));

        // One low strip under the top bar, clear of the zoom bar and the gimbal buttons.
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
        reminder.addView(button("Next", R.drawable.ic_next, v -> remindStep(reminderStep + 1)),
                new LinearLayout.LayoutParams(-2, dp(36)));
        reminder.addView(button("", R.drawable.ic_close, v -> closeReminder()),
                margins(new LinearLayout.LayoutParams(dp(44), dp(36)), 6, 0, 0, 0));

        FrameLayout.LayoutParams card = new FrameLayout.LayoutParams(dp(560), -2,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        card.topMargin = dp(60);
        live.addView(reminder, card);
        Screen.runToEdge(screen, column, names);
        int index = root.indexOfChild(below);
        root.addView(screen, index < 0 ? root.getChildCount() : index, new FrameLayout.LayoutParams(-1, -1));
    }

    public boolean isOpen() {
        return screen.getVisibility() == View.VISIBLE;
    }

    public void open() {
        reminder.setVisibility(View.GONE);
        // The reminder belongs on the live view, so without a camera there is nothing to use it on.
        film.setVisibility(live.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        screen.setVisibility(View.VISIBLE);
        choose(move);
    }

    public void close() {
        screen.setVisibility(View.GONE);
        screen.removeCallbacks(frame);
    }

    public void closeReminder() {
        reminder.setVisibility(View.GONE);
        screen.removeCallbacks(frame);
    }

    private void choose(Move next) {
        move = next;
        actions = Controls.of(next);
        title.setText(next.name);
        String gear = next.monopod ? "Monopod required" : "Hand-held, no monopod needed";
        SpannableString line = new SpannableString(next.level + "  \u00b7  " + gear + "\n" + next.summary);
        line.setSpan(new ForegroundColorSpan(ACCENT), 0, line.toString().indexOf('\n'), 0);
        facts.setText(line);
        for (int i = 0; i < items.length; i++) {
            items[i].setActivated(Moves.ALL[i] == next);
        }
        show(inApp);
    }

    /** Shows either the shot and where to walk, or the app's buttons, from the beginning. */
    private void show(boolean app) {
        inApp = app;
        shotTab.setActivated(!app);
        appTab.setActivated(app);
        shotViews.setVisibility(app ? View.GONE : View.VISIBLE);
        appViews.setVisibility(app ? View.VISIBLE : View.GONE);
        StringBuilder before = new StringBuilder("Before you start");
        for (String check : move.before) {
            before.append("\n\u2022  ").append(check);
        }
        before.append("\n\u2022  Film in ").append(move.mode).append(", ").append(move.zoom).append("\u00d7 zoom.");
        SpannableString styled = new SpannableString(before);
        styled.setSpan(new ForegroundColorSpan(ACCENT), 0, "Before you start".length(), 0);
        checks.setText(styled);
        checks.setVisibility(app ? View.GONE : View.VISIBLE);
        linesBox.removeAllViews();
        lines.clear();
        int count = app ? actions.size() : move.steps.length;
        for (int i = 0; i < count; i++) {
            int index = i;
            TextView item = label("", app ? 14 : 15, 0xFFFFFFFF);
            item.setOnClickListener(v -> jump(index));
            linesBox.addView(item, margins(new LinearLayout.LayoutParams(-1, -2), 0, 4, 0, 0));
            lines.add(item);
        }
        shownAction = -1;
        text.scrollTo(0, 0);
        jump(0);
    }

    private void jump(int step) {
        long from = 1;
        if (inApp) {
            for (int i = 0; i < step; i++) {
                from += Math.round(actions.get(i).seconds() * 1000);
            }
        } else {
            from = Timeline.startOf(move, step);
        }
        started = SystemClock.uptimeMillis() - from;
        pausedAt = -1;
        Icons.set(pause, R.drawable.ic_pause, "Pause");
        run();
    }

    private void togglePause() {
        if (pausedAt < 0) {
            pausedAt = SystemClock.uptimeMillis();
            Icons.set(pause, R.drawable.ic_play, "Play");
        } else {
            started += SystemClock.uptimeMillis() - pausedAt;
            pausedAt = -1;
            Icons.set(pause, R.drawable.ic_pause, "Pause");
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
        if (!full) {
            // The reminder keeps to the step chosen; only its little picture plays.
            small.show(move, (time % 7000) / 5000.0);
        } else if (inApp) {
            playControls(time);
        } else {
            Timeline now = Timeline.at(move, time);
            picture.show(move, now.progress);
            map.show(move, now.progress);
            for (int i = 0; i < lines.size(); i++) {
                type(lines.get(i), i, now);
            }
        }
        if (pausedAt < 0 || !full) {
            screen.postDelayed(frame, FRAME_MS);
        }
    }

    private void playControls(long millis) {
        double total = 0;
        for (Controls.Action action : actions) {
            total += action.seconds();
        }
        double left = (millis / 1000.0) % total;
        int at = 0;
        while (at < actions.size() - 1 && left >= actions.get(at).seconds()) {
            left -= actions.get(at).seconds();
            at++;
        }
        controls.show(actions.get(at), Math.min(1, left / actions.get(at).seconds()));
        if (at == shownAction) {
            return;
        }
        shownAction = at;
        caption.setText("Step " + (at + 1) + " of " + actions.size() + "\n" + actions.get(at).text);
        for (int i = 0; i < lines.size(); i++) {
            highlight(lines.get(i), (i + 1) + ".  " + actions.get(i).text, i == at, i <= at);
        }
        TextView current = lines.get(at);
        current.post(() -> text.smoothScrollTo(0, Math.max(0, linesBox.getTop() + current.getTop() - dp(120))));
    }

    private void highlight(TextView line, CharSequence words, boolean current, boolean reached) {
        line.setText(words);
        line.setAlpha(reached ? 1f : 0.4f);
        line.setBackgroundResource(current ? R.drawable.bg_card : 0);
        line.setPadding(dp(12), dp(8), dp(12), dp(8));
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
        highlight(line, styled, index == now.step, index <= now.step);
    }

    private void remind() {
        close();
        smallTitle.setText(move.name + (move.monopod ? " \u00b7 monopod required" : ""));
        reminder.setVisibility(View.VISIBLE);
        started = SystemClock.uptimeMillis();
        pausedAt = -1;
        remindStep(0);
        run();
    }

    /** One instruction at a time, each with the button that goes with it. */
    private void remindStep(int step) {
        reminderStep = step % move.steps.length;
        smallCount.setText("Step " + (reminderStep + 1) + " of " + move.steps.length);
        String app = reminderStep == 0 ? "set up as In the app shows, then tap the red button."
                : reminderStep == 3 ? "tap the red button to stop."
                : Controls.keyText(reminderStep == 1 ? move.first : move.second);
        SpannableString words = new SpannableString(move.steps[reminderStep].text + "\nApp: " + app);
        words.setSpan(new ForegroundColorSpan(ACCENT), move.steps[reminderStep].text.length() + 1, words.length(), 0);
        smallStep.setText(words);
    }

    private boolean phone() {
        return activity.getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    private View framed(View view) {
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

    private Button button(String words, int icon, View.OnClickListener onClick) {
        Button button = button(words, onClick);
        Icons.set(button, icon);
        if (words.isEmpty()) {
            button.setContentDescription("Close");
        }
        return button;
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
