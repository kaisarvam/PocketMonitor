package com.pocketmonitor.app;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.pocketmonitor.app.video.Grade;
import com.pocketmonitor.app.video.PhotoFix;

import java.util.ArrayList;
import java.util.List;

/**
 * The photo editor: a bar of tools under the picture, each with its own settings above it, and undo and
 * redo over everything. Nothing is written to the file; the changes are kept beside it until a copy is saved.
 */
final class PhotoEditor {
    interface Host {
        Grade grade();

        PhotoFix fix();

        /** Everything changed so far, as text. */
        String snapshot();

        void restore(String snapshot);

        /** Store and redraw; {@code shape} when the picture was turned or cropped. */
        void changed(boolean shape);

        void compare(boolean original);

        void looks();

        void colourLab(View anchor);

        void more(View anchor);

        void saveCopy();

        /** Where a touch on the picture falls, as fractions of the unturned photo; null when beside it. */
        float[] spot(float x, float y);

        /** The bar appeared with this height, or went away with 0. */
        void height(int pixels);
    }

    private static final String[] TOOLS = {"Tune", "White balance", "Curves", "Crop", "Rotate", "Perspective",
            "Detail", "Vignette", "Heal", "Brush", "Portrait", "Looks", "Colour lab", "More"};
    private static final int[] TOOL_ICONS = {R.drawable.ic_tune, R.drawable.ic_wb, R.drawable.ic_curves,
        R.drawable.ic_crop, R.drawable.ic_rotate, R.drawable.ic_perspective, R.drawable.ic_triangle,
        R.drawable.ic_vignette, R.drawable.ic_heal, R.drawable.ic_brush, R.drawable.ic_person,
        R.drawable.ic_lut, R.drawable.ic_color, R.drawable.ic_more};
    private static final int CURVES = 2;
    private static final int CROP = 3;
    private static final int ROTATE = 4;
    private static final int PERSPECTIVE = 5;
    private static final int DETAIL = 6;
    private static final int HEAL = 8;
    private static final int BRUSH = 9;
    private static final int PORTRAIT = 10;
    private static final int LOOKS = 11;
    private static final int COLOUR_LAB = 12;
    private static final int MORE = 13;
    private static final String[] CHANNELS = {"All", "Red", "Green", "Blue"};
    private static final int[] CHANNEL_COLOURS = {0xFFFFFFFF, 0xFFFF6B6B, 0xFF6BE38A, 0xFF6BA8FF};
    private static final String[] BRUSH_SETTINGS = {"Size", "Feather", "Strength"};
    private static final int[][] SLIDERS = {
            {Grade.EXPOSURE, Grade.CONTRAST, Grade.HIGHLIGHTS, Grade.SHADOWS, Grade.WHITES, Grade.BLACKS},
            {Grade.TEMPERATURE, Grade.TINT, Grade.SATURATION, Grade.VIBRANCE}};

    private final Context context;
    private final FrameLayout screen;
    private final Host host;
    private final float density;
    private final List<String> done = new ArrayList<>();
    private final List<String> undone = new ArrayList<>();
    private LinearLayout panel;
    private LinearLayout settings;
    private LinearLayout tools;
    private Button undo;
    private Button redo;
    private String opened;
    private int tool;
    private final int[] picked = new int[TOOLS.length];
    private final int[] brush = {80, 60, 70};
    private int setting;
    private boolean erasing;
    private PaintView paper;

    PhotoEditor(Context context, FrameLayout screen, Host host) {
        this.context = context;
        this.screen = screen;
        this.host = host;
        density = context.getResources().getDisplayMetrics().density;
    }

    boolean isOpen() {
        return panel != null;
    }

    void open() {
        if (isOpen()) {
            return;
        }
        opened = host.snapshot();
        done.clear();
        undone.clear();
        done.add(opened);
        tool = 0;

        panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(0xFF101014);
        panel.setClickable(true);
        panel.setPadding(dp(12), dp(4), dp(12), dp(4));

        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Button discard = chip("Discard", () -> {
            host.restore(opened);
            close();
        });
        Icons.set(discard, R.drawable.ic_close);
        top.addView(discard);
        undo = chip("Undo", this::undo);
        redo = chip("Redo", this::redo);
        Icons.set(undo, R.drawable.ic_undo);
        Icons.set(redo, R.drawable.ic_redo);
        top.addView(undo);
        top.addView(redo);
        top.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        Button compare = chip("Hold to compare", null);
        compare.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                host.compare(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                host.compare(false);
            }
            return true;
        });
        Icons.set(compare, R.drawable.ic_compare);
        top.addView(compare);
        Button copy = chip("Save copy", host::saveCopy);
        Icons.set(copy, R.drawable.ic_save);
        top.addView(copy);
        Button finish = chip("Done", this::close);
        finish.setBackgroundResource(R.drawable.bg_primary);
        finish.setTextColor(context.getColor(R.color.on_accent));
        Icons.set(finish, R.drawable.ic_check);
        top.addView(finish);
        panel.addView(top);

        settings = new LinearLayout(context);
        settings.setOrientation(LinearLayout.VERTICAL);
        panel.addView(settings, new LinearLayout.LayoutParams(-1, dp(phone() ? 76 : 92)));

        tools = new LinearLayout(context);
        HorizontalScrollView strip = new HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setFillViewport(true);
        tools.setGravity(Gravity.CENTER_HORIZONTAL);
        strip.addView(tools);
        panel.addView(strip);

        screen.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        panel.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) {
                v.post(() -> {
                    if (panel == v) {
                        host.height(v.getHeight());
                        paintOn(paper != null, v.getHeight());
                    }
                });
            }
        });
        fill();
    }

    void close() {
        if (!isOpen()) {
            return;
        }
        screen.removeView(panel);
        paintOn(false, 0);
        panel = null;
        host.compare(false);
        host.height(0);
    }

    /** A change made outside the bar, by a look or the colour lab, joins the history. */
    private void record() {
        String now = host.snapshot();
        if (!now.equals(done.get(done.size() - 1))) {
            done.add(now);
            undone.clear();
        }
    }

    private void apply(boolean shape) {
        host.changed(shape);
        record();
        fill();
    }

    private void undo() {
        record();
        if (done.size() > 1) {
            undone.add(done.remove(done.size() - 1));
            host.restore(done.get(done.size() - 1));
            fill();
        }
    }

    private void redo() {
        if (!undone.isEmpty()) {
            done.add(undone.remove(undone.size() - 1));
            host.restore(done.get(done.size() - 1));
            fill();
        }
    }

    private void fill() {
        boolean canUndo = done.size() > 1 || !host.snapshot().equals(done.get(0));
        dim(undo, canUndo);
        dim(redo, !undone.isEmpty());
        tools.removeAllViews();
        for (int i = 0; i < TOOLS.length; i++) {
            int which = i;
            Button button = chip(TOOLS[i], null);
            button.setBackgroundResource(R.drawable.bg_segment); // tabs, unlike the choices above them
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, TOOL_ICONS[i], 0, 0);
            button.setCompoundDrawableTintList(button.getTextColors());
            button.setCompoundDrawablePadding(dp(2));
            button.setMinWidth(dp(56));
            button.setMinimumWidth(dp(56));
            button.setPadding(dp(9), dp(phone() ? 3 : 6), dp(9), dp(phone() ? 2 : 4));
            button.getLayoutParams().height = dp(phone() ? 46 : 56);
            button.setActivated(i == tool);
            button.setOnClickListener(v -> {
                if (which == LOOKS) {
                    host.looks();
                } else if (which == COLOUR_LAB) {
                    host.colourLab(v);
                } else if (which == MORE) {
                    host.more(v);
                } else {
                    tool = which;
                    record();
                    fill();
                }
            });
            tools.addView(button);
        }
        settings.removeAllViews();
        PhotoFix fix = host.fix();
        // The curve graph needs more height than a slider.
        android.view.ViewGroup.LayoutParams room = settings.getLayoutParams();
        int height = dp(tool == CURVES ? 188 : phone() ? 76 : 92);
        if (room.height != height) {
            room.height = height;
            settings.setLayoutParams(room);
        }
        boolean painting = tool == HEAL || tool == BRUSH || tool == PORTRAIT;
        paintOn(painting, panel.getHeight());
        if (painting) {
            brushSettings();
            return;
        }
        if (tool <= 1) {
            int[] sliders = SLIDERS[tool];
            String[] names = new String[sliders.length];
            for (int i = 0; i < sliders.length; i++) {
                int amount = host.grade().get(sliders[i]);
                String name = sliders[i] == Grade.TEMPERATURE ? "Warmth" : Grade.NAMES[sliders[i]];
                names[i] = amount == 0 ? name : name + " " + (amount > 0 ? "+" : "") + amount;
            }
            choices(names, picked[tool], i -> {
                picked[tool] = i;
                fill();
            });
            int slider = sliders[picked[tool]];
            slider(-100, 100, host.grade().get(slider), v -> host.grade().set(slider, v), false);
        } else if (tool == CURVES) {
            curveSettings();
        } else if (tool == PERSPECTIVE) {
            choices(new String[] {"Vertical " + fix.keyVertical, "Horizontal " + fix.keyHorizontal}, picked[tool],
                    i -> {
                        picked[tool] = i;
                        fill();
                    });
            boolean vertical = picked[tool] == 0;
            slider(-30, 30, vertical ? fix.keyVertical : fix.keyHorizontal, v -> {
                if (vertical) {
                    host.fix().keyVertical = v;
                } else {
                    host.fix().keyHorizontal = v;
                }
            }, true);
        } else if (tool == CROP) {
            choices(PhotoFix.SHAPE_NAMES, fix.shape, i -> {
                host.fix().shape = i;
                apply(true);
            });
        } else if (tool == ROTATE) {
            choices(new String[] {"⟲ Left", "⟳ Right", fix.flip ? "⇋ Flipped" : "⇋ Flip"}, -1, i -> {
                PhotoFix now = host.fix();
                if (i == 2) {
                    now.flip = !now.flip;
                } else {
                    now.turns = (now.turns + (i == 0 ? 3 : 1)) % 4;
                }
                apply(true);
            });
            slider(-15, 15, fix.tilt, v -> host.fix().tilt = v, true);
        } else if (tool == DETAIL) {
            choices(new String[] {"Sharpen " + fix.sharpen, "Noise reduction " + fix.smooth}, picked[tool], i -> {
                picked[tool] = i;
                fill();
            });
            boolean sharpen = picked[tool] == 0;
            slider(0, 100, sharpen ? fix.sharpen : fix.smooth, v -> {
                if (sharpen) {
                    host.fix().sharpen = v;
                } else {
                    host.fix().smooth = v;
                }
            }, false);
        } else {
            choices(new String[] {"Darker or lighter corners  " + fix.vignette}, -1, i -> {});
            slider(-100, 100, fix.vignette, v -> host.fix().vignette = v, false);
        }
    }

    /** Which curve, the graph to drag, and a reset. */
    private void curveSettings() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        int channel = picked[CURVES];
        for (int i = 0; i < CHANNELS.length; i++) {
            int which = i;
            Button button = chip(CHANNELS[i], () -> {
                picked[CURVES] = which;
                fill();
            });
            button.setActivated(i == channel);
            row.addView(button);
        }
        row.addView(new CurveView(context, channel), new LinearLayout.LayoutParams(dp(360), dp(184)));
        row.addView(chip("Reset curve", () -> {
            java.util.Arrays.fill(host.fix().curves[channel], 0);
            apply(false);
        }));
        settings.addView(row, new LinearLayout.LayoutParams(-1, -1));
    }

    /** Five points that move up and down; the photo follows when the finger lifts. */
    private final class CurveView extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int channel;
        private int held = -1;

        CurveView(Context context, int channel) {
            super(context);
            this.channel = channel;
        }

        private float x(float level) {
            return dp(12) + level / 255f * (getWidth() - dp(24));
        }

        private float y(float level) {
            return getHeight() - dp(12) - level / 255f * (getHeight() - dp(24));
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            paint.setStyle(android.graphics.Paint.Style.FILL);
            paint.setColor(0xFF000000);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), dp(8), dp(8), paint);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1));
            paint.setColor(0x40FFFFFF);
            for (int i = 0; i < 5; i++) {
                canvas.drawLine(x(i * 63.75f), y(0), x(i * 63.75f), y(255), paint);
                canvas.drawLine(x(0), y(i * 63.75f), x(255), y(i * 63.75f), paint);
            }
            int[] points = host.fix().curves[channel];
            int[] table = PhotoFix.curveTable(points);
            android.graphics.Path line = new android.graphics.Path();
            line.moveTo(x(0), y(table[0]));
            for (int v = 3; v < 256; v += 3) {
                line.lineTo(x(v), y(table[v]));
            }
            paint.setStrokeWidth(dp(2));
            paint.setColor(CHANNEL_COLOURS[channel]);
            canvas.drawPath(line, paint);
            paint.setStyle(android.graphics.Paint.Style.FILL);
            for (int i = 0; i < 5; i++) {
                int level = table[Math.min(255, Math.round(i * 63.75f))];
                canvas.drawCircle(x(i * 63.75f), y(level), dp(i == held ? 9 : 6), paint);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float across = (event.getX() - dp(12)) / (getWidth() - dp(24));
            float level = (getHeight() - dp(12) - event.getY()) / (getHeight() - dp(24)) * 255;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    held = Math.max(0, Math.min(4, Math.round(across * 4)));
                    break;
                case MotionEvent.ACTION_MOVE:
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (held >= 0) {
                        held = -1;
                        // Rebuilding the panel removes this view, so it waits until the touch is over.
                        post(() -> apply(false));
                    }
                    return true;
                default:
                    return true;
            }
            if (held < 0) {
                return true;
            }
            host.fix().curves[channel][held] =
                    Math.max(-100, Math.min(100, Math.round((level - held * 63.75f) / 0.96f)));
            invalidate();
            return true;
        }
    }

    /** The effects to paint with, the eraser, and the brush's size, feather and strength. */
    private void brushSettings() {
        if (tool == HEAL) {
            choices(new String[] {"Paint over to remove", "Eraser", "Clear healing"}, erasing ? 1 : 0, i -> {
                if (i < 2) {
                    erasing = i == 1;
                    fill();
                } else if (host.fix().strokes.removeIf(
                        s -> s.effect == com.pocketmonitor.app.video.Brush.HEAL)) {
                    apply(false);
                }
            });
            sizeRow(2);
            return;
        }
        int first = tool == BRUSH ? 0 : com.pocketmonitor.app.video.Brush.PORTRAIT;
        int end = tool == BRUSH ? com.pocketmonitor.app.video.Brush.PORTRAIT
                : com.pocketmonitor.app.video.Brush.NAMES.length;
        picked[tool] = Math.min(picked[tool], end - first - 1);
        String[] names = new String[end - first + 2];
        for (int i = first; i < end; i++) {
            names[i - first] = com.pocketmonitor.app.video.Brush.NAMES[i];
        }
        names[end - first] = "Eraser";
        names[end - first + 1] = "Clear paint";
        choices(names, erasing ? end - first : picked[tool], i -> {
            if (i < end - first) {
                picked[tool] = i;
                erasing = false;
                fill();
            } else if (i == end - first) {
                erasing = true;
                fill();
            } else if (host.fix().strokes.removeIf(
                    s -> !s.erase && s.effect != com.pocketmonitor.app.video.Brush.HEAL)) {
                apply(false);
            }
        });
        sizeRow(BRUSH_SETTINGS.length);
    }

    /** The first {@code count} brush settings with a slider for the chosen one. */
    private void sizeRow(int count) {
        setting = Math.min(setting, count - 1);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        for (int i = 0; i < count; i++) {
            int which = i;
            Button button = chip(BRUSH_SETTINGS[i] + " " + brush[i], () -> {
                setting = which;
                fill();
            });
            button.setActivated(i == setting);
            row.addView(button);
        }
        SeekBar bar = new SeekBar(context);
        bar.setMax(100);
        bar.setProgress(setting == 0 ? brush[0] / 3 : brush[setting]);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean user) {
                if (user) {
                    // Size runs from 5 to 300 thousandths of the picture's width.
                    brush[setting] = setting == 0 ? Math.max(5, progress * 3) : Math.max(setting == 2 ? 5 : 0, progress);
                    ((Button) row.getChildAt(setting)).setText(BRUSH_SETTINGS[setting] + " " + brush[setting]);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar s) {
            }

            @Override public void onStopTrackingTouch(SeekBar s) {
            }
        });
        row.addView(bar, new LinearLayout.LayoutParams(dp(280), dp(40)));
        settings.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Lays the painting surface over the picture, or takes it away. */
    private void paintOn(boolean on, int above) {
        if (!on) {
            if (paper != null) {
                screen.removeView(paper);
                paper = null;
            }
            return;
        }
        if (paper == null) {
            paper = new PaintView(context);
            screen.addView(paper, screen.indexOfChild(panel), new FrameLayout.LayoutParams(-1, -1));
        }
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) paper.getLayoutParams();
        if (place.bottomMargin != above) {
            place.bottomMargin = above;
            paper.setLayoutParams(place);
        }
    }

    /** Takes one finger's path, shows it while it is drawn, and adds it as a stroke. */
    private final class PaintView extends View {
        private final android.graphics.Path path = new android.graphics.Path();
        private final android.graphics.Paint ink = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        private com.pocketmonitor.app.video.Brush.Stroke stroke;

        PaintView(Context context) {
            super(context);
            ink.setStyle(android.graphics.Paint.Style.STROKE);
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            canvas.drawPath(path, ink);
        }

        /** How wide the brush looks: its share of the shown picture's width. */
        private float shownWidth() {
            float[] left = host.spot(getWidth() / 2f - 50, getHeight() / 2f);
            float[] right = host.spot(getWidth() / 2f + 50, getHeight() / 2f);
            if (left == null || right == null) {
                return dp(24);
            }
            double across = Math.hypot(right[0] - left[0], right[1] - left[1]);
            return across <= 0 ? dp(24) : (float) (brush[0] / 1000.0 * 100 / across);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float[] spot = host.spot(event.getX(), event.getY());
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    stroke = new com.pocketmonitor.app.video.Brush.Stroke();
                    stroke.effect = tool == HEAL ? com.pocketmonitor.app.video.Brush.HEAL
                            : picked[tool] + (tool == PORTRAIT ? com.pocketmonitor.app.video.Brush.PORTRAIT : 0);
                    stroke.erase = erasing;
                    stroke.size = brush[0];
                    stroke.feather = brush[1];
                    stroke.strength = erasing || tool == HEAL ? 100 : brush[2];
                    path.reset();
                    ink.setStrokeWidth(shownWidth());
                    ink.setColor(erasing ? 0x66FFFFFF : 0x66FFB300);
                    path.moveTo(event.getX(), event.getY());
                    path.lineTo(event.getX() + 0.1f, event.getY());
                    break;
                case MotionEvent.ACTION_MOVE:
                    path.lineTo(event.getX(), event.getY());
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    path.reset();
                    if (stroke != null && !stroke.points.isEmpty()
                            && event.getActionMasked() == MotionEvent.ACTION_UP) {
                        host.fix().strokes.add(stroke);
                        stroke = null;
                        invalidate();
                        host.changed(false);
                        record();
                        dim(undo, true);
                        dim(redo, false);
                        return true;
                    }
                    break;
                default:
                    break;
            }
            if (spot != null && stroke != null && event.getActionMasked() != MotionEvent.ACTION_UP) {
                stroke.points.add(new int[] {Math.round(spot[0] * 10_000), Math.round(spot[1] * 10_000)});
            }
            invalidate();
            return true;
        }
    }

    private void choices(String[] names, int on, java.util.function.IntConsumer tap) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        for (int i = 0; i < names.length; i++) {
            int which = i;
            Button button = chip(names[i], () -> tap.accept(which));
            button.setActivated(i == on);
            row.addView(button);
        }
        HorizontalScrollView strip = new HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        strip.setFillViewport(true);
        strip.addView(row);
        settings.addView(strip);
    }

    private void slider(int low, int high, int value, java.util.function.IntConsumer set, boolean shape) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView amount = new TextView(context);
        amount.setTextColor(0xFFFFFFFF);
        amount.setText(String.valueOf(value));
        amount.setGravity(Gravity.END);
        SeekBar bar = new SeekBar(context);
        bar.setMax(high - low);
        bar.setProgress(value - low);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean user) {
                amount.setText(String.valueOf(progress + low));
                if (user) {
                    set.accept(progress + low);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar s) {
            }

            @Override public void onStopTrackingTouch(SeekBar s) {
                apply(shape);
            }
        });
        row.addView(amount, new LinearLayout.LayoutParams(dp(40), -2));
        row.addView(bar, new LinearLayout.LayoutParams(dp(420), dp(40)));
        row.setPadding(0, 0, dp(40), 0);
        settings.addView(row, new LinearLayout.LayoutParams(-2, -2));
        ((LinearLayout.LayoutParams) row.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
    }

    private static void dim(Button button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.4f);
    }

    private Button chip(String text, Runnable tap) {
        Button button = new Button(context, null, 0, R.style.Chip);
        button.setText(text);
        button.setMinimumHeight(dp(40));
        button.setMinHeight(dp(40));
        button.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(40));
        params.setMargins(dp(4), dp(2), dp(4), dp(2));
        button.setLayoutParams(params);
        if (tap != null) {
            button.setOnClickListener(v -> tap.run());
        }
        return button;
    }

    private boolean phone() {
        return context.getResources().getConfiguration().smallestScreenWidthDp < 600;
    }

    private int dp(int value) {
        return Math.round(value * density);
    }
}
