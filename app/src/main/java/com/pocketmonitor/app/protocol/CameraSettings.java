package com.pocketmonitor.app.protocol;

import java.util.Locale;
import java.util.Map;

/** Setting commands and their labels. Ported from OpenCine's Commands.swift. */
public final class CameraSettings {
    public static final int AUTO = 0x01;
    public static final int MANUAL = 0x04;
    public static final int WB_AUTO = 0x00;
    public static final int WB_CUSTOM = 0x06;

    /** Used when the camera has not published its own list. */
    public static final int[] DEFAULT_SHUTTERS = {
        8000, 6400, 4000, 3200, 2000, 1600, 1000, 800, 500, 400, 250, 200,
        125, 120, 100, 60, 50, 48, 40, 30, 25, 24};
    public static final int[] DEFAULT_ISOS = {0x00, 3, 4, 5, 6, 7, 8, 9, 10, 11};

    private static final Map<Integer, String> RESOLUTIONS = Map.ofEntries(
            Map.entry(0x0A, "1080p"), Map.entry(0x0C, "1080p 4:3"), Map.entry(0x10, "4K"),
            Map.entry(0x2D, "2.7K"), Map.entry(0x42, "1080p 9:16"),
            Map.entry(0x43, "2.7K 9:16"), Map.entry(0x5F, "2.7K 4:3"),
            Map.entry(0x67, "4K 4:3"), Map.entry(0x69, "1080p 1:1"),
            Map.entry(0x6A, "2160p 1:1"), Map.entry(0x6B, "3K 1:1"),
            Map.entry(0x6C, "3K 9:16"), Map.entry(0x7D, "4K 1:1"));
    private static final Map<Integer, Integer> FRAME_RATES = Map.ofEntries(
            Map.entry(0x01, 24), Map.entry(0x02, 25), Map.entry(0x03, 30), Map.entry(0x04, 48),
            Map.entry(0x05, 50), Map.entry(0x06, 60), Map.entry(0x07, 120),
            Map.entry(0x08, 240), Map.entry(0x0A, 100), Map.entry(0x0B, 96),
            Map.entry(0x13, 200), Map.entry(0x1D, 15));

    private CameraSettings() {}

    public static DumlFrame exposureMode(int mode) {
        return camera(0x1E, mode, 0);
    }

    public static DumlFrame iso(int index) {
        return camera(0x2A, index);
    }

    public static DumlFrame shutter(int denominator) {
        int encoded = denominator | 0x8000;
        return camera(0x28, 1, encoded, encoded >> 8, 0, 0, 0, 0x40);
    }

    public static DumlFrame exposureCompensation(int thirds) {
        return camera(0x2E, 0x10 + thirds);
    }

    /** {@code kelvin} is ignored in auto; the camera's tint is kept either way. */
    public static DumlFrame whiteBalance(int mode, int kelvin, int tint) {
        int hundreds = mode == WB_AUTO ? 0 : kelvin / 100;
        return camera(0x2C, mode, hundreds, hundreds >> 8, tint, tint >> 8);
    }

    public static DumlFrame videoFormat(int format, int mode) {
        // Slow motion marks its high frame rates in the trailer.
        int rate = format & 0xFF;
        int trailer = mode != MODE_SLOW_MOTION ? 0
                : rate == 0x08 ? 0x08 : rate == 0x07 || rate == 0x0A || rate == 0x13 ? 0x04 : 0;
        return camera(0x18, format >> 8, format, 0, trailer, 0);
    }

    static final int GLAMOUR_ID = 0x39;
    static final int GLAMOUR_LENGTH = 62;
    /** The byte that switches every glamour effect off (0) or on (1). */
    private static final int GLAMOUR_SWITCH = 5;

    public static DumlFrame readGlamour() {
        return camera(0x8E, 0x00, 0x01, GLAMOUR_ID, 0x00);
    }

    /** Writes back the camera's own strengths with only the on/off switch changed. */
    public static DumlFrame glamour(byte[] current, boolean on) {
        byte[] payload = new byte[5 + GLAMOUR_LENGTH];
        payload[0] = 1;
        payload[1] = 1;
        payload[2] = GLAMOUR_ID;
        payload[4] = GLAMOUR_LENGTH;
        System.arraycopy(current, 0, payload, 5, GLAMOUR_LENGTH);
        payload[5 + GLAMOUR_SWITCH] = (byte) (on ? 1 : 0);
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, 0x02, 0x8E, payload);
    }

    /** Entry {@code id} (0 = on/off, 1..14 = effect levels 0..100) of the 62-byte glamour block. */
    public static int glamourEntry(byte[] glamour, int id) {
        int at = 2 + id * 4 + 3;
        return glamour.length > at ? glamour[at] & 0xFF : -1;
    }

    /** Writes the whole block back with one entry changed. */
    public static DumlFrame glamourEntry(byte[] current, int id, int value) {
        byte[] payload = new byte[5 + GLAMOUR_LENGTH];
        payload[0] = 1;
        payload[1] = 1;
        payload[2] = GLAMOUR_ID;
        payload[4] = GLAMOUR_LENGTH;
        System.arraycopy(current, 0, payload, 5, GLAMOUR_LENGTH);
        payload[5 + 2 + id * 4 + 3] = (byte) value;
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, 0x02, 0x8E, payload);
    }

    public static boolean glamourOn(byte[] glamour) {
        return glamour.length > GLAMOUR_SWITCH && glamour[GLAMOUR_SWITCH] != 0;
    }

    public static final String[] GIMBAL_ACTIONS = {"Recenter", "Turn to face / away",
        "Follow", "Tilt locked", "FPV", "Direction lock",
        "Speed: fast", "Speed: default", "Speed: slow", "Selfie flip: On", "Selfie flip: Off"};
    public static final String[] AUDIO_CHANNELS = {"Stereo", "Mono", "Spatial"};
    /** Entries of the audio menu, in order; see {@link #audioAction}. */
    public static final String[] AUDIO_ACTIONS = {"Channel: Stereo", "Channel: Mono", "Channel: Spatial",
        "Wind noise reduction: On", "Wind noise reduction: Off",
        "Directional audio: All", "Directional audio: Front", "Directional audio: Front and back",
        "Vocal boost: On", "Vocal boost: Off"};
    public static final String[] SUBJECT_PRIORITY = {"Default", "Product showcase", "Subject lock",
        "Registered subject priority"};
    public static final int AUDIO_DSP_LENGTH = 26;
    /** The byte of the audio-DSP blob that holds wind reduction and directional audio. */
    private static final int AUDIO_BYTE = 2;
    private static final int[] AUDIO_BYTE_VALUES = {0x1A, 0x18, 0xDA, 0x3A, 0xBA};

    public static DumlFrame readParam(int pid) {
        return camera(0x8E, 0x00, 0x01, pid & 0xFF, pid >> 8);
    }

    public static DumlFrame readAudioDsp() {
        return camera(0xA0);
    }

    /**
     * What an {@link #AUDIO_ACTIONS} entry sends, or null when it needs the camera's current audio
     * blob and it has not been read yet. Wind and directional share one byte of that blob.
     */
    public static DumlFrame audioAction(int action, byte[] dsp) {
        if (action < 3) {
            return audioChannel(action);
        }
        if (action >= 8) {
            return camera(0x8E, 1, 1, 0x4C, 0, 1, action == 8 ? 1 : 0);
        }
        if (dsp.length != AUDIO_DSP_LENGTH) {
            return null;
        }
        byte[] blob = dsp.clone();
        blob[AUDIO_BYTE] = (byte) AUDIO_BYTE_VALUES[action - 3];
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, 0x02, 0x9F, blob);
    }

    /** Focus tracking sub-mode of continuous autofocus (param 0x003B, value "01 mode"). */
    public static DumlFrame subjectPriority(int choice) {
        return camera(0x8E, 1, 1, 0x3B, 0, 2, 1, choice);
    }

    public static DumlFrame selfieFlip(boolean on) {
        return camera(0x8E, 1, 1, 0x38, 0, 1, on ? 1 : 0);
    }
    private static final int[] AUDIO_VALUES = {2, 1, 3};

    /** The commands for one entry of {@link #GIMBAL_ACTIONS}, in order. */
    public static DumlFrame[] gimbalAction(int action) {
        switch (action) {
            case 0: return new DumlFrame[] {gimbal(0x4C, 0xFE, 0x08)};
            case 1: return new DumlFrame[] {gimbal(0x4C, 0xFE, 0x09)};
            case 2: return new DumlFrame[] {gimbal(0x4C, 0x02, 0x08), gimbal(0x50, 0, 4, 1, 0)};
            case 3: return new DumlFrame[] {gimbal(0x4C, 0x02, 0x08), gimbal(0x50, 0, 4, 1, 1)};
            case 4: return new DumlFrame[] {gimbal(0x4C, 0x01, 0x08)};
            case 5: return new DumlFrame[] {gimbal(0x4C, 0x00, 0x08)};
            case 9: return new DumlFrame[] {selfieFlip(true)};
            case 10: return new DumlFrame[] {selfieFlip(false)};
            default: return new DumlFrame[] {gimbal(0x50, 0, 5, 1, action - 6)};
        }
    }

    public static DumlFrame audioChannel(int choice) {
        return camera(0x8E, 1, 1, 0x20, 0, 1, AUDIO_VALUES[choice]);
    }

    private static DumlFrame gimbal(int command, int... values) {
        byte[] payload = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            payload[i] = (byte) values[i];
        }
        return new DumlFrame(0x02, 0x04, 0, Commands.FLAG_REQUEST, 0x04, command, payload);
    }

    public static final int MODE_SLOW_MOTION = 0x00;
    public static final int MODE_PHOTO = 0x17;
    public static final int MODE_LIVE_PHOTO = 0x4D;
    /**
     * The only mode values that may be sent: sweeping this command froze a camera of the same
     * family until its battery was pulled.
     */
    public static final int[] MODES = {0x01, MODE_PHOTO, MODE_LIVE_PHOTO, 0x28,
        MODE_SLOW_MOTION, 0x02, 0x0A};

    public static String modeLabel(int mode) {
        switch (mode) {
            case 0x01: return "Video";
            case 0x05:
            case MODE_PHOTO: return "Photo";
            case MODE_LIVE_PHOTO: return "Live Photo";
            case 0x28: return "Low-Light";
            case MODE_SLOW_MOTION: return "Slow Motion";
            case 0x02: return "Timelapse";
            case 0x0A: return "Hyperlapse";
            default: return "Mode " + mode;
        }
    }

    /** Plain Photo, under either number the camera uses for it; Live Photo has no size or timer choice. */
    public static boolean isStillPhoto(int mode) {
        return mode == MODE_PHOTO || mode == 0x05;
    }

    public static boolean isPhoto(int mode) {
        return mode == MODE_PHOTO || mode == MODE_LIVE_PHOTO || mode == 0x05;
    }

    public static DumlFrame shootingMode(int mode) {
        for (int allowed : MODES) {
            if (allowed == mode) {
                return camera(0xE1, mode);
            }
        }
        throw new IllegalArgumentException("unknown shooting mode " + mode);
    }

    public static final int PHOTO_STANDARD = 0x00;
    public static final int PHOTO_SUPER = 0x04;
    public static final int RATIO_16_9 = 0x01;
    public static final int RATIO_1_1 = 0x03;
    /** Countdown choices before the shutter, in milliseconds, as the camera's own apps offer them. */
    public static final int[] PHOTO_TIMERS = {0, 500, 1_000, 2_000, 3_000, 5_000, 10_000};

    public static DumlFrame photoFormat(int size, int ratio) {
        return camera(0x12, size, ratio);
    }

    /** 0 RAW, 1 JPEG, 2 both. */
    public static DumlFrame photoStorage(int kind) {
        return camera(0x16, kind);
    }

    public static DumlFrame photoTimer(int millis) {
        return camera(0x4A, 0, 1, millis / 1000, millis / 1000 >> 8, millis % 1000, millis % 1000 >> 8);
    }

    /** SuperPhoto has a shutter command of its own. */
    public static DumlFrame takePhoto(boolean superPhoto) {
        return camera(0x01, superPhoto ? 0x0F : 0x01);
    }

    public static DumlFrame cancelPhoto() {
        return camera(0x01, 0);
    }

    public static final int MAX_ZOOM = 18;
    private static final int LENS_1X = 217; // 3× is 651, 18× is 3906

    public static DumlFrame zoom(double factor) {
        int lens = (int) Math.round(LENS_1X * Math.max(1, Math.min(MAX_ZOOM, factor)));
        return camera(0xB8, 0x0A, 0x4E, lens, lens >> 8);
    }

    public static double zoomFactor(int lens) {
        return lens / (double) LENS_1X;
    }

    /**
     * The joystick: x right and y up, both -1..1. No reply is sent; repeat while held and finish
     * with the centre.
     */
    public static DumlFrame gimbalStick(double x, double y) {
        int tilt = axis(y);
        int pan = axis(x);
        byte[] payload = {(byte) tilt, (byte) (tilt >> 8), 0, 0, (byte) pan, (byte) (pan >> 8),
            0, (byte) 0x80, 0x22, 0};
        return new DumlFrame(0x02, 0x04, 0, 0x00, 0x04, 0x01, payload);
    }

    /**
     * The travel the app will use: a little inside the gimbal's mechanical stops (-48 to 225 across,
     * -44 to 70 up and down), where the motors would otherwise press and stutter.
     */
    public static final float PAN_LOW = -38;
    public static final float PAN_HIGH = 215;
    public static final float TILT_LOW = -36;
    public static final float TILT_HIGH = 62;

    /**
     * One timed move to an absolute pose: pan in the app's 0..225 scale (0 faces away from you), tilt in
     * degrees looking up. The camera takes {@code tenths} of a second to get there.
     */
    public static DumlFrame gimbalAngle(double toPan, double toTilt, int tenths) {
        // Every aimed move goes through here, so nothing can ask the motors to press past their range.
        double pan = Math.max(PAN_LOW, Math.min(PAN_HIGH, toPan));
        double tilt = Math.max(TILT_LOW, Math.min(TILT_HIGH, toTilt));
        double rawYaw = pan > 180 ? pan - 360 : pan;
        int yaw = (int) Math.round(rawYaw * 10);
        int pitch = (int) Math.round((180 - tilt) * 10);
        byte[] payload = {(byte) yaw, (byte) (yaw >> 8), 0, 0, (byte) pitch, (byte) (pitch >> 8),
            5, (byte) Math.max(1, Math.min(255, tenths))};
        return new DumlFrame(0x02, 0x04, 0, 0x00, 0x04, 0x14, payload);
    }

    /** Interrupts a timed move where the gimbal is. */
    public static DumlFrame gimbalStop() {
        return new DumlFrame(0x02, 0x04, 0, 0x00, 0x04, 0x14, new byte[] {0, 0, 0, 0, 0, 0, 4, 1});
    }

    private static int axis(double value) {
        // Squared response for fine control near the centre; 1024 is rest, 550 the full throw.
        double curved = Math.max(-1, Math.min(1, value));
        return (int) Math.round(1024 + curved * Math.abs(curved) * 550);
    }

    public static DumlFrame colorMode(int mode) {
        return camera(0x42, mode);
    }

    public static DumlFrame focusMode(int mode) {
        return camera(0x24, mode);
    }

    public static String colorLabel(int mode) {
        switch (mode) {
            case 0x3F: return "Normal";
            case 0x3D: return "Normal 10-bit";
            case 0x3C: return "HDR";
            case 0x17: return "D-Log";
            case 0x41: return "D-Log2";
            case 0x00: return "D-Log M";
            default: return "Color " + mode;
        }
    }

    public static String focusLabel(int mode) {
        return mode == 1 ? "Single" : "Continuous";
    }

    public static String isoLabel(int index) {
        if (index == 0) {
            return "Auto";
        }
        return index >= 3 && index <= 11 ? Integer.toString(100 << index - 3) : "?";
    }

    public static String evLabel(int thirds) {
        return thirds == 0 ? "0.0" : String.format(Locale.ROOT, "%+.1f", thirds / 3.0);
    }

    public static String formatLabel(int format) {
        String size = RESOLUTIONS.get(format >> 8);
        Integer fps = FRAME_RATES.get(format & 0xFF);
        return (size == null ? "Size " + (format >> 8) : size) + " · "
                + (fps == null ? "?" : fps.toString()) + " fps";
    }

    private static DumlFrame camera(int command, int... values) {
        byte[] payload = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            payload[i] = (byte) values[i];
        }
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, 0x02, command, payload);
    }
}
