package com.pocketmonitor.app;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.pocketmonitor.app.video.Looks;
import com.pocketmonitor.app.video.LutStore;

import java.util.List;
import java.util.Locale;

/**
 * Picks the look, the strength and what colour mode the clip was recorded in. Used both to preview a look on a
 * video in the gallery and to save a copy with it. Nothing happens until the confirm button is tapped.
 */
final class LutChooser {
    static final int NORMAL = 0;
    static final int DLOG2 = 1;
    static final int DLOG = 2;
    private static final String[] SOURCE_NAMES = {"Normal", "D-Log2", "D-Log"};
    private static final String[] SOURCE_HINTS = {
            "For clips recorded in Normal or HDR colour.",
            "For clips recorded in D-Log2. The look is applied after DJI's official D-Log2 conversion.",
            "For clips recorded in D-Log. DJI's official tables are made for D-Log2, so colours may look off on D-Log."};

    interface Chosen {
        /** {@code key} is null when the chooser was left with "No LUT". */
        void chosen(String key, int strengthPercent, int source);
    }

    private final Context context;
    private final LutStore store;
    private final Chosen chosen;
    private final boolean allowOff;
    private String key;
    private int strength;
    private int source;
    private LinearLayout list;
    private final Button[] tabs = new Button[3];
    private TextView hint;
    private boolean photo;
    /** A small frame of the file being edited; each look is shown on it. Null shows names only. */
    static android.graphics.Bitmap frame;
    private android.graphics.Bitmap picture;
    private final java.util.Map<String, android.graphics.Bitmap> samples = new java.util.HashMap<>();
    private java.util.concurrent.ExecutorService painter;

    private LutChooser(Context context, LutStore store, boolean allowOff, Chosen chosen) {
        this.context = context;
        this.store = store;
        this.chosen = chosen;
        this.allowOff = allowOff;
    }

    static void show(Context context, LutStore store, int source, String title, String note, String confirm,
            boolean allowOff, String currentKey, int strength, Chosen chosen) {
        show(context, store, source, title, note, confirm, allowOff, currentKey, strength, false, chosen);
    }

    /** {@code photo}: JPEG photos are always normal colour, so no log choices and no DJI log tables. */
    static void show(Context context, LutStore store, int source, String title, String note, String confirm,
            boolean allowOff, String currentKey, int strength, boolean photo, Chosen chosen) {
        LutChooser chooser = new LutChooser(context, store, allowOff, chosen);
        chooser.photo = photo;
        chooser.picture = frame == null ? null
                : android.graphics.Bitmap.createScaledBitmap(frame, 128, Math.max(1, 128 * frame.getHeight() / frame.getWidth()), true);
        frame = null;
        if (photo) {
            source = NORMAL;
        }
        chooser.source = source;
        chooser.strength = strength;
        chooser.key = currentKey;
        chooser.open(title, note, confirm);
    }

    private void open(String title, String note, String confirm) {
        int pad = dp(10);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);
        box.addView(text(title, 17, true));
        TextView sub = text(note, 12, false);
        sub.setAlpha(0.7f);
        box.addView(sub);

        TextView recorded = text("RECORDED IN  \u2022  " + (photo ? "Normal" : SOURCE_NAMES[source]).toUpperCase(Locale.ROOT)
                + "  (detected)", 11, true);
        recorded.setAlpha(0.8f);
        recorded.setPadding(dp(4), dp(12), 0, dp(2));
        box.addView(recorded);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            Button b = new Button(context);
            b.setAllCaps(false);
            b.setText(SOURCE_NAMES[i]);
            b.setTextSize(13);
            b.setMinHeight(0);
            b.setMinimumHeight(dp(36));
            b.setPadding(dp(4), 0, dp(4), 0);
            int index = i;
            b.setOnClickListener(v -> pickSource(index));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            lp.setMargins(dp(2), 0, dp(2), 0);
            row.addView(b, lp);
            tabs[i] = b;
        }
        hint = text("", 11, false);
        hint.setAlpha(0.6f);
        hint.setPadding(dp(4), dp(4), dp(4), 0);
        box.addView(hint);

        painter = java.util.concurrent.Executors.newSingleThreadExecutor();
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list);
        fill();

        TextView label = text("Strength " + strength + "%", 13, false);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(10);
        box.addView(label, gap);
        SeekBar bar = new SeekBar(context);
        bar.setMax(100);
        bar.setProgress(strength);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int value, boolean fromUser) {
                strength = value;
                label.setText("Strength " + value + "%");
            }

            @Override public void onStartTrackingTouch(SeekBar b) {}

            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(bar);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(box);
        CameraControls.present(new AlertDialog.Builder(context)
                .setView(scroll)
                .setPositiveButton(confirm, (d, w) -> chosen.chosen(key, strength, source))
                .setNegativeButton("Cancel", null), () -> painter.shutdownNow());
    }

    /** Switching the recorded colour mode keeps the same look, applied the way that mode needs. */
    private void pickSource(int next) {
        if (next == source) {
            return;
        }
        if (key != null && key.startsWith(LutStore.LOOK)) {
            key = LutStore.LOOK + baseName(key) + suffix(next);
        } else if (key != null && key.startsWith(LutStore.DJI) && next != NORMAL) {
            // DJI's official tables stay chosen between the two log modes.
        } else if (key != null && key.startsWith(LutStore.BASE) && next == DLOG) {
            // the basic D-Log conversion only exists for D-Log
        } else if (key != null && (key.startsWith(LutStore.DJI) || key.startsWith(LutStore.BASE))) {
            key = LutStore.LOOK + Looks.all().get(0).name + suffix(next);
        }
        source = next;
        fill();
    }

    private static String suffix(int source) {
        return source == DLOG2 ? LutStore.DLOG2 : source == DLOG ? LutStore.DLOG : "";
    }

    private static String baseName(String lookKey) {
        String name = lookKey.substring(LutStore.LOOK.length());
        int at = name.indexOf('@');
        return at < 0 ? name : name.substring(0, at);
    }

    private void fill() {
        for (int i = 0; i < 3; i++) {
            boolean on = i == source;
            tabs[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setAlpha(on ? 1f : 0.55f);
        }
        hint.setText(SOURCE_HINTS[source]);
        hint.setVisibility(photo || source == NORMAL ? View.GONE : View.VISIBLE);
        list.removeAllViews();
        if (allowOff) {
            list.addView(row(null, "No LUT  (original)"));
        }
        if (source == DLOG) {
            list.addView(section("Conversion only"));
            list.addView(row(LutStore.BASE + "dlog", "D-Log to Rec.709 (basic)"));
        }
        if (!photo && source != NORMAL) {
            List<String> official = store.official();
            if (!official.isEmpty()) {
                list.addView(section("DJI official  (for D-Log2 clips)"));
                for (String name : official) {
                    list.addView(row(LutStore.DJI + name, LutStore.label(LutStore.DJI + name)));
                }
            }
        }
        list.addView(section(source == NORMAL ? "Looks" : "Looks on top of the conversion"));
        for (Looks.Look look : Looks.all()) {
            list.addView(row(LutStore.LOOK + look.name + suffix(source), look.name));
        }
        List<String> mine = store.imported();
        if (!mine.isEmpty()) {
            list.addView(section("My LUTs"));
            for (String name : mine) {
                list.addView(row(LutStore.FILE + name, LutStore.label(LutStore.FILE + name)));
            }
        }
    }

    private View row(String rowKey, String name) {
        boolean on = rowKey == null ? key == null : rowKey.equals(key);
        TextView t = text(name, 14, on);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(dp(38));
        t.setOnClickListener(v -> {
            key = rowKey;
            fill();
        });
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        // The tick has its own column, so long names wrap under themselves.
        TextView mark = text(on ? "\u2713" : "", 16, true);
        line.addView(mark, new LinearLayout.LayoutParams(dp(20), LinearLayout.LayoutParams.WRAP_CONTENT));
        android.widget.ImageView sample = new android.widget.ImageView(context);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(78), dp(44));
        size.setMargins(0, dp(2), dp(8), dp(2));
        sample.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        if (picture != null) {
            line.addView(sample, size);
            paint(rowKey, sample);
        }
        line.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        line.setOnClickListener(v -> t.performClick());
        return line;
    }

    private void paint(String rowKey, android.widget.ImageView into) {
        if (rowKey == null) {
            into.setImageBitmap(picture);
            return;
        }
        android.graphics.Bitmap ready = samples.get(rowKey);
        if (ready != null) {
            into.setImageBitmap(ready);
            return;
        }
        painter.execute(() -> {
            try {
                com.pocketmonitor.app.video.CubeLut lut = store.loadAt(rowKey, 100);
                int w = picture.getWidth();
                int h = picture.getHeight();
                int[] pixels = new int[w * h];
                picture.getPixels(pixels, 0, w, 0, 0, w, h);
                float[] rgb = new float[3];
                for (int i = 0; i < pixels.length; i++) {
                    int c = pixels[i];
                    rgb[0] = (c >> 16 & 0xFF) / 255f;
                    rgb[1] = (c >> 8 & 0xFF) / 255f;
                    rgb[2] = (c & 0xFF) / 255f;
                    lut.apply(rgb);
                    pixels[i] = 0xFF000000 | Math.round(rgb[0] * 255) << 16 | Math.round(rgb[1] * 255) << 8
                            | Math.round(rgb[2] * 255);
                }
                android.graphics.Bitmap made = android.graphics.Bitmap.createBitmap(pixels, w, h,
                        android.graphics.Bitmap.Config.ARGB_8888);
                into.post(() -> {
                    samples.put(rowKey, made);
                    into.setImageBitmap(made);
                });
            } catch (java.io.IOException | RuntimeException e) {
                android.util.Log.w("PocketLut", "no sample for " + rowKey, e);
            }
        });
    }

    private TextView section(String label) {
        TextView t = text(label.toUpperCase(Locale.ROOT), 11, true);
        t.setAlpha(0.6f);
        t.setPadding(dp(4), dp(10), 0, dp(2));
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
