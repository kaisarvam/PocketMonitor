package com.pocketmonitor.app.protocol;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The parts of the camera's status pushes the app shows. Unknown values are -1 and unknown lists
 * are empty. Ported from OpenCine's CameraStatus+DJIWire.swift and CamCap+DJIWire.swift.
 */
public final class CameraStatus {
    public boolean recording;
    public int elapsedSeconds;
    public int battery = -1;
    /** Current is flowing into the camera's battery. */
    public boolean charging;
    public int storageFreeMb = -1;

    public int exposureMode = -1;
    public int isoIndex = -1;
    public int iso = -1;
    public int shutter = -1; // 1/N
    public int evThirds = Integer.MIN_VALUE;
    public int whiteBalanceMode = -1;
    public int kelvin = -1;
    public int tint;
    public int resolution = -1;
    public int frameRate = -1;
    public int colorMode = -1;
    public int focusMode = -1;
    /** The camera's own PRO switch: 1 on, 0 off, -1 not reported yet. */
    public int proMode = -1;
    /** Gimbal angles in degrees, or NaN until the camera reports them. */
    public float pan = Float.NaN;
    public float tilt = Float.NaN;
    /** Raw gimbal yaw in degrees; beyond +-90 the camera looks back at the user. */
    public float yawRaw = Float.NaN;
    public float roll = Float.NaN;
    /** Continuous-focus priority (0-3) and selfie flip (0/1), or -1 until read. */
    public int subjectPriority = -1;
    public int selfieFlip = -1;
    public int shootingMode = -1;
    /** Lens position; 217 per 1× of zoom. */
    public int zoomLens = -1;
    /** Photo settings as the camera reports them, and what it offers; -1 and empty until it does. */
    public int photoSize = -1;
    public int photoRatio = -1;
    public int photoStorage = -1;
    /** The set countdown in milliseconds, and the seconds left of one that is running. */
    public int photoTimer;
    public int photoCountdown;
    /** Each entry is {@code size << 8 | ratio}. */
    public int[] photoSizeChoices = {};
    public int[] photoStorageChoices = {};

    /** What the camera says it accepts right now. */
    public int[] isoChoices = {};
    public int[] shutterChoices = {};
    /** Each entry is {@code resolution << 8 | frameRate}. */
    public int[] formatChoices = {};
    public int[] colorChoices = {};
    /** The camera's 62 bytes of glamour settings; empty until read. */
    public byte[] glamour = {};
    /** The camera's 26-byte audio settings blob; empty until read. */
    public byte[] audioDsp = {};

    /** True if the frame changed anything. */
    public boolean apply(DumlFrame frame) {
        byte[] p = frame.payload;
        CameraStatus before = copy();
        if (frame.key() == 0x0280 && p.length >= 13) {
            recording = (p[0] & 0x80) != 0;
            long free = u32(p, 9);
            if (free <= 50_000_000) {
                storageFreeMb = (int) free;
            }
            if (p.length >= 58) {
                shootingMode = p[57] & 0xFF;
            }
            if (p.length >= 31) {
                elapsedSeconds = Datalink.u16(p, 29);
            }
        } else if (frame.key() == 0x0D02 && p.length >= 21) {
            int percent = p[20] & 0xFF;
            if (percent <= 100) {
                battery = percent;
            }
            // The current at 5, in mA, is positive while power flows into the battery. Not the flag further on:
            // a Pocket 4P taking 2 A reports 2 there.
            charging = (int) u32(p, 5) > 0;
        } else if (frame.key() == 0x028E && p.length == 6 + CameraSettings.GLAMOUR_LENGTH
                && p[0] == 0 && p[2] == 1 && p[3] == CameraSettings.GLAMOUR_ID && p[4] == 0
                && p[5] == CameraSettings.GLAMOUR_LENGTH) {
            glamour = Arrays.copyOfRange(p, 6, p.length);
        } else if (frame.key() == 0x028E && p.length >= 7 && p[0] == 0 && p[2] == 1 && p[4] == 0
                && (p[3] == 0x3B && p[5] == 2 && p.length >= 8 || p[3] == 0x38 && p[5] == 1)) {
            if (p[3] == 0x3B) {
                subjectPriority = p[7];
            } else {
                selfieFlip = p[6];
            }
        } else if (frame.key() == 0x02A0 && p.length == 1 + CameraSettings.AUDIO_DSP_LENGTH && p[0] == 0) {
            audioDsp = Arrays.copyOfRange(p, 1, p.length);
        } else if (frame.key() == 0x0405 && p.length == 50) {
            // Yaw is little-endian tenths of a degree at 4; display pitch is at 20, looking up positive.
            float yaw = (short) ((p[4] & 0xFF) | (p[5] << 8)) / 10f;
            yawRaw = yaw;
            // The head turns from -48 (left) through 0 (facing away from you) to 225 (right); the camera
            // reports 180..225 as -180..-135, so unwrap those onto the end of the arc.
            // Readings in the gap beyond the stops (-135..-48) belong to the nearer end, never the far one.
            float unwrapped = yaw < -91.5f ? yaw + 360 : yaw;
            // Kept to the tenth of a degree the camera sends, so a path is followed from where the head really is.
            float newPan = Math.round(Math.max(-48f, Math.min(225f, unwrapped)) * 10) / 10f;
            float newRoll = Math.round((short) ((p[2] & 0xFF) | (p[3] << 8)) / 10f);
            float newTilt = -(short) ((p[20] & 0xFF) | (p[21] << 8)) / 10f;
            boolean changed = newPan != pan || newTilt != tilt || newRoll != roll;
            roll = newRoll;
            pan = newPan;
            tilt = newTilt;
            return changed;
        } else if (frame.key() == 0x0099) {
            applyPush(p);
        }
        return !sameAs(before);
    }

    /** {@code 02 06 … name_len@13 | name@15 | 00×6 | value_len | value}. */
    private void applyPush(byte[] p) {
        if (p.length < 24 || p[0] != 2 || p[1] != 6) {
            return;
        }
        int nameLength = Datalink.u16(p, 13);
        int lengthAt = 15 + nameLength + 6;
        if (nameLength <= 0 || nameLength >= 80 || lengthAt + 2 > p.length) {
            return;
        }
        int valueLength = Datalink.u16(p, lengthAt);
        if (lengthAt + 2 + valueLength > p.length) {
            return;
        }
        String name = new String(p, 15, nameLength, StandardCharsets.UTF_8);
        byte[] v = Arrays.copyOfRange(p, lengthAt + 2, lengthAt + 2 + valueLength);
        switch (name) {
            case "cam_expo_param":
                exposure(v);
                break;
            case "cam_video_param_v2":
                if (v.length >= 2) {
                    resolution = v[0] & 0xFF;
                    frameRate = v[1] & 0xFF;
                }
                break;
            case "cam_status":
                // Seen on a Pocket 4 Pro: byte 1 gains 0x04 when PRO is switched on.
                if (v.length > 1) {
                    proMode = (v[1] & 0x04) != 0 ? 1 : 0;
                }
                break;
            case "cam_lens_state":
                if (v.length >= 16) {
                    int lens = Datalink.u16(v, 14);
                    if (lens >= 100 && lens <= 4_200) {
                        zoomLens = lens;
                    }
                }
                // The low half is 1 or 2 for single and continuous; a Pocket 4P sends 5 and 6.
                if (v.length > 0) {
                    int mode = v[0] & 0x0F;
                    if (mode == 1 || mode == 5) {
                        focusMode = 1;
                    } else if (mode == 2 || mode == 6) {
                        focusMode = 2;
                    }
                }
                break;
            case "cam_photo_param":
                // size, ratio, -, file type, -, -, -, timer seconds16, timer millis16, seconds left, -.
                // All zero outside the photo modes.
                if (v.length >= 12 && v[1] != 0) {
                    photoSize = v[0] & 0xFF;
                    photoRatio = v[1] & 0xFF;
                    photoStorage = v[3] & 0xFF;
                    photoTimer = Datalink.u16(v, 7) * 1000 + Datalink.u16(v, 9);
                    photoCountdown = v[11] & 0xFF;
                }
                break;
            case "camcap_photo_size":
                // 01 len16, count, then four bytes each: size, ratio, 0, 0.
                if (v.length >= 4 && v[0] == 1 && v.length >= 4 + 4 * (v[3] & 0xFF)) {
                    int[] sizes = new int[v[3] & 0xFF];
                    for (int i = 0; i < sizes.length; i++) {
                        sizes[i] = (v[4 + 4 * i] & 0xFF) << 8 | v[5 + 4 * i] & 0xFF;
                    }
                    photoSizeChoices = sizes;
                }
                break;
            case "camcap_photo_storage_format":
                if (v.length >= 4 && v[0] == 1 && v.length >= 4 + (v[3] & 0xFF)) {
                    int[] kinds = new int[v[3] & 0xFF];
                    for (int i = 0; i < kinds.length; i++) {
                        kinds[i] = v[4 + i] & 0xFF;
                    }
                    photoStorageChoices = kinds;
                }
                break;
            case "camcap_color_mode":
                byte[] colors = capability(v);
                if (colors.length > 1 && colors.length >= 1 + (colors[0] & 0xFF)) {
                    int[] choices = new int[colors[0] & 0xFF];
                    for (int i = 0; i < choices.length; i++) {
                        choices[i] = colors[1 + i] & 0xFF;
                    }
                    colorChoices = choices;
                }
                break;
            case "cam_image_effect":
                if (v.length > 2) {
                    colorMode = v[2] & 0xFF;
                }
                if (v.length >= 9) {
                    whiteBalanceMode = v[4] & 0xFF;
                    int k = Datalink.u16(v, 5) * 100;
                    if (k >= 2_000 && k <= 10_000) {
                        kelvin = k;
                    }
                    tint = (short) Datalink.u16(v, 7);
                }
                break;
            case "cam_record_time":
                if (v.length >= 4 && u32(v, 0) <= 86_400) {
                    elapsedSeconds = (int) u32(v, 0);
                }
                break;
            case "camcap_iso":
                int[] isos = isoTable(v);
                if (isos.length > 0) {
                    isoChoices = isos;
                }
                break;
            case "camcap_shutter":
                int[] shutters = shutterTable(v);
                if (shutters.length > 0) {
                    shutterChoices = shutters;
                }
                break;
            case "camcap_video_format":
                int[] formats = formatTable(v);
                if (formats.length > 0) {
                    formatChoices = formats;
                }
                break;
            default:
                break;
        }
    }

    private void exposure(byte[] v) {
        if (v.length < 8) {
            return;
        }
        exposureMode = v[7] & 0xFF;
        isoIndex = v[5] & 0xFF;
        int third = (v[6] & 0xFF) - 0x10;
        if (third >= -9 && third <= 9) {
            evThirds = third;
        }
        // Auto reports the applied shutter at 20..22; 2..3 keeps the manual setting.
        if (exposureMode == CameraSettings.AUTO) {
            shutter = v.length >= 23 && (v[21] & 0x80) != 0 && v[22] == 0
                    ? Datalink.u16(v, 20) & 0x7FFF : -1;
        } else {
            shutter = Datalink.u16(v, 2) & 0x7FFF;
        }
        if (v.length >= 18) {
            int value = Datalink.u16(v, 16);
            if (value >= 50) {
                iso = value;
            }
        }
    }

    /** The body of a capability blob: {@code 01 | length:u16 | body}. */
    private static byte[] capability(byte[] v) {
        if (v.length < 5 || v[0] != 1 || 3 + Datalink.u16(v, 1) > v.length) {
            return new byte[0];
        }
        return Arrays.copyOfRange(v, 3, 3 + Datalink.u16(v, 1));
    }

    private static int[] isoTable(byte[] v) {
        byte[] body = capability(v);
        if (body.length < 2 || body[0] != 0 || body.length < 2 + (body[1] & 0xFF)) {
            return new int[0];
        }
        int[] out = new int[body[1] & 0xFF];
        for (int i = 0; i < out.length; i++) {
            out[i] = body[2 + i] & 0xFF;
        }
        return out;
    }

    private static int[] shutterTable(byte[] v) {
        byte[] body = capability(v);
        if (body.length < 10 || body.length - 10 != (body[9] & 0xFF) * 3) {
            return new int[0];
        }
        List<Integer> out = new ArrayList<>();
        for (int i = 10; i + 2 < body.length; i += 3) {
            int raw = Datalink.u16(body, i);
            int denominator = raw & 0x7FFF;
            if ((raw & 0x8000) != 0 && denominator >= 1 && denominator <= 16_000
                    && !out.contains(denominator)) {
                out.add(denominator);
            }
        }
        return toArray(out);
    }

    private static int[] formatTable(byte[] v) {
        byte[] body = capability(v);
        List<Integer> out = new ArrayList<>();
        int count = body.length == 0 ? 0 : body[0] & 0xFF;
        for (int i = 0; i < count && 1 + i * 3 + 1 < body.length; i++) {
            int format = (body[1 + i * 3] & 0xFF) << 8 | body[2 + i * 3] & 0xFF;
            if (!out.contains(format)) {
                out.add(format);
            }
        }
        return toArray(out);
    }

    private static int[] toArray(List<Integer> list) {
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    public CameraStatus copy() {
        CameraStatus c = new CameraStatus();
        c.recording = recording;
        c.elapsedSeconds = elapsedSeconds;
        c.battery = battery;
        c.charging = charging;
        c.storageFreeMb = storageFreeMb;
        c.exposureMode = exposureMode;
        c.isoIndex = isoIndex;
        c.iso = iso;
        c.shutter = shutter;
        c.evThirds = evThirds;
        c.whiteBalanceMode = whiteBalanceMode;
        c.kelvin = kelvin;
        c.tint = tint;
        c.resolution = resolution;
        c.frameRate = frameRate;
        c.colorMode = colorMode;
        c.focusMode = focusMode;
        c.proMode = proMode;
        c.pan = pan;
        c.tilt = tilt;
        c.yawRaw = yawRaw;
        c.roll = roll;
        c.subjectPriority = subjectPriority;
        c.selfieFlip = selfieFlip;
        c.shootingMode = shootingMode;
        c.zoomLens = zoomLens;
        c.colorChoices = colorChoices;
        c.photoSize = photoSize;
        c.photoRatio = photoRatio;
        c.photoStorage = photoStorage;
        c.photoTimer = photoTimer;
        c.photoCountdown = photoCountdown;
        c.photoSizeChoices = photoSizeChoices;
        c.photoStorageChoices = photoStorageChoices;
        c.glamour = glamour;
        c.audioDsp = audioDsp;
        c.isoChoices = isoChoices; // arrays are replaced, never modified
        c.shutterChoices = shutterChoices;
        c.formatChoices = formatChoices;
        return c;
    }

    private boolean sameAs(CameraStatus o) {
        return recording == o.recording && elapsedSeconds == o.elapsedSeconds
                && battery == o.battery && charging == o.charging && storageFreeMb == o.storageFreeMb
                && exposureMode == o.exposureMode && isoIndex == o.isoIndex && iso == o.iso
                && shutter == o.shutter && evThirds == o.evThirds
                && whiteBalanceMode == o.whiteBalanceMode && kelvin == o.kelvin
                && tint == o.tint && resolution == o.resolution && frameRate == o.frameRate
                && colorMode == o.colorMode && focusMode == o.focusMode
                && shootingMode == o.shootingMode && proMode == o.proMode && Float.compare(pan, o.pan) == 0
                && Float.compare(tilt, o.tilt) == 0
                && Float.compare(roll, o.roll) == 0
                && subjectPriority == o.subjectPriority && selfieFlip == o.selfieFlip && zoomLens == o.zoomLens
                && Arrays.equals(colorChoices, o.colorChoices)
                && photoSize == o.photoSize && photoRatio == o.photoRatio && photoStorage == o.photoStorage
                && photoTimer == o.photoTimer && photoCountdown == o.photoCountdown
                && Arrays.equals(photoSizeChoices, o.photoSizeChoices)
                && Arrays.equals(photoStorageChoices, o.photoStorageChoices)
                && Arrays.equals(glamour, o.glamour)
                && Arrays.equals(audioDsp, o.audioDsp)
                && Arrays.equals(isoChoices, o.isoChoices)
                && Arrays.equals(shutterChoices, o.shutterChoices)
                && Arrays.equals(formatChoices, o.formatChoices);
    }

    private static long u32(byte[] p, int at) {
        return Datalink.u16(p, at) | (long) Datalink.u16(p, at + 2) << 16;
    }
}
