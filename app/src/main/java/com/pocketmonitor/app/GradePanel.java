package com.pocketmonitor.app;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.pocketmonitor.app.video.Grade;

import java.util.Locale;

/**
 * Slider panel for grading the clip in the gallery. It stays beside the picture so the result can be watched
 * while the sliders move. Three pages: Basic (light and colour), Colour mixer (hue, saturation and luminance of
 * each colour) and Grading (a tint for shadows, midtones and highlights). Tapping a slider's name resets it.
 */
final class GradePanel {
    interface Listener {
        /** A slider moved or was reset. */
        void gradeChanged();

        /** The "recorded in" choice changed (0 Normal, 1 D-Log2, 2 D-Log). */
        void sourceChanged(int source);

        /** True while "Hold to compare" is pressed: show the clip without the look and grade. */
        void compare(boolean original);

        /** The next tap on the picture should read a colour. */
        void pickColor(PickResult result);

        /** Stop waiting for that tap. */
        void cancelPick();
    }

    interface PickResult {
        /** Red, green, blue of the tapped spot, 0..1. */
        void picked(float[] rgb);
    }

    private interface Get {
        int get();
    }

    private interface Set {
        void set(int value);
    }

    private static final String[] SOURCE_NAMES = {"Normal", "D-Log2", "D-Log"};
    private static final String[] PAGES = {"Basic", "Picker", "Mixer", "Grading"};
    private static final int[][] GROUPS = {
            {Grade.EXPOSURE, Grade.CONTRAST, Grade.HIGHLIGHTS, Grade.SHADOWS, Grade.WHITES, Grade.BLACKS},
            {Grade.TEMPERATURE, Grade.TINT, Grade.SATURATION, Grade.VIBRANCE}};
    private static final String[] GROUP_NAMES = {"Light", "Colour"};
    private static final String[] MIX_NAMES = {"Hue", "Saturation", "Luminance"};

    private final Context context;
    private final com.pocketmonitor.app.video.GradeStack stack;
    private Grade grade;
    private LinearLayout layerBox;
    private final Listener listener;
    private final Button[] sourceTabs = new Button[3];
    private final Button[] pageTabs = new Button[4];
    private boolean armed;
    private boolean photo;
    private boolean closed;
    private int selected = -1;
    private LinearLayout body;
    private TextView hint;
    private ScrollView scroll;
    private String baseNote;
    private int source;
    private int page;
    private int band;

    private GradePanel(Context context, com.pocketmonitor.app.video.GradeStack stack, int source,
            Listener listener) {
        this.context = context;
        this.stack = stack;
        this.grade = stack.active();
        this.source = source;
        this.listener = listener;
    }

    /** {@code baseNote} says what the grade sits on top of, e.g. the chosen look. */
    static void show(Context context, com.pocketmonitor.app.video.GradeStack stack, int source, String baseNote,
            boolean photo, Listener listener) {
        GradePanel panel = new GradePanel(context, stack, source, listener);
        panel.photo = photo;
        panel.baseNote = baseNote;
        panel.open();
    }

    private void open() {
        int pad = dp(10);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.addView(text("Colour grade", 17, true));
        TextView sub = text("Watch the picture while you move the sliders. \u21BA Reset puts a slider back.", 12, false);
        sub.setAlpha(0.7f);
        box.addView(sub);

        TextView recorded = text("RECORDED IN  \u2022  " + (photo ? "NORMAL" : SOURCE_NAMES[source].toUpperCase(
                java.util.Locale.ROOT)) + "  (detected)", 11, true);
        recorded.setAlpha(0.8f);
        recorded.setPadding(dp(4), dp(10), 0, dp(2));
        box.addView(recorded);
        LinearLayout row = new LinearLayout(context);
        for (int i = 0; i < 3; i++) {
            int index = i;
            sourceTabs[i] = tab(SOURCE_NAMES[i], () -> {
                source = index;
                listener.sourceChanged(index);
                showSource();
            });
            row.addView(sourceTabs[i], tabParams());
        }
        hint = text("", 11, false);
        hint.setAlpha(0.6f);
        hint.setPadding(dp(4), dp(4), dp(4), 0);
        box.addView(hint);
        showSource();

        layerBox = new LinearLayout(context);
        layerBox.setOrientation(LinearLayout.VERTICAL);
        box.addView(layerBox);
        showLayers();

        LinearLayout pages = new LinearLayout(context);
        pages.setPadding(0, dp(10), 0, 0);
        for (int i = 0; i < 4; i++) {
            int index = i;
            pageTabs[i] = tab(PAGES[i], () -> {
                page = index;
                showPage();
            });
            pages.addView(pageTabs[i], tabParams());
        }
        box.addView(pages);

        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        box.addView(body);
        showPage();

        LinearLayout buttons = new LinearLayout(context);
        buttons.setPadding(0, dp(12), 0, 0);
        Button reset = new Button(context);
        reset.setAllCaps(false);
        reset.setText("Reset layer");
        reset.setOnClickListener(v -> {
            stack.resetActive();
            changed();
        });
        Button compare = new Button(context);
        compare.setAllCaps(false);
        compare.setText("Hold to compare");
        compare.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                listener.compare(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                listener.compare(false);
            }
            return true;
        });
        buttons.addView(reset, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        buttons.addView(compare, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(buttons);

        scroll = new ScrollView(context);
        scroll.addView(box);
        AlertDialog dialog = CameraControls.present(new AlertDialog.Builder(context)
                .setView(scroll)
                .setPositiveButton("Set grade", null), () -> {
                    closed = true;
                    if (armed) {
                        armed = false;
                        listener.cancelPick();
                    }
                });
        // The picture stays touchable and the panel closes only with Done.
        dialog.setCanceledOnTouchOutside(false);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        }
    }

    /** Something changed through undo, redo or a layer action: redraw the panel and the picture. */
    private void changed() {
        grade = stack.active();
        showLayers();
        showPage();
        listener.gradeChanged();
    }

    private Button small(String text, boolean enabled, Runnable action) {
        Button b = new Button(context);
        b.setAllCaps(false);
        b.setText(text);
        b.setTextSize(12);
        b.setMinHeight(0);
        b.setMinimumHeight(dp(34));
        b.setMinWidth(0);
        b.setPadding(dp(8), 0, dp(8), 0);
        b.setEnabled(enabled);
        b.setAlpha(enabled ? 1f : 0.4f);
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return b;
    }

    /** The layer list: what is applied so far, with undo, redo and per-layer controls. */
    private void showLayers() {
        layerBox.removeAllViews();
        TextView title = text("LAYERS  \u2022  " + stack.appliedLayers() + " applied, " + stack.appliedEdits()
                + " edits", 11, true);
        title.setAlpha(0.8f);
        title.setPadding(dp(4), dp(10), 0, dp(2));
        layerBox.addView(title);
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(context);
        for (int i = 0; i < stack.count(); i++) {
            int index = i;
            com.pocketmonitor.app.video.GradeStack.Layer layer = stack.layer(i);
            int edits = layer.grade.editCount();
            TextView chip = text((layer.on ? "" : "\u25CB ") + "Layer " + (i + 1) + "  \u00B7  "
                    + (edits == 0 ? "empty" : edits + (edits == 1 ? " edit" : " edits")), 12, i == stack.activeIndex());
            chip.setPadding(dp(10), dp(6), dp(10), dp(6));
            chip.setAlpha(layer.on ? 1f : 0.5f);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(14));
            shape.setColor(i == stack.activeIndex() ? 0x55FFFFFF : 0x22FFFFFF);
            chip.setBackground(shape);
            chip.setOnClickListener(v -> {
                stack.select(index);
                changed();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(2), dp(2), dp(4), dp(2));
            chips.addView(chip, lp);
        }
        strip.addView(chips);
        layerBox.addView(strip);
        LinearLayout actions = new LinearLayout(context);
        int a = stack.activeIndex();
        boolean on = stack.layer(a).on;
        actions.addView(small("Undo", stack.canUndo(), () -> {
            stack.undo();
            changed();
        }));
        actions.addView(small("Redo", stack.canRedo(), () -> {
            stack.redo();
            changed();
        }));
        actions.addView(small("+ Layer", true, () -> {
            stack.addLayer();
            changed();
        }));
        actions.addView(small(on ? "Hide" : "Show", true, () -> {
            stack.toggle(a);
            changed();
        }));
        actions.addView(small("Delete", stack.count() > 1 || !stack.active().isNeutral(), () -> {
            stack.deleteLayer(a);
            changed();
        }));
        layerBox.addView(actions);
        TextView tip = text("A new layer is graded on top of the ones below it. Hide or delete a layer to take its "
                + "grade off.", 10, false);
        tip.setAlpha(0.55f);
        tip.setPadding(dp(4), dp(2), dp(4), 0);
        layerBox.addView(tip);
    }

    private void showPage() {
        for (int i = 0; i < 4; i++) {
            style(pageTabs[i], i == page);
        }
        if (armed && page != 1) {
            armed = false;
            listener.cancelPick();
        }
        if (page != 1) {
            pickingStopped = false;
        }
        body.removeAllViews();
        if (page == 0) {
            for (int g = 0; g < GROUPS.length; g++) {
                body.addView(section(GROUP_NAMES[g]));
                for (int slider : GROUPS[g]) {
                    int s = slider;
                    addSlider(Grade.NAMES[s], -100, 100, 0, null, () -> grade.get(s), v -> grade.set(s, v));
                }
            }
        } else if (page == 1) {
            if (!armed && !pickingStopped) {
                armPicking();
            }
            showPicker();
        } else if (page == 2) {
            showMixer();
        } else {
            showGrading();
        }
    }

    /** True once the user pressed Stop picking, so the page does not switch picking back on by itself. */
    private boolean pickingStopped;

    /** Waits for the next tap on the picture, adds that colour, then waits for another. */
    private void armPicking() {
        armed = true;
        listener.pickColor(rgb -> {
            if (closed || !armed) {
                return;
            }
            stack.checkpoint();
            selected = grade.addPick(rgb);
            armed = false;
            armPicking();
            showPage();
            listener.gradeChanged();
        });
    }

    private void showPicker() {
        body.addView(section("Pick a colour"));
        Button pick = new Button(context);
        pick.setAllCaps(false);
        pick.setText(armed ? "Tap any colour in the picture   (Stop picking)" : "Pick a colour from the picture");
        pick.setOnClickListener(v -> {
            if (armed) {
                armed = false;
                pickingStopped = true;
                listener.cancelPick();
            } else {
                pickingStopped = false;
                armPicking();
            }
            showPage();
        });
        body.addView(pick);
        if (grade.pickCount() == 0) {
            TextView note = text("Tap any colour in the picture. It appears here and you can change it with the sliders "
                    + "while watching the picture. Tap other colours to edit them too; each keeps its own edits.", 11, false);
            note.setAlpha(0.6f);
            note.setPadding(dp(4), dp(8), dp(4), 0);
            body.addView(note);
            return;
        }
        if (selected < 0 || selected >= grade.pickCount()) {
            selected = grade.pickCount() - 1;
        }
        body.addView(section("Picked colours"));
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(context);
        for (int i = 0; i < grade.pickCount(); i++) {
            int index = i;
            TextView dot = new TextView(context);
            dot.setGravity(Gravity.CENTER);
            dot.setText(String.valueOf(i + 1));
            dot.setTextSize(11);
            dot.setTextColor(0xFFFFFFFF);
            dot.setShadowLayer(3f, 0f, 0f, 0xFF000000);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(grade.pickColor(i));
            shape.setStroke(dp(i == selected ? 3 : 1), i == selected ? 0xFFFFFFFF : 0x66FFFFFF);
            dot.setBackground(shape);
            dot.setOnClickListener(v -> {
                selected = index;
                showPage();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(34), dp(34));
            lp.setMargins(dp(3), dp(4), dp(3), dp(4));
            chips.addView(dot, lp);
        }
        strip.addView(chips);
        body.addView(strip);
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(6), 0, 0);
        TextView name = text("Colour " + (selected + 1), 13, true);
        head.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button resetPick = new Button(context);
        resetPick.setAllCaps(false);
        resetPick.setText("Reset");
        resetPick.setTextSize(12);
        resetPick.setMinHeight(0);
        resetPick.setMinimumHeight(dp(32));
        resetPick.setOnClickListener(v -> {
            stack.checkpoint();
            for (int ch = 0; ch < 6; ch++) {
                grade.setPick(selected, ch, ch == Grade.P_RANGE ? 40 : 0);
            }
            showPage();
            listener.gradeChanged();
        });
        head.addView(resetPick);
        Button remove = new Button(context);
        remove.setAllCaps(false);
        remove.setText("Remove");
        remove.setTextSize(12);
        remove.setMinHeight(0);
        remove.setMinimumHeight(dp(32));
        remove.setOnClickListener(v -> {
            stack.checkpoint();
            grade.removePick(selected);
            selected = -1;
            showPage();
            listener.gradeChanged();
        });
        head.addView(remove);
        body.addView(head);
        int picked = selected;
        for (int channel = 0; channel < 6; channel++) {
            int c = channel;
            if (c == Grade.P_RANGE) {
                body.addView(section("How much of the picture it covers"));
            }
            addSlider(Grade.PICK_NAMES[c], c == Grade.P_RANGE ? 0 : -100, 100,
                    c == Grade.P_RANGE ? Grade.DEFAULT_RANGE : 0, null,
                    () -> grade.getPick(picked, c), v -> grade.setPick(picked, c, v));
        }
        TextView note = text("Range: low touches only colours very close to the one you picked, high also "
                + "takes in similar colours.", 11, false);
        note.setAlpha(0.6f);
        note.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(note);
    }

    private void showMixer() {
        body.addView(section("Colour"));
        LinearLayout chips = new LinearLayout(context);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < Grade.BANDS; i++) {
            int index = i;
            TextView dot = new TextView(context);
            dot.setGravity(Gravity.CENTER);
            dot.setText(i == band ? "\u2713" : "");
            dot.setTextColor(0xFF000000);
            dot.setTextSize(13);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(Grade.bandSwatch(i));
            shape.setStroke(dp(i == band ? 3 : 1), i == band ? 0xFFFFFFFF : 0x66FFFFFF);
            dot.setBackground(shape);
            dot.setOnClickListener(v -> {
                band = index;
                showPage();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(30), 1f);
            lp.setMargins(dp(2), dp(4), dp(2), dp(4));
            chips.addView(dot, lp);
        }
        body.addView(chips);
        TextView name = text(Grade.BAND_NAMES[band], 13, true);
        name.setPadding(dp(4), dp(4), 0, 0);
        body.addView(name);
        for (int channel = 0; channel < 3; channel++) {
            int c = channel;
            int b = band;
            addSlider(MIX_NAMES[c], -100, 100, 0, null, () -> grade.getMix(b, c), v -> grade.setMix(b, c, v));
        }
        TextView note = text("Moves only the colours near " + Grade.BAND_NAMES[band].toLowerCase(Locale.ROOT)
                + ". Greys and other colours stay as they are.", 11, false);
        note.setAlpha(0.6f);
        note.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(note);
    }

    private void showGrading() {
        for (int r = 0; r < 3; r++) {
            int range = r;
            body.addView(section(Grade.RANGE_NAMES[r]));
            addSlider("Hue", 0, 360, 0, () -> Grade.swatch(grade.getTintHue(range)),
                    () -> grade.getTintHue(range), v -> grade.setTintHue(range, v));
            addSlider("Strength", 0, 100, 0, null, () -> grade.getTintSat(range), v -> grade.setTintSat(range, v));
        }
        body.addView(section("Balance"));
        addSlider("Shadows \u2194 Highlights", -100, 100, 0, null, grade::getBalance, grade::setBalance);
        TextView note = text("Adds a colour tint to the dark, middle and bright parts of the picture. "
                + "Hue picks the colour, Strength how much.", 11, false);
        note.setAlpha(0.6f);
        note.setPadding(dp(4), dp(8), dp(4), 0);
        body.addView(note);
    }

    /** One labelled slider. {@code swatch}, when given, shows the colour of the current value beside the name. */
    private void addSlider(String name, int min, int max, int zero, Get swatch, Get get, Set set) {
        LinearLayout head = new LinearLayout(context);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(8), 0, 0);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("", 13, false);
        head.addView(label);
        View dot = null;
        if (swatch != null) {
            dot = new View(context);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(16), dp(16));
            lp.setMargins(dp(8), 0, 0, 0);
            head.addView(dot, lp);
        }
        View colour = dot;
        TextView resetChip = text("\u21BA Reset", 11, false);
        resetChip.setPadding(dp(10), dp(4), dp(10), dp(4));
        GradientDrawable chipShape = new GradientDrawable();
        chipShape.setCornerRadius(dp(12));
        chipShape.setColor(0x33FFFFFF);
        resetChip.setBackground(chipShape);
        View spacer = new View(context);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        head.addView(resetChip);
        Runnable show = () -> {
            resetChip.setAlpha(get.get() != zero ? 1f : 0.3f);
            int v = get.get();
            label.setText(name + "   " + (min < 0 && v > 0 ? "+" : "") + v);
            label.setTypeface(null, v != zero ? Typeface.BOLD : Typeface.NORMAL);
            if (colour != null) {
                GradientDrawable shape = new GradientDrawable();
                shape.setShape(GradientDrawable.OVAL);
                shape.setColor(swatch.get());
                shape.setStroke(dp(1), 0x88FFFFFF);
                colour.setBackground(shape);
            }
        };
        body.addView(head);
        SeekBar bar = new SeekBar(context);
        bar.setMax(max - min);
        bar.setProgress(get.get() - min);
        View.OnClickListener resetThis = v -> {
            if (get.get() == zero) {
                return;
            }
            stack.checkpoint();
            set.set(zero);
            bar.setProgress(zero - min);
            show.run();
            showLayers();
            listener.gradeChanged();
        };
        resetChip.setOnClickListener(resetThis);
        label.setOnClickListener(resetThis);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int progress, boolean fromUser) {
                if (!fromUser) {
                    return;
                }
                int amount = progress + min;
                // A small dead zone makes it easy to land exactly on zero.
                if (max - min <= 200 && Math.abs(amount - zero) <= 2) {
                    amount = zero;
                    b.setProgress(zero - min);
                }
                set.set(amount);
                show.run();
                listener.gradeChanged();
            }

            @Override public void onStartTrackingTouch(SeekBar b) {
                stack.checkpoint();
            }

            @Override public void onStopTrackingTouch(SeekBar b) {
                showLayers();
            }
        });
        body.addView(bar);
        show.run();
    }

    private void showSource() {
        String note = baseNote != null ? baseNote
                : source == 1 ? "DJI's official D-Log2 to Rec.709 conversion is applied first, then your grade."
                : source == 2 ? "A basic D-Log to Rec.709 conversion is applied first, then your grade."
                : "Graded as it is.";
        hint.setText(note);
        hint.setVisibility(photo || (baseNote == null && source == 0) ? View.GONE : View.VISIBLE);
    }

    private Button tab(String label, Runnable click) {
        Button b = new Button(context);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextSize(13);
        b.setMinHeight(0);
        b.setMinimumHeight(dp(36));
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private LinearLayout.LayoutParams tabParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        return lp;
    }

    private static void style(Button b, boolean on) {
        b.setAlpha(on ? 1f : 0.55f);
        b.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
    }

    private TextView section(String label) {
        TextView t = text(label.toUpperCase(Locale.ROOT), 11, true);
        t.setAlpha(0.6f);
        t.setPadding(dp(4), dp(12), 0, 0);
        return t;
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(0xFFFFFFFF);
        if (bold) {
            t.setTypeface(null, Typeface.BOLD);
        }
        return t;
    }

    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density);
    }
}
