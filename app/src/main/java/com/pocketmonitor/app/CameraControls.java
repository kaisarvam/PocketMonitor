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
    private final Button photoMenu;
    private Button photoTool;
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
        photoTool = add(tools, v -> openPhoto());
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
        photoMenu = add(strip, v -> openPhoto());
        gimbalMenu = add(tools, v -> openGimbal());
        audioMenu = add(tools, v -> openAudio());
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
        setIcon(photoTool, R.drawable.ic_photo);
        label(photoTool, "Photo");
        label(exposure, "Exposure");
        label(focus, "Tracking");
        label(glamour, "Glamour");
        label(gimbalMenu, "Gimbal");
        label(audioMenu, "Audio");
        update(camera);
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
        back.setColor(0xFF1B1B22); // solid: buttons behind must not show through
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
        boolean stills = CameraSettings.isStillPhoto(status.shootingMode) && status.photoSize >= 0;
        visible(photoMenu, stills);
        visible(photoTool, stills);
        if (status.photoSize >= 0) {
            int hdrShots = HdrCapture.active(context, status.photoSize);
            photoMenu.setText((hdrShots > 0 ? "Manual HDR " + hdrShots + " · ISO "
                    + (HdrCapture.custom(context) ? "per shot"
                    : CameraSettings.isoLabel(HdrCapture.iso(context))) : sizeName(status.photoSize))
                    + " · " + ratioName(status.photoRatio) + " · "
                    + (hdrShots > 0 ? "JPEG · " + pixels(status.photoSize, status.photoRatio)
                    : storageName(status.photoStorage)
                    + pictureSize(status.photoSize, status.photoRatio, status.photoStorage))
                    + (status.photoTimer > 0 ? " · " + timerName(status.photoTimer) : ""));
        }
        visible(audioMenu, !photo);
        visible(glamour, proOn && !photo && status.glamour.length > 0);
        visible(focus, true);
        if (refresher != null) {
            refresher.run();
        }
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

    /** What an open panel does when the camera reports something new. */
    private Runnable refresher;

    /** ISO, shutter, EV and white balance as rows of values: one tap sets one. */
    private void openExposure() {
        if (camera.proMode != 1) {
            Toast.makeText(context, "Exposure settings need PRO. Switch PRO on at the camera: "
                    + "swipe left, then tap PRO.", Toast.LENGTH_LONG).show();
            return;
        }
        LinearLayout box = panelBox("Exposure");
        Runnable fill = () -> {
            box.removeViews(1, box.getChildCount() - 1);
            boolean manual = camera.exposureMode == CameraSettings.MANUAL;
            row(box, "Mode", new int[] {CameraSettings.AUTO, CameraSettings.MANUAL}, camera.exposureMode,
                    v -> v == CameraSettings.AUTO ? "Auto" : "Manual", v -> send.accept(CameraSettings.exposureMode(v)));
            if (manual) {
                row(box, "ISO", camera.isoChoices.length > 1 ? camera.isoChoices : CameraSettings.DEFAULT_ISOS,
                        camera.isoIndex, CameraSettings::isoLabel, v -> send.accept(CameraSettings.iso(v)));
                row(box, "Shutter", camera.shutterChoices.length > 0 ? camera.shutterChoices
                        : CameraSettings.DEFAULT_SHUTTERS, camera.shutter, v -> "1/" + v,
                        v -> send.accept(CameraSettings.shutter(v)));
            } else {
                row(box, "Exposure compensation", EV, camera.evThirds, CameraSettings::evLabel,
                        v -> send.accept(CameraSettings.exposureCompensation(v)));
            }
            int[] choices = new int[KELVIN.length + 1];
            System.arraycopy(KELVIN, 0, choices, 1, KELVIN.length);
            row(box, "White balance", choices,
                    camera.whiteBalanceMode == CameraSettings.WB_AUTO ? 0 : camera.kelvin,
                    v -> v == 0 ? "Auto" : v + " K",
                    v -> send.accept(CameraSettings.whiteBalance(
                            v == 0 ? CameraSettings.WB_AUTO : CameraSettings.WB_CUSTOM, v, camera.tint)));
        };
        fill.run();
        showLive(box, fill, () -> camera.exposureMode + "/" + camera.isoIndex + "/" + camera.shutter + "/"
                + camera.evThirds + "/" + camera.whiteBalanceMode + "/" + camera.kelvin + "/"
                + camera.isoChoices.length + "/" + camera.shutterChoices.length);
    }

    /** Stands for our own HDR in the photo mode row; no size the camera knows. */
    private static final int MULTI_SHOT = 0x100;

    private static String sizeName(int size) {
        return size == CameraSettings.PHOTO_SUPER ? "SuperPhoto" : "Standard";
    }

    private static String ratioName(int ratio) {
        return ratio == CameraSettings.RATIO_1_1 ? "1:1" : "16:9";
    }

    private static String storageName(int kind) {
        return kind == 0 ? "RAW" : kind == 2 ? "JPEG+RAW" : "JPEG";
    }

    /**
     * Pixels and rough file size. Both were read off files a Pocket 4 Pro saved; the size moves with
     * what is in the picture.
     */
    private static String pictureSize(int size, int ratio, int storage) {
        boolean square = ratio == CameraSettings.RATIO_1_1;
        boolean fine = size == CameraSettings.PHOTO_SUPER;
        // Only the JPEG has been measured.
        String bytes = storage == 1 ? fine ? square ? " · ≈18 MB" : " · ≈17 MB" : " · ≈5 MB" : "";
        return " · " + pixels(size, ratio) + bytes;
    }

    private static String pixels(int size, int ratio) {
        boolean square = ratio == CameraSettings.RATIO_1_1;
        return size == CameraSettings.PHOTO_SUPER
                ? square ? "6144×6144" : "7680×4320" : square ? "3072×3072" : "3840×2160";
    }

    private static String timerName(int millis) {
        return millis == 0 ? "Off" : millis == 500 ? "0.5 s" : millis / 1000 + " s";
    }

    /** Resolution, shape, file type and countdown for still photos, limited to what the camera offers. */
    private void openPhoto() {
        LinearLayout box = panelBox("Photo");
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            box.removeViews(1, box.getChildCount() - 1);
            java.util.TreeSet<Integer> sizes = new java.util.TreeSet<>();
            java.util.TreeSet<Integer> ratios = new java.util.TreeSet<>();
            for (int entry : camera.photoSizeChoices) {
                sizes.add(entry >> 8);
                if (entry >> 8 == camera.photoSize) {
                    ratios.add(entry & 0xFF);
                }
            }
            int hdrShots = HdrCapture.active(context, camera.photoSize);
            if (!sizes.isEmpty()) {
                // Our merged HDR is a mode of its own, at the normal size; SuperPhoto is left to the camera.
                if (sizes.contains(CameraSettings.PHOTO_STANDARD)) {
                    sizes.add(MULTI_SHOT);
                }
                row(box, "Photo mode", values(sizes), hdrShots > 0 ? MULTI_SHOT : camera.photoSize,
                        v -> v == MULTI_SHOT ? "Manual HDR  " + pixels(CameraSettings.PHOTO_STANDARD,
                                camera.photoRatio) : sizeName(v) + "  " + pixels(v, camera.photoRatio),
                        v -> {
                            if (v == MULTI_SHOT && camera.proMode != 1) {
                                Toast.makeText(context, "Manual HDR needs PRO. Switch PRO on at the camera: "
                                        + "swipe left, tap PRO.", Toast.LENGTH_LONG).show();
                                return;
                            }
                            HdrCapture.setShots(context, v == MULTI_SHOT ? HdrCapture.FEWEST : 0);
                            send.accept(CameraSettings.photoFormat(
                                    v == MULTI_SHOT ? CameraSettings.PHOTO_STANDARD : v, camera.photoRatio));
                            update(camera);
                            fill[0].run();
                        });
                row(box, "Aspect ratio", values(ratios), camera.photoRatio, CameraControls::ratioName,
                        v -> send.accept(CameraSettings.photoFormat(camera.photoSize, v)));
            }
            int[] kinds = {1, 0, 2};
            // The merge is made from JPEGs and saved as one, so there is no file type to choose for it.
            if (camera.photoStorageChoices.length > 0 && hdrShots == 0) {
                row(box, "File type", kinds, camera.photoStorage, CameraControls::storageName,
                        v -> send.accept(CameraSettings.photoStorage(v)));
            }
            row(box, "Timer", CameraSettings.PHOTO_TIMERS, camera.photoTimer, CameraControls::timerName,
                    v -> send.accept(CameraSettings.photoTimer(v)));
            if (hdrShots > 0) {
                row(box, "Shots to merge", new int[] {5, 6, 7, 8}, hdrShots, String::valueOf, v -> {
                    HdrCapture.setShots(context, v);
                    update(camera);
                    fill[0].run();
                });
                if (!HdrCapture.custom(context)) {
                    row(box, "Step between shots", new int[] {1, 2, 3, 4}, HdrCapture.halfStops(context),
                            v -> (v % 2 == 0 ? String.valueOf(v / 2) : String.valueOf(v / 2f)) + " EV", v -> {
                                HdrCapture.setHalfStops(context, v);
                                fill[0].run();
                            });
                }
                int[] offered = camera.isoChoices.length > 1 ? camera.isoChoices : CameraSettings.DEFAULT_ISOS;
                if (!HdrCapture.custom(context)) {
                    row(box, "ISO, locked for every shot",
                        java.util.Arrays.stream(offered).filter(index -> index >= HdrCapture.LOWEST_ISO).toArray(),
                        HdrCapture.iso(context), CameraSettings::isoLabel, v -> {
                            HdrCapture.setIso(context, v);
                            update(camera);
                            fill[0].run();
                        }, true);
                }
                row(box, HdrCapture.custom(context) ? "Show shot 1 settings in live view" : "Use this ISO in live view",
                        new int[] {1, 0}, HdrCapture.live(context) ? 1 : 0, v -> v == 1 ? "On" : "Off", v -> {
                            HdrCapture.setLive(context, v == 1);
                            fill[0].run();
                        });
                TextView advanced = stepChip(HdrCapture.custom(context)
                        ? "Advanced: ISO and shutter per shot · On  ›" : "Advanced: ISO and shutter per shot  ›",
                        v -> openShots());
                LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
                wide.topMargin = dp(12);
                box.addView(advanced, wide);
                note(box, "With this off, the live view keeps its own exposure and the ISO applies to HDR shots.");
                note(box, "Only the shutter changes between shots. ISO 100 has the least grain; raise it if the shutter "
                        + "would be too slow. Use a tripod.");
            } else {
                note(box, "RAW files can be graded in the gallery and saved as JPEG.");
            }
        };
        fill[0].run();
        showLive(box, fill[0], () -> camera.photoSize + "/" + camera.photoRatio + "/" + camera.photoStorage + "/" + camera.photoTimer
                + "/" + camera.photoSizeChoices.length + "/" + camera.photoStorageChoices.length);
    }

    /** ISO and shutter for each shot of Manual HDR. */
    private void openShots() {
        LinearLayout box = panelBox("Each shot");
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            box.removeViews(1, box.getChildCount() - 1);
            boolean custom = HdrCapture.custom(context);
            row(box, "Exposure", new int[] {0, 1}, custom ? 1 : 0, v -> v == 0 ? "Automatic" : "My own values", v -> {
                HdrCapture.setCustom(context, v == 1);
                update(camera);
                fill[0].run();
            });
            if (!custom) {
                note(box, "The app keeps your ISO and picks a shutter for each shot.");
                return;
            }
            int shots = HdrCapture.shots(context);
            int[][] own = HdrCapture.own(context, shots, camera);
            int[] isos = java.util.Arrays.stream(camera.isoChoices.length > 1
                    ? camera.isoChoices : CameraSettings.DEFAULT_ISOS)
                    .filter(index -> index >= HdrCapture.LOWEST_ISO).sorted().toArray();
            // Slowest first, so that "+" is brighter for the shutter as it is for the ISO.
            int[] slowFirst = HdrCapture.shutters(camera).clone();
            java.util.Arrays.sort(slowFirst);
            int[] shutters = new int[slowFirst.length];
            for (int i = 0; i < shutters.length; i++) {
                shutters[i] = slowFirst[shutters.length - 1 - i];
            }
            for (int i = 0; i < shots; i++) {
                int shot = i;
                int[] now = own[i];
                TextView name = new TextView(context);
                name.setText(i == 0 ? "Shot 1 · sets the brightness" : "Shot " + (i + 1));
                name.setTextSize(13);
                name.setTextColor(0xFFFFFFFF);
                name.setPadding(0, dp(14), 0, dp(4));
                box.addView(name);
                stepper(box, "ISO", CameraSettings.isoLabel(now[0]), isos, now[0], v -> {
                    HdrCapture.setOwn(context, shot, v, now[1]);
                    update(camera);
                    fill[0].run();
                });
                stepper(box, "Shutter", "1/" + now[1], shutters, now[1], v -> {
                    HdrCapture.setOwn(context, shot, now[0], v);
                    update(camera);
                    fill[0].run();
                });
                if (i > 0 && light(now) >= light(own[0])) {
                    note(box, "Not darker than shot 1, so it will not be used.");
                    ((TextView) box.getChildAt(box.getChildCount() - 1)).setTextColor(0xFFFFB300);
                }
            }
            note(box, "Make each shot darker than shot 1 to hold the bright parts.");
            TextView reset = stepChip("Reset to default values", v -> {
                HdrCapture.resetOwn(context);
                update(camera);
                fill[0].run();
            });
            LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
            wide.topMargin = dp(10);
            box.addView(reset, wide);
        };
        fill[0].run();
        showLive(box, fill[0], () -> camera.shutterChoices.length + "/" + camera.isoChoices.length);
    }

    private static double light(int[] isoAndShutter) {
        return (100 << isoAndShutter[0] - HdrCapture.LOWEST_ISO) / (double) isoAndShutter[1];
    }

    /** A name, then the value between a "−" and a "+" that move along the choices. */
    private void stepper(LinearLayout box, String title, String shown, int[] choices, int current,
            IntConsumer chosen) {
        int found = 0;
        for (int i = 0; i < choices.length; i++) {
            if (choices[i] == current) {
                found = i;
            }
        }
        int at = found;
        LinearLayout line = new LinearLayout(context);
        line.setGravity(android.view.Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(3), 0, dp(3));
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(12);
        name.setTextColor(0xB3FFFFFF);
        line.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView less = stepChip("−", v -> chosen.accept(choices[Math.max(0, at - 1)]));
        less.setContentDescription(title + " darker");
        line.addView(less, new LinearLayout.LayoutParams(dp(44), dp(36)));
        TextView value = new TextView(context);
        value.setText(shown);
        value.setTextSize(14);
        value.setTextColor(0xFFFFFFFF);
        value.setGravity(android.view.Gravity.CENTER);
        line.addView(value, new LinearLayout.LayoutParams(dp(68), dp(36)));
        TextView more = stepChip("+", v -> chosen.accept(choices[Math.min(choices.length - 1, at + 1)]));
        more.setContentDescription(title + " brighter");
        line.addView(more, new LinearLayout.LayoutParams(dp(44), dp(36)));
        box.addView(line);
    }

    private TextView stepChip(String text, View.OnClickListener tap) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(14);
        chip.setTextColor(0xFFFFFFFF);
        chip.setGravity(android.view.Gravity.CENTER);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(18));
        shape.setColor(0x26FFFFFF);
        chip.setBackground(shape);
        chip.setOnClickListener(tap);
        return chip;
    }

    private static int[] values(java.util.Collection<Integer> from) {
        int[] out = new int[from.size()];
        int i = 0;
        for (int value : from) {
            out[i++] = value;
        }
        return out;
    }

    private static int gimbalFollow = -1;
    private static int gimbalSpeed = -1;

    private void openGimbal() {
        LinearLayout box = panelBox("Gimbal");
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            box.removeViews(1, box.getChildCount() - 1);
            String[] names = CameraSettings.GIMBAL_ACTIONS;
            row(box, "Move", new int[] {0, 1}, -1, v -> names[v], this::gimbal);
            row(box, "Follow mode", new int[] {2, 3, 4, 5}, gimbalFollow, v -> names[v], v -> {
                gimbalFollow = v;
                gimbal(v);
                fill[0].run();
            });
            row(box, "Speed", new int[] {6, 7, 8}, gimbalSpeed, v -> {
                String word = names[v].replace("Speed: ", "");
                return Character.toUpperCase(word.charAt(0)) + word.substring(1);
            }, v -> {
                gimbalSpeed = v;
                gimbal(v);
                fill[0].run();
            });
            row(box, "Selfie flip", new int[] {1, 0}, camera.selfieFlip, v -> v == 1 ? "On" : "Off", v -> {
                gimbal(v == 1 ? 9 : 10);
                send.accept(CameraSettings.readParam(0x38));
            });
            note(box, "The camera does not report follow mode or speed, so those show what was last set here.");
        };
        fill[0].run();
        showLive(box, fill[0], () -> "" + camera.selfieFlip);
    }

    /** Sets the follow mode and speed, as the gimbal panel would. */
    void setGimbal(int follow, int speed) {
        gimbalFollow = follow;
        gimbal(follow);
        gimbalSpeed = speed;
        gimbal(speed);
    }

    private void gimbal(int action) {
        for (DumlFrame frame : CameraSettings.gimbalAction(action)) {
            send.accept(frame);
        }
    }

    private static final int[] audioSet = {-1, -1, -1, -1};

    private void openAudio() {
        LinearLayout box = panelBox("Audio");
        String[][] groups = {{"Channel", "0", "1", "2"}, {"Wind noise reduction", "3", "4"},
            {"Directional audio", "5", "6", "7"}, {"Vocal boost", "8", "9"}};
        Runnable[] fill = new Runnable[1];
        fill[0] = () -> {
            box.removeViews(1, box.getChildCount() - 1);
            for (int g = 0; g < groups.length; g++) {
                int group = g;
                int[] values = new int[groups[g].length - 1];
                for (int i = 0; i < values.length; i++) {
                    values[i] = Integer.parseInt(groups[g][i + 1]);
                }
                row(box, groups[g][0], values, audioSet[g], v -> {
                    String name = CameraSettings.AUDIO_ACTIONS[v];
                    return name.substring(name.indexOf(": ") + 2);
                }, v -> {
                    DumlFrame frame = CameraSettings.audioAction(v, camera.audioDsp);
                    if (frame == null) {
                        Toast.makeText(context, "The camera has not reported its audio settings yet",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    send.accept(frame);
                    send.accept(CameraSettings.readAudioDsp());
                    audioSet[group] = v;
                    fill[0].run();
                });
            }
            note(box, "Highlighted values are what was last set here.");
        };
        fill[0].run();
        present(new AlertDialog.Builder(context).setView(scroll(box)).setPositiveButton("Close", null));
    }

    private LinearLayout panelBox(String title) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(14), dp(16), dp(4));
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(17);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setTextColor(0xFFFFFFFF);
        box.addView(name);
        return box;
    }

    private View scroll(View inside) {
        android.widget.ScrollView scroll = new android.widget.ScrollView(context);
        scroll.addView(inside);
        return scroll;
    }

    /** Shows the panel and redraws it when the camera's answer, described by {@code state}, changes. */
    private void showLive(LinearLayout box, Runnable fill, java.util.function.Supplier<String> state) {
        String[] last = {state.get()};
        Runnable watch = () -> {
            String now = state.get();
            if (!now.equals(last[0])) {
                last[0] = now;
                fill.run();
            }
        };
        present(new AlertDialog.Builder(context).setView(scroll(box)).setPositiveButton("Close", null), () -> {
            if (refresher == watch) {
                refresher = null;
            }
        });
        refresher = watch;
    }

    private static final int WRAP_UP_TO = 8;

    private void note(LinearLayout box, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(11);
        view.setTextColor(0x80FFFFFF);
        view.setPadding(0, dp(10), 0, 0);
        box.addView(view);
    }

    /**
     * A named set of values with the current one in amber. A short set wraps onto as many lines as it needs,
     * so no choice is ever cut off; a long scale stays on one swipeable line, scrolled to the current value.
     */
    private void row(LinearLayout box, String title, int[] values, int current, IntFunction<String> label,
            IntConsumer chosen) {
        row(box, title, values, current, label, chosen, values.length <= WRAP_UP_TO);
    }

    private void row(LinearLayout box, String title, int[] values, int current, IntFunction<String> label,
            IntConsumer chosen, boolean wraps) {
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(12);
        name.setTextColor(0xB3FFFFFF);
        name.setPadding(0, dp(10), 0, dp(2));
        box.addView(name);
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(context);
        strip.setHorizontalScrollBarEnabled(false);
        ViewGroup chips = wraps ? new WrapLayout(context, dp(6)) : new LinearLayout(context);
        View[] marked = new View[1];
        for (int value : values) {
            TextView chip = new TextView(context);
            chip.setText(label.apply(value));
            chip.setTextSize(14);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setMinWidth(dp(48));
            chip.setPadding(dp(12), 0, dp(12), 0);
            chip.setTextColor(value == current ? 0xFF000000 : 0xFFFFFFFF);
            android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
            shape.setCornerRadius(dp(18));
            shape.setColor(value == current ? 0xFFFFB300 : 0x26FFFFFF);
            chip.setBackground(shape);
            chip.setOnClickListener(v -> chosen.accept(value));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(36));
            size.setMarginEnd(dp(6));
            chips.addView(chip, wraps ? new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)) : size);
            if (value == current) {
                marked[0] = chip;
            }
        }
        if (wraps) {
            box.addView(chips);
            return;
        }
        strip.addView(chips);
        box.addView(strip);
        if (marked[0] != null) {
            strip.post(() -> strip.scrollTo(marked[0].getLeft() - strip.getWidth() / 2 + marked[0].getWidth() / 2, 0));
        }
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
        View head = heading(title, demo);
        if (demo[0] != null) {
            demo[0].show(title, checked >= 0 ? labels[checked] : "", Math.max(0, checked), values.length);
        }
        present(new AlertDialog.Builder(context)
                .setCustomTitle(head)
                .setSingleChoiceItems(compact(labels), checked, (dialog, which) -> {
                    if (demo[0] != null) {
                        demo[0].show(title, labels[which], which, values.length);
                    }
                    chosen.accept(values[which]);
                })
                .setNegativeButton("Close", null));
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
    @android.annotation.SuppressLint("AppCompatCustomView")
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
