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
    /** How far into the tutorial the animation is, and when that was last moved on. */
    private double position;
    private long ticked;
    private boolean paused;
    /** True to play at half speed, for following along. */
    private boolean slow;
    private final Button pace;

    private final android.content.SharedPreferences saved;
    /** Names of the moves the operator has marked as learnt. */
    private final java.util.Set<String> learnt;
    private final Voice voice;
    private final Button aloud;
    private boolean speaking;
    /** The step already read out, so it is read once. */
    private String said = "";
    private final TextView heading;
    private final Button mark;
    private final PracticeView practice;
    private final Button practiceTab;
    private final List<TextView> groups = new ArrayList<>();
    private final Button[] filters = new Button[FILTERS.length];
    private int filter;
    private static final String[] FILTERS = {"All", "Easy", "Harder", "Hand-held", "To learn"};
    /** True while the shot fills the space of the map and the words. */
    private boolean large;
    private final List<View> besideShot = new ArrayList<>();
    private float pressedAt;
    private boolean scrubbing;
    private int reminderStep;

    private final Runnable frame = this::tick;

    /**
     * @param root the whole window, so the tutorials open with or without a camera
     * @param below the view of {@code root} the tutorials sit under
     * @param live the live view, which holds the reminder
     */
    /** Gives practice the Gimbal panel's {joystick top speed, follow mode or -1, speed or -1}. */
    public void gimbalSettings(java.util.function.Supplier<int[]> settings) {
        practice.gimbalPanel = settings;
    }

    public MoveGuide(Activity activity, ViewGroup root, View below, FrameLayout live) {
        this.activity = activity;
        this.live = live;
        saved = activity.getSharedPreferences("moves", android.content.Context.MODE_PRIVATE);
        learnt = new java.util.HashSet<>(saved.getStringSet("learnt", java.util.Collections.emptySet()));
        speaking = saved.getBoolean("voice", false);
        voice = new Voice(activity, () -> {
            speaking = false;
            showVoice();
            android.widget.Toast.makeText(activity, "This device has no voice installed to read with.",
                    android.widget.Toast.LENGTH_LONG).show();
        });
        for (Move choice : Moves.ALL) {
            if (choice.name.equals(saved.getString("last", ""))) {
                move = choice;
            }
        }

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
        heading = label("", phone() ? 15 : 19, 0xFFFFFFFF);
        heading.setMaxLines(2); // wraps on a near-square screen, where the filters take most of the row
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        for (int i = 0; i < FILTERS.length; i++) {
            int index = i;
            filters[i] = button(FILTERS[i], v -> filter(index));
            filters[i].setTextSize(13);
            filters[i].setPadding(dp(11), 0, dp(11), 0);
            header.addView(filters[i], margins(new LinearLayout.LayoutParams(-2, dp(phone() ? 32 : 40)), 0, 0, 5, 0));
        }
        aloud = button("Read aloud", R.drawable.ic_audio, v -> {
            speaking = !speaking;
            saved.edit().putBoolean("voice", speaking).apply();
            said = "";
            if (!speaking) {
                voice.stop();
            } else if (paused) {
                togglePause();
            } else {
                run();
            }
            showVoice();
        });
        aloud.setTextSize(13);
        header.addView(aloud, margins(new LinearLayout.LayoutParams(-2, dp(phone() ? 32 : 40)), 7, 0, 7, 0));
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
                groups.add(group);
            }
            Button item = button("", v -> choose(choice));
            item.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            item.setMaxLines(2); // a long name wraps and the button grows, rather than being cut
            items[i] = item;
            item.setMinimumHeight(dp(phone() ? 34 : 40));
            list.addView(item, margins(new LinearLayout.LayoutParams(-1, -2), 0, 0, 0, phone() ? 3 : 6));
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
            fit(tab);
            tabs.addView(tab, new LinearLayout.LayoutParams(0, dp(phone() ? 30 : 38), 1));
        }
        practiceTab = button("Practice", R.drawable.ic_gimbal, v -> practise());
        // Solid and bright: it opens a screen of its own, unlike the two views beside it.
        practiceTab.setBackgroundResource(R.drawable.bg_go);
        practiceTab.setTextColor(0xFF14151A);
        fit(practiceTab);
        tabs.addView(practiceTab, new LinearLayout.LayoutParams(0, dp(phone() ? 30 : 38), 1));
        middle.addView(tabs, new LinearLayout.LayoutParams(-1, -2));

        shotViews = box(LinearLayout.VERTICAL);
        middle.addView(shotViews, margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 8, 0, 0));
        shotViews.addView(label("What your camera sees  \u00b7  drag to move through it, tap to enlarge", 12, 0xB3FFFFFF));
        picture = new MoveView(activity, false);
        shotViews.addView(framed(picture), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 8));
        TextView where = label("Where you move", 12, 0xB3FFFFFF);
        shotViews.addView(where);
        map = new MoveView(activity, true);
        shotViews.addView(framed(map), margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, 4, 0, 0));
        besideShot.add(where);
        besideShot.add(map);
        picture.setOnTouchListener(this::scrub);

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
        besideShot.add(right);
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
        int high = phone() ? 36 : 46;
        Button back = button("\u2039", v -> step(-1));
        back.setContentDescription("Previous step");
        back.setTextSize(22);
        // On a near-square screen (an unfolded phone) the words column is narrow: smaller arrows leave Pause its room.
        boolean tight = !phone() && activity.getResources().getConfiguration().screenWidthDp < 900;
        int arrow = phone() ? 44 : tight ? 38 : 52;
        buttons.addView(back, new LinearLayout.LayoutParams(dp(arrow), dp(high)));
        pause = button("Pause", R.drawable.ic_pause, v -> togglePause());
        pause.setPadding(dp(4), 0, dp(4), 0); // narrow phones: "Pause" must not be cut
        fit(pause);
        buttons.addView(pause, margins(new LinearLayout.LayoutParams(0, dp(high), 1), 6, 0, 6, 0));
        Button next = button("\u203a", v -> step(1));
        next.setContentDescription("Next step");
        next.setTextSize(22);
        buttons.addView(next, new LinearLayout.LayoutParams(dp(arrow), dp(high)));
        pace = button("\u00bd speed", v -> {
            slow = !slow;
            v.setActivated(slow);
        });
        pace.setBackgroundResource(R.drawable.bg_segment);
        if (tight) {
            pace.setPadding(dp(8), 0, dp(8), 0);
            pace.setMinWidth(0);
            pace.setMinimumWidth(0);
        }
        buttons.addView(pace, margins(new LinearLayout.LayoutParams(-2, dp(high)), 6, 0, 0, 0));
        right.addView(buttons, margins(new LinearLayout.LayoutParams(-1, -2), 0, 10, 0, 0));
        LinearLayout more = box(LinearLayout.HORIZONTAL);
        mark = button("", v -> toggleLearnt());
        more.addView(mark, new LinearLayout.LayoutParams(0, dp(high), 1));
        film = button("Use while filming", R.drawable.ic_video, v -> remind());
        more.addView(film, margins(new LinearLayout.LayoutParams(0, dp(high), 1.3f), 6, 0, 0, 0));
        right.addView(more, margins(new LinearLayout.LayoutParams(-1, -2), 0, 6, 0, 0));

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
        practice = new PracticeView(activity, this::practised, step -> {
            if (speaking) {
                voice.say(step);
            }
        }, this::resume);
        screen.addView(practice, new FrameLayout.LayoutParams(-1, -1));
        Screen.runToEdge(screen, column, names);
        int index = root.indexOfChild(below);
        root.addView(screen, index < 0 ? root.getChildCount() : index, new FrameLayout.LayoutParams(-1, -1));
        showVoice();
        showLearnt();
        filter(0);
    }

    /** Opens the pretend camera for the move shown; the tutorial waits behind it. */
    private void practise() {
        screen.removeCallbacks(frame);
        voice.stop();
        practice.open(move);
    }

    private void resume() {
        voice.stop();
        said = "";
        showLearnt();
        ticked = SystemClock.uptimeMillis();
        run();
    }

    /** Keeps the best score of each move; a three star take counts the move as learnt. */
    private void practised(Move done, Practice.Result result) {
        if (result.score > saved.getInt("best:" + done.name, -1)) {
            saved.edit().putInt("best:" + done.name, result.score).apply();
        }
        if (result.stars == 3 && learnt.add(done.name)) {
            saved.edit().putStringSet("learnt", new java.util.HashSet<>(learnt)).apply();
            showLearnt();
            filter(filter);
        }
    }

    /** Back one screen: from practice to the tutorial, from the tutorial to the app. */
    public void back() {
        if (practice.isOpen()) {
            practice.close();
        } else {
            close();
        }
    }

    private void showVoice() {
        aloud.setActivated(speaking);
    }

    /** The ticks in the list, the count above it and the button for the move shown. */
    private void showLearnt() {
        for (int i = 0; i < items.length; i++) {
            String name = Moves.ALL[i].name;
            items[i].setText((learnt.contains(name) ? "\u2713 " : "") + (i + 1) + "  " + name);
        }
        Icons.set(heading, R.drawable.ic_moves, "Special moves \u00b7 " + learnt.size() + " of " + Moves.ALL.length
                + " learnt");
        int best = saved.getInt("best:" + move.name, -1);
        Icons.set(practiceTab, R.drawable.ic_gimbal, best < 0 ? "Practise it" : "Practise \u00b7 " + best);
        boolean known = learnt.contains(move.name);
        mark.setText(known ? "\u2713 Learnt" : "Mark learnt");
        mark.setActivated(known);
    }

    private void toggleLearnt() {
        if (!learnt.remove(move.name)) {
            learnt.add(move.name);
        }
        saved.edit().putStringSet("learnt", new java.util.HashSet<>(learnt)).apply();
        showLearnt();
        filter(filter);
    }

    /** Lists only the moves of one sort, with the headings that still have something under them. */
    private void filter(int wanted) {
        filter = wanted;
        for (int i = 0; i < filters.length; i++) {
            filters[i].setActivated(i == wanted);
        }
        boolean any = false;
        int group = groups.size() - 1;
        for (int i = items.length - 1; i >= 0; i--) {
            Move choice = Moves.ALL[i];
            boolean shown = wanted == 0 || wanted == 1 && choice.level.equals("Easy")
                    || wanted == 2 && !choice.level.equals("Easy") || wanted == 3 && !choice.monopod
                    || wanted == 4 && !learnt.contains(choice.name);
            items[i].setVisibility(shown ? View.VISIBLE : View.GONE);
            any |= shown;
            if (i == 0 || !Moves.ALL[i - 1].category.equals(choice.category)) {
                groups.get(group--).setVisibility(any ? View.VISIBLE : View.GONE);
                any = false;
            }
        }
    }

    /** A drag across the shot moves through it by hand; a tap gives it more of the screen. */
    private boolean scrub(View view, android.view.MotionEvent event) {
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN:
                pressedAt = event.getX();
                scrubbing = false;
                break;
            case android.view.MotionEvent.ACTION_MOVE:
                scrubbing |= Math.abs(event.getX() - pressedAt) > dp(8);
                if (scrubbing) {
                    if (!paused) {
                        togglePause();
                    }
                    position = Timeline.timeAt(move, event.getX() / Math.max(1, view.getWidth()));
                    run();
                }
                break;
            case android.view.MotionEvent.ACTION_UP:
                if (!scrubbing) {
                    enlarge(!large);
                }
                break;
            default:
                break;
        }
        return true;
    }

    private void enlarge(boolean wanted) {
        large = wanted;
        for (View view : besideShot) {
            view.setVisibility(large ? View.GONE : View.VISIBLE);
        }
    }

    /** Stops reading aloud, for when the app leaves the screen. */
    public void hush() {
        practice.pause();
        voice.stop();
    }

    public void release() {
        voice.release();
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
        practice.close();
        screen.removeCallbacks(frame);
        voice.stop();
    }

    public void closeReminder() {
        reminder.setVisibility(View.GONE);
        screen.removeCallbacks(frame);
        voice.stop();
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
        saved.edit().putString("last", next.name).apply();
        showLearnt();
        show(inApp);
    }

    /** Shows either the shot and where to walk, or the app's buttons, from the beginning. */
    private void show(boolean app) {
        inApp = app;
        said = "";
        enlarge(false);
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
        position = from;
        ticked = SystemClock.uptimeMillis();
        paused = false;
        Icons.set(pause, R.drawable.ic_pause, "Pause");
        run();
    }

    /** To the start of the step before or after the one playing, going round at the ends. */
    private void step(int by) {
        int count = lines.size();
        int now = inApp ? Math.max(0, shownAction) : Timeline.at(move, (long) position).step;
        jump((now + by + count) % count);
    }

    private void togglePause() {
        paused = !paused;
        voice.stop();
        said = "";
        Icons.set(pause, paused ? R.drawable.ic_play : R.drawable.ic_pause, paused ? "Play" : "Pause");
        ticked = SystemClock.uptimeMillis();
        if (!paused) {
            run();
        }
    }

    private void run() {
        screen.removeCallbacks(frame);
        tick();
    }

    private void tick() {
        boolean full = isOpen();
        if (practice.isOpen() || !full && reminder.getVisibility() != View.VISIBLE) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (!paused || !full) {
            double next = position + (now - ticked) * (slow && full ? 0.5 : 1);
            // A step being read aloud waits for the voice to finish before the next one.
            if (!full || !speaking || !voice.busy() || stepAt((long) next) == stepAt((long) position)) {
                position = next;
            }
        }
        ticked = now;
        long time = (long) position;
        if (!full) {
            // The reminder keeps to the step chosen; only its little picture plays.
            small.show(move, (time % 7000) / 5000.0);
        } else if (inApp) {
            playControls(time);
        } else {
            Timeline at = Timeline.at(move, time);
            picture.show(move, at.progress);
            map.show(move, at.progress);
            for (int i = 0; i < lines.size(); i++) {
                type(lines.get(i), i, at);
            }
        }
        if (full && speaking && !paused) {
            int step = stepAt(time);
            String key = move.name + inApp + step;
            if (!key.equals(said)) {
                said = key;
                voice.say(inApp ? actions.get(step).text : move.steps[step].text);
            }
        }
        if (!paused || !full) {
            screen.postDelayed(frame, FRAME_MS);
        }
    }

    /** Which step plays {@code millis} into the tutorial, in the view that is showing. */
    private int stepAt(long millis) {
        if (!inApp) {
            return Timeline.at(move, millis).step;
        }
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
        return at;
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
        position = 0;
        ticked = SystemClock.uptimeMillis();
        paused = false;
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
        if (speaking) {
            voice.say(move.steps[reminderStep].text);
        }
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

    /** One line whatever the screen: the words shrink to the room there is. */
    private static void fit(Button button) {
        button.setMaxLines(1);
        button.setPadding(button.getPaddingLeft() / 4, 0, button.getPaddingRight() / 4, 0);
        button.setAutoSizeTextTypeUniformWithConfiguration(8, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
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
