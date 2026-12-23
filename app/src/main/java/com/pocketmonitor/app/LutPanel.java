package com.pocketmonitor.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.pocketmonitor.app.video.CubeLut;
import com.pocketmonitor.app.video.LutStore;
import com.pocketmonitor.app.video.LutSurfaceView;
import com.pocketmonitor.app.video.Looks;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The LUT side panel: choose a look, set its strength, compare, import .cube files. Applies at once. */
final class LutPanel {
    static final int PICK = 4711;

    private final Activity activity;
    private final LutSurfaceView view;
    private final LutStore store;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private int generation;
    private boolean dlog2;
    private volatile boolean suspended;

    LutPanel(Activity activity, LutSurfaceView view, LutStore store, Runnable changed) {
        this.activity = activity;
        this.view = view;
        this.store = store;
        this.changed = changed;
    }

    LutStore store() {
        return store;
    }

    /** Whether a look is being applied right now. */
    boolean active() {
        String key = store.selected();
        return store.on() && !key.isEmpty() && store.exists(key) && (!key.startsWith(LutStore.DJI) || dlog2);
    }

    /** A short name for the look on the picture, or null when the picture is shown as it comes. */
    /** Takes the preview off the picture, without forgetting the choice, while it does not apply. */
    void suspend(boolean now) {
        if (now != suspended) {
            suspended = now;
            apply();
        }
    }

    String appliedName() {
        if (suspended || !active() || store.strength() == 0) {
            return null;
        }
        String key = store.selected();
        String name = LutStore.label(key);
        if (key.startsWith(LutStore.DJI)) {
            name = name.endsWith("vivid") ? "DJI vivid" : "DJI Rec.709";
        }
        // The top bar also holds the exposure, battery and card space, so a long file name is cut.
        return name.length() <= 18 ? name : name.substring(0, 17).trim() + "\u2026";
    }

    /** DJI's official LUTs are offered, and applied, only while the camera is in D-Log2. */
    void colorMode(int mode) {
        boolean now = mode == 0x41 || mode == 0x17; // D-Log2 or D-Log
        if (now == dlog2) {
            return;
        }
        dlog2 = now;
        if (store.selected().startsWith(LutStore.DJI)) {
            apply();
        }
    }

    /** Puts the saved choice on the picture, off the main thread. */
    void apply() {
        int mine = ++generation;
        worker.execute(() -> {
            CubeLut lut = null;
            String problem = null;
            try {
                lut = suspended ? null : store.current(dlog2);
            } catch (IOException | RuntimeException e) {
                problem = e.getMessage();
            }
            CubeLut result = lut;
            String message = problem;
            main.post(() -> {
                if (mine != generation) {
                    return;
                }
                view.setLut(result);
                if (message != null) {
                    Toast.makeText(activity, "Could not use that LUT: " + message, Toast.LENGTH_LONG).show();
                    store.setOn(false);
                }
                changed.run();
            });
        });
    }

    void open() {
        CameraControls.dismissPanel();
        int pad = dp(10);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad, pad, pad);

        LinearLayout head = new LinearLayout(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text("LUT preview", 17, true);
        head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Switch power = new Switch(activity);
        power.setChecked(store.on());
        head.addView(power);
        float density = activity.getResources().getDisplayMetrics().density;
        LinearLayout.LayoutParams corner = new LinearLayout.LayoutParams((int) (44 * density), (int) (44 * density));
        corner.setMarginStart((int) (8 * density));
        head.addView(CameraControls.closeButton(activity), corner);
        box.addView(head);
        TextView note = text("Only changes what you see here. The camera records as usual.", 12, false);
        note.setAlpha(0.7f);
        box.addView(note);

        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        box.addView(list);

        TextView strengthLabel = text("", 13, false);
        SeekBar strength = new SeekBar(activity);
        strength.setMax(100);
        strength.setProgress(store.strength());
        strengthLabel.setText("Strength " + store.strength() + "%");
        strength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                strengthLabel.setText("Strength " + value + "%");
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {}

            @Override public void onStopTrackingTouch(SeekBar bar) {
                store.setStrength(bar.getProgress());
                apply();
            }
        });
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gap.topMargin = dp(8);
        box.addView(strengthLabel, gap);
        box.addView(strength);

        Button compare = new Button(activity);
        compare.setAllCaps(false);
        Icons.set(compare, R.drawable.ic_compare, "Hold to compare");
        compare.setBackgroundResource(R.drawable.bg_chip);
        compare.setTextColor(0xFFFFFFFF);
        compare.setStateListAnimator(null);
        compare.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                view.setBypass(true);
                v.setPressed(true);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                view.setBypass(false);
                v.setPressed(false);
            }
            return true;
        });
        LinearLayout.LayoutParams compareParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        compareParams.topMargin = dp(10);
        box.addView(compare, compareParams);

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> fill(list, rebuild[0]);
        power.setOnCheckedChangeListener((b, on) -> {
            if (on && store.selected().isEmpty()) {
                store.select(LutStore.LOOK + Looks.all().get(0).name);
                rebuild[0].run();
            }
            store.setOn(on);
            apply();
        });
        rebuild[0].run();

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        CameraControls.sheet(activity, scroll, null);
    }

    private void fill(LinearLayout list, Runnable refresh) {
        list.removeAllViews();
        list.addView(section("Looks"));
        for (Looks.Look look : Looks.all()) {
            list.addView(row(LutStore.LOOK + look.name, look.name, null, refresh));
        }
        List<String> official = dlog2 ? store.official() : new java.util.ArrayList<>();
        if (!official.isEmpty()) {
            list.addView(section("DJI official  (made for D-Log2)"));
            for (String name : official) {
                list.addView(row(LutStore.DJI + name, LutStore.label(LutStore.DJI + name), null, refresh));
            }
        }
        List<String> mine = store.imported();
        if (!mine.isEmpty()) {
            list.addView(section("My LUTs"));
            for (String name : mine) {
                list.addView(row(LutStore.FILE + name, LutStore.label(LutStore.FILE + name), name, refresh));
            }
        }
        TextView add = text("+  Import .cube file…", 14, true);
        add.setPadding(dp(4), dp(10), dp(4), dp(10));
        add.setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try {
                activity.startActivityForResult(pick, PICK);
            } catch (RuntimeException e) {
                Toast.makeText(activity, "No file picker is available.", Toast.LENGTH_LONG).show();
            }
        });
        list.addView(add);
    }

    private View row(String key, String label, String deletable, Runnable refresh) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(38));
        boolean chosen = key.equals(store.selected());
        TextView name = text((chosen ? "\u2713  " : "     ") + label, 14, chosen);
        row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.setOnClickListener(v -> {
            store.select(key);
            store.setOn(true);
            apply();
            // The switch follows: reopen so every control shows the new state.
            open();
        });
        if (deletable != null) {
            TextView remove = text("\u2715", 16, false);
            remove.setPadding(dp(12), dp(6), dp(4), dp(6));
            remove.setOnClickListener(v -> {
                store.delete(deletable);
                apply();
                open();
            });
            row.addView(remove);
        }
        return row;
    }

    private TextView section(String label) {
        TextView t = text(label.toUpperCase(java.util.Locale.ROOT), 11, true);
        t.setAlpha(0.6f);
        t.setPadding(dp(4), dp(10), 0, dp(2));
        return t;
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(0xFFFFFFFF);
        if (bold) {
            t.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        return t;
    }

    /** Called with the files the person picked. */
    void imported(Intent data) {
        if (data == null) {
            return;
        }
        List<Uri> uris = new java.util.ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                uris.add(data.getClipData().getItemAt(i).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        worker.execute(() -> {
            StringBuilder problems = new StringBuilder();
            String last = null;
            for (Uri uri : uris) {
                try {
                    last = store.importFrom(uri);
                } catch (IOException | RuntimeException e) {
                    problems.append(e.getMessage()).append('\n');
                }
            }
            String chosen = last;
            String failed = problems.toString().trim();
            main.post(() -> {
                if (chosen != null) {
                    store.select(LutStore.FILE + chosen);
                    store.setOn(true);
                    apply();
                }
                if (!failed.isEmpty()) {
                    Toast.makeText(activity, failed, Toast.LENGTH_LONG).show();
                }
                open();
            });
        });
    }

    private int dp(int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density);
    }
}
