package com.pocketmonitor.app;

import android.app.AlertDialog;
import android.content.Context;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.DumlFrame;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** The row of camera settings under the live view. Each button shows the camera's current value. */
final class CameraControls {
    private static final int[] EV = range(-9, 9, 1);
    private static final int[] KELVIN = range(2_000, 10_000, 100);

    private static final long PIN_MS = 1_500;

    private static final class Pin {
        final String text;
        final long until;

        Pin(String text, long until) {
            this.text = text;
            this.until = until;
        }
    }

    private final Map<Button, Pin> pins = new HashMap<>();
    private final Context context;
    private final Consumer<DumlFrame> send;
    private final Button mode;
    private final Button iso;
    private final Button shutter;
    private final Button ev;
    private final Button whiteBalance;
    private final Button format;
    private final Button pro;
    private Button gimbalMenu;
    private Button audioMenu;
    private final java.util.Map<Button, String> icons = new java.util.HashMap<>();
    private final Button glamour;
    private final Button shooting;
    private final Button color;
    private final Button focus;
    private final LinearLayout toolsRow;
    private final LinearLayout stripRow;
    private final java.util.Set<Button> iconOnly = new java.util.HashSet<>();
    private final Button exposure;
    private CameraStatus camera = new CameraStatus();

    /**
     * @param row   holds the exposure buttons, which are not on screen: one Exposure button opens them
     * @param strip small status chips in the top bar (PRO, colour mode, HDR, format)
     * @param tools icon-only buttons down the left edge
     */
    CameraControls(Context context, LinearLayout row, LinearLayout strip, LinearLayout tools,
            Runnable openTracking, Consumer<DumlFrame> send) {
        this.context = context;
        this.send = send;
        this.toolsRow = tools;
        this.stripRow = strip;
        // Follows the camera's switch; there is no known command to flip it from here.
        pro = add(strip, v -> explainPro());
        pro.setBackgroundResource(R.drawable.bg_badge); // a status, not a switch
        shooting = add(row, v -> choose("Mode", CameraSettings.MODES, camera.shootingMode,
                CameraSettings::modeLabel, value -> {
                    pin((Button) v, CameraSettings.modeLabel(value));
                    send.accept(CameraSettings.shootingMode(value));
                }));
        mode = add(row, v -> choose("Exposure",
                new int[] {CameraSettings.AUTO, CameraSettings.MANUAL}, camera.exposureMode,
                value -> value == CameraSettings.AUTO ? "Auto" : "Manual",
                value -> {
                                pin((Button) v, value == CameraSettings.AUTO ? "Auto" : "Manual");
                    send.accept(CameraSettings.exposureMode(value));
                }));
        iso = add(row, v -> choose("ISO",
                camera.isoChoices.length > 1 ? camera.isoChoices : CameraSettings.DEFAULT_ISOS,
                camera.isoIndex, CameraSettings::isoLabel, value -> {
                    pin((Button) v, "ISO " + CameraSettings.isoLabel(value));
                    send.accept(CameraSettings.iso(value));
                }));
        shutter = add(row, v -> choose("Shutter",
                camera.shutterChoices.length > 0
                        ? camera.shutterChoices : CameraSettings.DEFAULT_SHUTTERS,
                camera.shutter, value -> "1/" + value,
                value -> {
                    pin((Button) v, "1/" + value);
                    send.accept(CameraSettings.shutter(value));
                }));
        ev = add(row, v -> choose("Exposure compensation", EV, camera.evThirds,
                CameraSettings::evLabel,
                value -> {
                    pin((Button) v, "EV " + CameraSettings.evLabel(value));
                    send.accept(CameraSettings.exposureCompensation(value));
                }));
        whiteBalance = add(row, v -> {
            // 0 stands for Auto in the list.
            int[] choices = new int[KELVIN.length + 1];
            System.arraycopy(KELVIN, 0, choices, 1, KELVIN.length);
            choose("White balance", choices,
                    camera.whiteBalanceMode == CameraSettings.WB_AUTO ? 0 : camera.kelvin,
                    value -> value == 0 ? "Auto" : value + " K",
                    value -> {
                        pin((Button) v, value == 0 ? "WB Auto" : "WB " + value + " K");
                        send.accept(CameraSettings.whiteBalance(
                                value == 0 ? CameraSettings.WB_AUTO : CameraSettings.WB_CUSTOM,
                                value, camera.tint));
                    });
        });
        color = add(strip, v -> cycleColor((Button) v));
        color.setOnLongClickListener(v -> {
            if (camera.proMode != 1) {
                Toast.makeText(context, "Switch PRO on at the camera for the full colour list: "
                        + "swipe left, then tap PRO.", Toast.LENGTH_LONG).show();
                return true;
            }
            choose("Color", camera.colorChoices, camera.colorMode,
                    CameraSettings::colorLabel, value -> {
                        pin((Button) v, CameraSettings.colorLabel(value));
                        send.accept(CameraSettings.colorMode(value));
                    });
            return true;
        });
        exposure = add(tools, v -> openExposure());
        focus = add(tools, v -> {
            dismissPanel();
            openTracking.run();
        });
        glamour = add(tools, v -> choose("Glamour effects", new int[] {0, 1},
                CameraSettings.glamourOn(camera.glamour) ? 1 : 0,
                value -> value == 0 ? "Off" : "On", value -> {
                    pin((Button) v, "Glamour");
                    send.accept(CameraSettings.glamour(camera.glamour, value == 1));
                }));
        format = add(strip, v -> choose("Format", camera.formatChoices,
                camera.resolution << 8 | camera.frameRate, CameraSettings::formatLabel,
                value -> {
                    pin((Button) v, CameraSettings.formatLabel(value));
                    send.accept(CameraSettings.videoFormat(value, camera.shootingMode));
                }));
        // These two have no reported value to show, so they stay as plain menus.
        gimbalMenu = add(tools, v -> menu("Gimbal", CameraSettings.GIMBAL_ACTIONS, which -> {
            for (DumlFrame frame : CameraSettings.gimbalAction(which)) {
                send.accept(frame);
            }
        }));
        audioMenu = add(tools, v -> menu("Audio", CameraSettings.AUDIO_ACTIONS, which -> {
            DumlFrame frame = CameraSettings.audioAction(which, camera.audioDsp);
            if (frame == null) {
                Toast.makeText(context, "The camera has not reported its audio settings yet",
                        Toast.LENGTH_SHORT).show();
            } else {
                send.accept(frame);
                send.accept(CameraSettings.readAudioDsp());
            }
        }));
        setIcon(mode, R.drawable.ic_exposure);
        setIcon(iso, R.drawable.ic_iso);
        setIcon(shutter, R.drawable.ic_shutter);
        setIcon(ev, R.drawable.ic_ev);
        setIcon(whiteBalance, R.drawable.ic_wb);
        setIcon(color, R.drawable.ic_color);
        learn(mode, "Exposure");
        learn(iso, "ISO");
        learn(shutter, "Shutter");
        learn(ev, "Exposure compensation");
        learn(whiteBalance, "White balance");
        learn(focus, "Tracking");
        learn(glamour, "Glamour effects");
        learn(format, "Format");
        learn(gimbalMenu, "Gimbal");
        learn(audioMenu, "Audio");
        setIcon(focus, R.drawable.ic_focus);
        setIcon(glamour, R.drawable.ic_glamour);
        setIcon(format, R.drawable.ic_format);
        setIcon(gimbalMenu, R.drawable.ic_gimbal);
        setIcon(audioMenu, R.drawable.ic_audio);
        setIcon(exposure, R.drawable.ic_tune);
        label(exposure, "Exposure");
        label(focus, "Tracking");
        label(glamour, "Glamour");
        label(gimbalMenu, "Gimbal");
        label(audioMenu, "Audio");
        update(camera);
    }

    private void menu(String title, String[] entries, IntConsumer chosen) {
        String[] shown = new String[entries.length];
        for (int i = 0; i < entries.length; i++) {
            shown[i] = entries[i];
        }
        Demo[] demo = new Demo[1];
        View head = heading(title, demo);
        int[] picked = {-1};
        present(new AlertDialog.Builder(context)
                .setCustomTitle(head)
                .setSingleChoiceItems(compact(shown), -1, (dialog, which) -> {
                    picked[0] = which;
                    if (demo[0] != null) {
                        demo[0].show(title, entries[which], which, entries.length);
                    }
                })
                .setPositiveButton("Apply", (dialog, which) -> {
                    if (picked[0] >= 0) {
                        chosen.accept(picked[0]);
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    /** The camera said no: drop what was shown ahead of it and explain. */
    void refused(int command) {
        pins.clear();
        update(camera);
        String what = command == 0x1E ? "The camera refused Manual exposure. On the camera, "
                + "swipe left, turn on PRO, then try again."
                : "The camera refused that setting.";
        Toast.makeText(context, what, Toast.LENGTH_LONG).show();
    }

    /** Shows the chosen value at once, until the camera reports it or a moment passes. */
    /** Shows a settings popover as a see-through side panel: no dimming, live view stays visible and tappable. */
    private static AlertDialog openPanel;

    /** Closes the settings panel that is open, if any: only one is ever shown. */
    /** Told when a side panel opens or closes, so the controls under it can step out of the way. */
    static java.util.function.Consumer<Boolean> panelWatcher;

    static void dismissPanel() {
        AlertDialog old = openPanel;
        openPanel = null;
        if (old != null && old.isShowing()) {
            old.dismiss();
        }
    }

    static AlertDialog present(AlertDialog.Builder builder) {
        return present(builder, null);
    }

    /** {@code afterDismiss} runs when this panel goes away, however it was closed. */
    static AlertDialog present(AlertDialog.Builder builder, Runnable afterDismiss) {
        dismissPanel();
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            if (afterDismiss != null) {
                afterDismiss.run();
            }
            if (openPanel == dialog) {
                openPanel = null;
                if (panelWatcher != null) {
                    panelWatcher.accept(false);
                }
            }
        });
        openPanel = dialog;
        dialog.show();
        if (panelWatcher != null) {
            panelWatcher.accept(true);
        }
        android.view.Window window = dialog.getWindow();
        if (window == null) {
            return dialog;
        }
        android.util.DisplayMetrics m = dialog.getContext().getResources().getDisplayMetrics();
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        // A touch anywhere outside the panel closes it (and is not passed on to the picture).
        dialog.setCanceledOnTouchOutside(true);
        window.setDimAmount(0f);
        android.graphics.drawable.GradientDrawable back = new android.graphics.drawable.GradientDrawable();
        back.setColor(0xF51B1B22);
        back.setCornerRadius(24 * m.density);
        window.setBackgroundDrawable(back);
        window.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        window.setLayout(Math.min((int) (290 * m.density), m.widthPixels * 3 / 10),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        return dialog;
    }

    /** Slim single-line option rows. */
    private android.widget.ListAdapter compact(String[] labels) {
        return new android.widget.ArrayAdapter<String>(context,
                android.R.layout.simple_list_item_single_choice, labels) {
            @Override public View getView(int position, View convert, ViewGroup parent) {
                View row = super.getView(position, convert, parent);
                if (row instanceof android.widget.CheckedTextView) {
                    android.widget.CheckedTextView text = (android.widget.CheckedTextView) row;
                    text.setTextSize(14);
                    text.setMinHeight(dp(38));
                    text.setMinimumHeight(dp(38));
                    text.setPadding(dp(14), 0, dp(10), 0);
                    text.setGravity(android.view.Gravity.CENTER_VERTICAL);
                }
                return row;
            }
        };
    }

    private void pin(Button button, String text) {
        if (iconOnly.contains(button)) {
            return;
        }
        pins.put(button, new Pin(text, SystemClock.elapsedRealtime() + PIN_MS));
        button.setText(icon(button) + text);
    }

    private String icon(Button button) {
        return "";
    }

    private void setIcon(Button button, int drawable) {
        android.graphics.drawable.Drawable icon = context.getDrawable(drawable);
        if (button instanceof IconButton) {
            ((IconButton) button).setSymbol(icon, dp(22));
            return;
        }
        boolean only = iconOnly.contains(button);
        int size = dp(only ? 22 : 18);
        icon.setBounds(0, 0, size, size);
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(only ? 0 : dp(7));
    }

    private void show(Button button, String reported) {
        if (iconOnly.contains(button)) {
            return;
        }
        Pin pin = pins.get(button);
        if (pin != null && !pin.text.equals(reported)
                && SystemClock.elapsedRealtime() < pin.until) {
            return;
        }
        pins.remove(button);
        button.setText(icon(button) + reported);
    }

    void update(CameraStatus status) {
        camera = status;
        boolean manual = status.exposureMode == CameraSettings.MANUAL;
        show(mode, status.exposureMode < 0 ? "Exposure" : manual ? "Manual" : "Auto");
        show(iso, status.isoIndex < 0 ? "ISO"
                : status.isoIndex == 0 && status.iso > 0 ? "ISO Auto " + status.iso
                : "ISO " + CameraSettings.isoLabel(status.isoIndex));
        show(shutter, status.shutter > 0 ? "1/" + status.shutter : "Shutter");
        show(ev, status.evThirds == Integer.MIN_VALUE
                ? "EV" : "EV " + CameraSettings.evLabel(status.evThirds));
        show(whiteBalance, status.whiteBalanceMode < 0 ? "WB"
                : status.whiteBalanceMode == CameraSettings.WB_AUTO ? "WB Auto"
                : "WB " + status.kelvin + " K");
        show(format, status.resolution < 0 ? "Format"
                : CameraSettings.formatLabel(status.resolution << 8 | status.frameRate));
        show(color, status.colorMode < 0 ? "Color" : CameraSettings.colorLabel(status.colorMode));
        show(focus, "Tracking");
        shooting.setVisibility(View.GONE); // the mode strip beside the shutter replaces it
        boolean proOn = status.proMode == 1;
        show(glamour, "Glamour");
        glamour.setActivated(status.glamour.length > 0 && CameraSettings.glamourOn(status.glamour));
        visible(glamour, proOn && status.glamour.length > 0);
        pro.setText(proOn ? "PRO on" : "PRO off");
        pro.setTextColor(proOn ? 0xFFFFC83D : 0xB3FFFFFF);
        // As on the camera: PRO unlocks these, and exposure decides which of them apply.
        visible(mode, proOn);
        visible(iso, proOn && manual);
        visible(shutter, proOn && manual);
        visible(ev, proOn && !manual);
        visible(whiteBalance, proOn);
        // A photo has no colour profile, glamour, frame rate or sound to set.
        boolean photo = CameraSettings.isPhoto(status.shootingMode);
        visible(color, !photo && status.colorMode >= 0);
        visible(format, !photo);
        visible(audioMenu, !photo);
        visible(glamour, proOn && !photo && status.glamour.length > 0);
        visible(focus, true);
        mode.setEnabled(status.exposureMode >= 0);
        whiteBalance.setEnabled(status.whiteBalanceMode >= 0);
        color.setEnabled(status.colorChoices.length > 0 && !status.recording);
        format.setEnabled(status.formatChoices.length > 0 && !status.recording);
    }

    private static void visible(Button button, boolean shown) {
        button.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    private Button add(LinearLayout row, View.OnClickListener onClick) {
        Context themed = new android.view.ContextThemeWrapper(context, R.style.Chip);
        Button button = row == toolsRow ? new IconButton(themed) : new Button(themed, null, 0);
        button.setAllCaps(false);
        button.setBackgroundResource(R.drawable.bg_chip);
        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(13);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setMinWidth(0);
        button.setMinHeight(0);
        button.setStateListAnimator(null);
        button.setPadding(dp(9), 0, dp(9), 0);
        LinearLayout.LayoutParams params;
        if (row == toolsRow) {
            iconOnly.add(button);
            params = new LinearLayout.LayoutParams(dp(60), dp(48));
            params.setMargins(0, dp(2), 0, dp(2));
            button.setPadding(0, 0, 0, 0);
            button.setGravity(android.view.Gravity.CENTER);
        } else if (row == stripRow) {
            params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(30));
            params.setMargins(dp(3), 0, dp(3), 0);
            button.setPadding(dp(9), 0, dp(9), 0);
            button.setTextSize(12);
        } else {
            params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
            params.setMargins(dp(4), 0, dp(4), 0);
        }
        button.setLayoutParams(params);
        button.setOnClickListener(onClick);
        row.addView(button);
        return button;
    }

    /** Colour modes the button steps through, in this order. Without PRO only Normal and HDR are offered. */
    private static final int[] COLOR_CYCLE = {0x3F, 0x3C, 0x17, 0x41};

    /** One tap moves to the next colour mode the camera offers: Normal, HDR, D-Log, D-Log2, back to Normal. */
    private void cycleColor(Button chip) {
        if (camera.colorChoices.length == 0) {
            Toast.makeText(context, "The camera has not reported its colour modes yet",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.List<Integer> steps = new java.util.ArrayList<>();
        for (int mode : COLOR_CYCLE) {
            boolean offered = false;
            for (int choice : camera.colorChoices) {
                offered |= choice == mode;
            }
            if (offered && (camera.proMode == 1 || mode == 0x3F || mode == 0x3C)) {
                steps.add(mode);
            }
        }
        if (steps.size() < 2) {
            Toast.makeText(context, "No other colour mode is available right now",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        int at = steps.indexOf(camera.colorMode);
        int next = steps.get((at + 1) % steps.size());
        pin(chip, CameraSettings.colorLabel(next));
        send.accept(CameraSettings.colorMode(next));
    }

    /** PRO can only be flipped on the camera, so tapping its badge says so instead of pretending. */
    private void explainPro() {
        boolean on = camera.proMode == 1;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(16), dp(20), dp(4));
        TextView title = new TextView(context);
        title.setText(on ? "PRO mode is on" : "PRO mode is off");
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(on ? 0xFFFFC83D : 0xFFFFFFFF);
        box.addView(title);
        TextView body = new TextView(context);
        body.setText((on
                ? "Manual ISO, shutter, white balance and the D-Log colour modes are unlocked.\n\n"
                : "Turning PRO on unlocks manual ISO, shutter, white balance and the D-Log colour modes.\n\n")
                + "PRO is a switch on the camera itself, so it can't be changed from this app. "
                + "On the camera: swipe left on its screen, then tap PRO.");
        body.setTextSize(13);
        body.setTextColor(0xCCFFFFFF);
        body.setLineSpacing(0, 1.15f);
        body.setPadding(0, dp(8), 0, dp(4));
        box.addView(body);
        present(new AlertDialog.Builder(context).setView(box).setPositiveButton("Got it", null));
    }

    /** One button for ISO, shutter, EV and white balance, which are otherwise out of sight. */
    private void openExposure() {
        Button[] all = {mode, iso, shutter, ev, whiteBalance};
        String[] names = {"Exposure mode", "ISO", "Shutter", "Exposure compensation", "White balance"};
        String[] prefix = {"", "ISO ", "", "EV ", "WB "};
        java.util.List<Button> items = new java.util.ArrayList<>();
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        for (int i = 0; i < all.length; i++) {
            if (all[i].getVisibility() == View.VISIBLE) {
                items.add(all[i]);
                String value = all[i].getText().toString();
                if (value.startsWith(prefix[i])) {
                    value = value.substring(prefix[i].length());
                }
                rows.add(new String[] {names[i], value});
            }
        }
        if (items.isEmpty()) {
            Toast.makeText(context, "Exposure settings need PRO. Switch PRO on at the camera: "
                    + "swipe left, then tap PRO.", Toast.LENGTH_LONG).show();
            return;
        }
        TextView title = new TextView(context);
        title.setText("Exposure");
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(0xFFFFFFFF);
        title.setPadding(dp(20), dp(16), dp(20), dp(6));
        android.widget.ListAdapter adapter = new android.widget.BaseAdapter() {
            @Override public int getCount() {
                return rows.size();
            }

            @Override public Object getItem(int position) {
                return rows.get(position);
            }

            @Override public long getItemId(int position) {
                return position;
            }

            @Override public View getView(int position, View convert, android.view.ViewGroup parent) {
                LinearLayout line = new LinearLayout(context);
                line.setGravity(android.view.Gravity.CENTER_VERTICAL);
                line.setPadding(dp(20), 0, dp(16), 0);
                line.setMinimumHeight(dp(46));
                TextView name = new TextView(context);
                name.setText(rows.get(position)[0]);
                name.setTextSize(14);
                name.setTextColor(0xFFFFFFFF);
                line.addView(name, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                TextView value = new TextView(context);
                value.setText(rows.get(position)[1] + "  \u203A");
                value.setTextSize(14);
                value.setTextColor(0xFFFFC83D);
                line.addView(value);
                return line;
            }
        };
        present(new AlertDialog.Builder(context)
                .setCustomTitle(title)
                .setAdapter(adapter, (dialog, which) -> {
                    Button chosen = items.get(which);
                    chosen.post(chosen::performClick);
                })
                .setNegativeButton("Close", null));
    }

    /** Names a tool button: read aloud for accessibility, and written under its icon. */
    private static void label(Button button, String text) {
        button.setContentDescription(text);
        if (button instanceof IconButton) {
            ((IconButton) button).setLabel(text);
        }
    }

    /** Adds an always-visible chip to the second row; returns it so the caller can mark it active. */
    Button addChip(String label, int drawable, View.OnClickListener onClick) {
        Button chip = add(toolsRow, onClick);
        chip.setText(iconOnly.contains(chip) ? "" : label);
        label(chip, label);
        setIcon(chip, drawable);
        return chip;
    }

    private int dp(int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density);
    }

    private void choose(String title, int[] values, int current, IntFunction<String> label,
            IntConsumer chosen) {
        String[] labels = new String[values.length];
        int checked = -1;
        for (int i = 0; i < values.length; i++) {
            labels[i] = label.apply(values[i]);
            if (values[i] == current) {
                checked = i;
            }
        }
        Demo[] demo = new Demo[1];
        int[] picked = {checked};
        View head = heading(title, demo);
        if (demo[0] != null) {
            demo[0].show(title, checked >= 0 ? labels[checked] : "", Math.max(0, checked), values.length);
        }
        present(new AlertDialog.Builder(context)
                .setCustomTitle(head)
                .setSingleChoiceItems(compact(labels), checked, (dialog, which) -> {
                    picked[0] = which;
                    if (demo[0] != null) {
                        demo[0].show(title, labels[which], which, values.length);
                    }
                })
                .setPositiveButton("Apply", (dialog, which) -> {
                    if (picked[0] >= 0) {
                        chosen.accept(values[picked[0]]);
                    }
                })
                .setNegativeButton("Cancel", null));
    }

    /** A title with one plain sentence under it saying what the setting does. */
    private View heading(String title, Demo[] out) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(4));
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(17);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setTextColor(0xFFFFFFFF);
        box.addView(name);
        if (Demo.supports(title)) {
            Demo demo = new Demo(context);
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dp.setMargins(0, dp(6), 0, 0);
            demo.compact(116);
            demo.show(title, "", 0, 1);
            box.addView(demo, 1, dp);
            out[0] = demo;
        }
        String help = HELP.get(title);
        if (help != null) {
            TextView text = new TextView(context);
            text.setText(help);
            text.setTextSize(12);
            text.setMaxLines(3);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setTextColor(0xB3FFFFFF);
            text.setPadding(0, dp(4), 0, 0);
            box.addView(text);
        }
        return box;
    }

    private static final java.util.Map<String, String> HELP = new java.util.HashMap<>();
    private static final java.util.Map<String, String> HINTS = new java.util.HashMap<>();

    static {
        HELP.put("PRO", "Switch it on at the camera (swipe left, tap PRO). Then manual ISO, shutter and white balance work here.");
        HELP.put("Zoom", "Bring distant things closer. Use the left stick, the 1×/3×/6× buttons or the slider.");
        HELP.put("Tracking", "Tell the camera what to follow and how to keep it sharp.");
        HELP.put("HDR", "Keeps detail in very bright and very dark parts of the picture, such as a bright window. Best viewed on an HDR screen.");
        HELP.put("Mode", "What kind of capture the camera is ready for.");
        HELP.put("Exposure", "How the camera decides how bright the picture is.");
        HELP.put("ISO", "How sensitive the camera is to light. Low numbers give a cleaner picture in bright light; high numbers brighten dark scenes but add grain.");
        HELP.put("Shutter", "How long each frame is exposed. Fast (1/500) freezes motion; slow (1/30) lets in more light but can blur movement.");
        HELP.put("Exposure compensation", "Make the picture brighter (+) or darker (−) while exposure is on Auto.");
        HELP.put("White balance", "Corrects the colour of the light so whites look white. Low numbers suit warm, orange light; high numbers suit cool, blue light.");
        HELP.put("Color", "The look of the picture. Normal is ready to share; flat profiles keep more detail for editing later.");
        HELP.put("Glamour effects", "Smooths skin and enhances faces in video, like a beauty filter.");
        HELP.put("Format", "Resolution (how sharp) and frame rate (how smooth motion looks). Higher numbers use more storage.");
        HELP.put("Gimbal", "The motorised head that keeps the camera steady. Choose how it follows your movement.");
        HELP.put("Audio", "How the camera's microphones record sound.");
        HINTS.put("Exposure|Auto", "The camera sets brightness for you");
        HINTS.put("Exposure|Manual", "You set ISO and shutter yourself");
        HINTS.put("Glamour effects|Off", "No face effects");
        HINTS.put("Glamour effects|On", "Skin smoothing and face enhancement");
        HINTS.put("Mode|Video", "Record movies");
        HINTS.put("Mode|Photo", "Take still pictures");
        HINTS.put("Mode|Live Photo", "A photo plus a short moving clip around it");
        HINTS.put("Mode|Low-Light", "Brighter video in dim places");
        HINTS.put("Mode|Slow Motion", "Record very fast, play back slowly");
        HINTS.put("Mode|Timelapse", "Squeeze a long scene into a short clip");
        HINTS.put("Mode|Hyperlapse", "Timelapse that works while you walk");
        HINTS.put("Gimbal|Recenter", "Point the camera straight ahead");
        HINTS.put("Gimbal|Turn to face / away", "Turn the camera toward you or away from you");
        HINTS.put("Gimbal|Follow", "The camera turns with your hand movement");
        HINTS.put("Gimbal|Tilt locked", "Keeps the angle fixed while you turn");
        HINTS.put("Gimbal|FPV", "The camera tilts and rolls with your hand");
        HINTS.put("Gimbal|Direction lock", "Keeps pointing at the same direction");
        HINTS.put("Gimbal|Speed: fast", "The head moves quickly");
        HINTS.put("Gimbal|Speed: default", "Balanced speed");
        HINTS.put("Gimbal|Speed: slow", "Smooth, cinematic movement");
        HINTS.put("Gimbal|Selfie flip: On", "Mirror the picture like a selfie camera");
        HINTS.put("Gimbal|Selfie flip: Off", "Show the picture as others see it");
        HINTS.put("Audio|Channel: Stereo", "Separate left and right sound");
        HINTS.put("Audio|Channel: Mono", "One combined sound channel");
        HINTS.put("Audio|Channel: Spatial", "Wider, surround-like sound");
        HINTS.put("Audio|Wind noise reduction: On", "Reduces wind rumble outdoors");
        HINTS.put("Audio|Wind noise reduction: Off", "Natural sound, no filtering");
        HINTS.put("Audio|Directional audio: All", "Records sound from every side");
        HINTS.put("Audio|Directional audio: Front", "Focuses on what the camera faces");
        HINTS.put("Audio|Directional audio: Front and back", "Picks up you and your subject");
        HINTS.put("Audio|Vocal boost: On", "Makes speech clearer");
        HINTS.put("Audio|Vocal boost: Off", "No speech enhancement");
    }

    /** Adds a short plain explanation under an option when there is one. */
    private static String withHint(String title, String label) {
        String hint = HINTS.get(title + "|" + label);
        if (hint == null && title.equals("White balance")) {
            java.util.regex.Matcher kelvin = java.util.regex.Pattern.compile("(\\d+) ?K").matcher(label);
            if (label.contains("Auto")) {
                hint = "Matches the light automatically";
            } else if (kelvin.find()) {
                int k = Integer.parseInt(kelvin.group(1));
                hint = k < 4000 ? "Warm, orange light such as indoor bulbs"
                        : k <= 6000 ? "Neutral, daylight" : "Cool, blue light such as shade or cloud";
            }
        } else if (hint == null && title.equals("Color")) {
            if (label.contains("D-Log")) {
                hint = "Flat, low-contrast look made for editing later";
            } else if (label.contains("HDR")) {
                hint = "Keeps detail in bright and dark areas";
            } else if (label.equals("Normal")) {
                hint = "Natural colour, ready to share";
            }
        }
        return hint == null ? label : label + "\n" + hint;
    }

    /** Opens a short animated explanation of a feature. */
    void explain(String kind, String label) {
        Demo[] demo = new Demo[1];
        View head = heading(kind, demo);
        if (demo[0] != null) {
            demo[0].show(kind, label, 0, 1);
        }
        present(new AlertDialog.Builder(context).setCustomTitle(head)
                .setPositiveButton("Close", null));
    }

    private void learn(Button chip, String kind) {
        chip.setOnLongClickListener(v -> {
            explain(kind, "");
            return true;
        });
    }

    private static int[] range(int from, int to, int step) {
        int[] out = new int[(to - from) / step + 1];
        for (int i = 0; i < out.length; i++) {
            out[i] = from + i * step;
        }
        return out;
    }

    /** A tool button: the picture centred near the top, its name centred underneath. */
    private static final class IconButton extends Button {
        private android.graphics.drawable.Drawable symbol;
        private int size;
        private String name = "";
        private final android.graphics.Paint ink = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);

        IconButton(Context context) {
            super(context, null, 0);
            ink.setTextAlign(android.graphics.Paint.Align.CENTER);
            ink.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD));
            ink.setColor(0xFFFFFFFF);
        }

        void setSymbol(android.graphics.drawable.Drawable drawable, int pixels) {
            symbol = drawable;
            size = pixels;
            invalidate();
        }

        void setLabel(String text) {
            name = text;
            invalidate();
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float density = getResources().getDisplayMetrics().density;
            int top = (int) (6 * density);
            if (symbol != null) {
                int left = (getWidth() - size) / 2;
                symbol.setBounds(left, top, left + size, top + size);
                symbol.draw(canvas);
            }
            if (!name.isEmpty()) {
                float textSize = 10 * density;
                ink.setTextSize(textSize);
                float room = getWidth() - 8 * density;
                while (ink.measureText(name) > room && textSize > 7 * density) {
                    textSize -= 0.5f * density;
                    ink.setTextSize(textSize);
                }
                canvas.drawText(name, getWidth() / 2f, top + size + 4 * density + textSize * 0.85f, ink);
            }
        }
    }
}
