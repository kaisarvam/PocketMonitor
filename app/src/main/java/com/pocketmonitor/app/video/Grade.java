package com.pocketmonitor.app.video;

/**
 * The main colour-grading sliders, each from -100 to +100 with 0 meaning "no change". The grade works on a
 * picture that is already in normal (Rec.709-looking) colour, so for log footage it comes after the log
 * conversion. It is baked into a 3D LUT, which means the live preview, the saved video and the saved photo all
 * get exactly the same result.
 */
public final class Grade {
    public static final int EXPOSURE = 0;
    public static final int CONTRAST = 1;
    public static final int HIGHLIGHTS = 2;
    public static final int SHADOWS = 3;
    public static final int WHITES = 4;
    public static final int BLACKS = 5;
    public static final int TEMPERATURE = 6;
    public static final int TINT = 7;
    public static final int SATURATION = 8;
    public static final int VIBRANCE = 9;
    public static final int COUNT = 10;
    public static final String[] NAMES = {"Exposure", "Contrast", "Highlights", "Shadows", "Whites", "Blacks",
            "Temperature", "Tint", "Saturation", "Vibrance"};

    private static final int BAKE_SIZE = 51;
    /** The colour mixer: eight colours, each with hue, saturation and luminance. */
    public static final int BANDS = 8;
    public static final String[] BAND_NAMES = {"Red", "Orange", "Yellow", "Green", "Aqua", "Blue", "Purple", "Magenta"};
    private static final float[] BAND_HUE = {0, 30, 60, 120, 180, 240, 275, 320};
    public static final int HUE = 0;
    public static final int SAT = 1;
    public static final int LUM = 2;
    /** The three tint ranges of the colour grading wheels. */
    public static final int SHADOW_RANGE = 0;
    public static final int MID_RANGE = 1;
    public static final int HIGHLIGHT_RANGE = 2;
    public static final String[] RANGE_NAMES = {"Shadows", "Midtones", "Highlights"};

    private final int[] value = new int[COUNT];

    /** One colour picked from the footage, with its own edits. */
    public static final int P_HUE = 0;
    public static final int P_SAT = 1;
    public static final int P_VIB = 2;
    public static final int P_LUM = 3;
    public static final int P_SHADOW = 4;
    public static final int P_RANGE = 5;
    public static final String[] PICK_NAMES = {"Hue", "Saturation", "Vibrance", "Brightness", "Shadows", "Range"};
    public static final int DEFAULT_RANGE = 40;

    private static final class Pick {
        float h0;
        float s0;
        float v0;
        int color;
        final int[] amount = {0, 0, 0, 0, 0, DEFAULT_RANGE};

        boolean active() {
            return amount[0] != 0 || amount[1] != 0 || amount[2] != 0 || amount[3] != 0 || amount[4] != 0;
        }
    }

    private final java.util.ArrayList<Pick> picks = new java.util.ArrayList<>();

    public int pickCount() {
        return picks.size();
    }

    /** Remembers a colour picked from the picture (red, green, blue in 0..1) and returns its number. */
    public int addPick(float[] rgb) {
        Pick p = new Pick();
        float max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        float delta = max - Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
        p.v0 = max;
        p.s0 = max <= 1e-4f ? 0f : delta / max;
        p.h0 = delta < 1e-4f ? 0f : hueOf(rgb, max, delta);
        p.color = 0xFF000000 | Math.round(Math.max(0f, Math.min(1f, rgb[0])) * 255) << 16
                | Math.round(Math.max(0f, Math.min(1f, rgb[1])) * 255) << 8
                | Math.round(Math.max(0f, Math.min(1f, rgb[2])) * 255);
        picks.add(p);
        return picks.size() - 1;
    }

    public void removePick(int index) {
        if (index >= 0 && index < picks.size()) {
            picks.remove(index);
        }
    }

    public int pickColor(int index) {
        return picks.get(index).color;
    }

    public int getPick(int index, int channel) {
        return picks.get(index).amount[channel];
    }

    public void setPick(int index, int channel, int amount) {
        int lo = channel == P_RANGE ? 0 : -100;
        picks.get(index).amount[channel] = Math.max(lo, Math.min(100, amount));
    }

    void write(java.io.DataOutput out) throws java.io.IOException {
        for (int v : value) {
            out.writeShort(v);
        }
        for (int[] band : mix) {
            for (int v : band) {
                out.writeShort(v);
            }
        }
        for (int i = 0; i < 3; i++) {
            out.writeShort(tintHue[i]);
            out.writeShort(tintSat[i]);
        }
        out.writeShort(balance);
        out.writeByte(picks.size());
        for (Pick p : picks) {
            out.writeFloat(p.h0);
            out.writeFloat(p.s0);
            out.writeFloat(p.v0);
            out.writeInt(p.color);
            for (int v : p.amount) {
                out.writeShort(v);
            }
        }
    }

    void read(java.io.DataInput in) throws java.io.IOException {
        for (int i = 0; i < COUNT; i++) {
            value[i] = in.readShort();
        }
        for (int[] band : mix) {
            for (int i = 0; i < band.length; i++) {
                band[i] = in.readShort();
            }
        }
        for (int i = 0; i < 3; i++) {
            tintHue[i] = in.readShort();
            tintSat[i] = in.readShort();
        }
        balance = in.readShort();
        picks.clear();
        for (int n = in.readByte(); n > 0; n--) {
            Pick p = new Pick();
            p.h0 = in.readFloat();
            p.s0 = in.readFloat();
            p.v0 = in.readFloat();
            p.color = in.readInt();
            for (int i = 0; i < p.amount.length; i++) {
                p.amount[i] = in.readShort();
            }
            picks.add(p);
        }
    }

    /** An independent copy, so a table can be baked on another thread while the sliders keep moving. */
    public Grade copy() {
        Grade g = new Grade();
        System.arraycopy(value, 0, g.value, 0, COUNT);
        for (int i = 0; i < BANDS; i++) {
            System.arraycopy(mix[i], 0, g.mix[i], 0, 3);
        }
        System.arraycopy(tintHue, 0, g.tintHue, 0, 3);
        System.arraycopy(tintSat, 0, g.tintSat, 0, 3);
        g.balance = balance;
        for (Pick p : picks) {
            Pick q = new Pick();
            q.h0 = p.h0;
            q.s0 = p.s0;
            q.v0 = p.v0;
            q.color = p.color;
            System.arraycopy(p.amount, 0, q.amount, 0, 6);
            g.picks.add(q);
        }
        return g;
    }

    private static float fall(float x) {
        return x >= 1f ? 0f : 1 - x * x * (3 - 2 * x);
    }

    private void applyPicks(float[] rgb) {
        for (Pick p : picks) {
            if (!p.active()) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                rgb[k] = Math.max(0f, Math.min(1f, rgb[k]));
            }
            float max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
            float delta = max - Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
            float s = max <= 1e-4f ? 0f : delta / max;
            float h = delta < 1e-4f ? 0f : hueOf(rgb, max, delta);
            float range = p.amount[P_RANGE];
            float hueTol = 6f + range * 0.55f;
            float satTol = 0.10f + range * 0.006f;
            float valTol = 0.15f + range * 0.008f;
            float wh;
            if (p.s0 < 0.08f) {
                wh = 1f; // a grey was picked: hue means nothing
            } else if (s < 0.02f) {
                wh = 0f;
            } else {
                float d = Math.abs(h - p.h0);
                d = Math.min(d, 360f - d);
                wh = fall(d / hueTol);
            }
            float w = wh * fall(Math.abs(s - p.s0) / satTol) * fall(Math.abs(max - p.v0) / valTol);
            if (w <= 0.001f) {
                continue;
            }
            float hue = (h + p.amount[P_HUE] / 100f * 60f * w + 360f) % 360f;
            float sat = s * (1 + p.amount[P_SAT] / 100f * w);
            sat *= 1 + p.amount[P_VIB] / 100f * w * (1 - s);
            sat = Math.max(0f, Math.min(1f, sat));
            float lm = p.amount[P_LUM] / 100f * w;
            float v = lm > 0 ? max + (1 - max) * lm * 0.7f : max * (1 + lm * 0.7f);
            v += p.amount[P_SHADOW] / 100f * w * 0.25f * (1 - smooth(0.1f, 0.6f, max));
            v = Math.max(0f, Math.min(1f, v));
            float[] out = hsv(hue, sat, v);
            rgb[0] = out[0];
            rgb[1] = out[1];
            rgb[2] = out[2];
        }
    }
    private final int[][] mix = new int[BANDS][3];
    private final int[] tintHue = new int[3];
    private final int[] tintSat = new int[3];
    private int balance;

    public int getMix(int band, int channel) {
        return mix[band][channel];
    }

    public void setMix(int band, int channel, int amount) {
        mix[band][channel] = Math.max(-100, Math.min(100, amount));
    }

    public int getTintHue(int range) {
        return tintHue[range];
    }

    public void setTintHue(int range, int degrees) {
        tintHue[range] = ((degrees % 360) + 360) % 360;
    }

    public int getTintSat(int range) {
        return tintSat[range];
    }

    public void setTintSat(int range, int amount) {
        tintSat[range] = Math.max(0, Math.min(100, amount));
    }

    public int getBalance() {
        return balance;
    }

    public void setBalance(int amount) {
        balance = Math.max(-100, Math.min(100, amount));
    }

    /** A bright version of the colour for showing next to its name. */
    public static int swatch(int hueDegrees) {
        float[] rgb = hsv(hueDegrees, 1f, 1f);
        return 0xFF000000 | Math.round(rgb[0] * 255) << 16 | Math.round(rgb[1] * 255) << 8 | Math.round(rgb[2] * 255);
    }

    public static int bandSwatch(int band) {
        return swatch(Math.round(BAND_HUE[band]));
    }

    public int get(int slider) {
        return value[slider];
    }

    public void set(int slider, int amount) {
        value[slider] = Math.max(-100, Math.min(100, amount));
    }

    public boolean isNeutral() {
        for (int v : value) {
            if (v != 0) {
                return false;
            }
        }
        for (int[] band : mix) {
            if (band[0] != 0 || band[1] != 0 || band[2] != 0) {
                return false;
            }
        }
        for (int r = 0; r < 3; r++) {
            if (tintSat[r] != 0) {
                return false;
            }
        }
        for (Pick p : picks) {
            if (p.active()) {
                return false;
            }
        }
        return true;
    }

    /** How many separate things this grade changes (sliders, mixer values, tints, picked colours' edits). */
    public int editCount() {
        int n = 0;
        for (int v : value) {
            n += v != 0 ? 1 : 0;
        }
        for (int[] band : mix) {
            for (int v : band) {
                n += v != 0 ? 1 : 0;
            }
        }
        for (int r = 0; r < 3; r++) {
            n += tintSat[r] != 0 ? 1 : 0;
        }
        for (Pick p : picks) {
            if (p.active()) {
                n++;
            }
        }
        return n;
    }

    public void reset() {
        java.util.Arrays.fill(value, 0);
        for (int[] band : mix) {
            java.util.Arrays.fill(band, 0);
        }
        java.util.Arrays.fill(tintHue, 0);
        java.util.Arrays.fill(tintSat, 0);
        balance = 0;
        picks.clear();
    }

    /** Grades one colour in place. Input and output are red, green, blue in 0..1. */
    public void apply(float[] rgb) {
        applyPicks(rgb);
        float e = value[EXPOSURE] / 100f;
        float c = value[CONTRAST] / 100f;
        float h = value[HIGHLIGHTS] / 100f;
        float s = value[SHADOWS] / 100f;
        float w = value[WHITES] / 100f;
        float b = value[BLACKS] / 100f;
        float t = value[TEMPERATURE] / 100f;
        float tint = value[TINT] / 100f;
        float sat = value[SATURATION] / 100f;
        float vib = value[VIBRANCE] / 100f;

        if (e != 0) {
            // Up to about 1.5 stops either way, done in linear light like a real exposure change.
            float gain = (float) Math.pow(2, e * 1.5);
            for (int k = 0; k < 3; k++) {
                float lin = (float) Math.pow(Math.max(rgb[k], 0), 2.2) * gain;
                rgb[k] = (float) Math.pow(Math.max(lin, 0), 1 / 2.2);
            }
        }
        if (t != 0 || tint != 0) {
            rgb[0] *= 1 + 0.25f * t;
            rgb[2] *= 1 - 0.25f * t;
            rgb[1] *= 1 - 0.15f * tint; // plus is towards magenta, minus towards green
            rgb[0] *= 1 + 0.05f * tint;
            rgb[2] *= 1 + 0.05f * tint;
        }
        if (c != 0 || h != 0 || s != 0 || w != 0 || b != 0) {
            float l = luma(rgb);
            float t2 = l;
            t2 += b * 0.10f * (1 - smooth(0f, 0.30f, l));
            t2 += s * (s > 0 ? 0.20f : 0.15f) * (1 - smooth(0.15f, 0.60f, l)) * smooth(0f, 0.12f, l);
            t2 += h * (h > 0 ? 0.40f : 0.26f) * smooth(0.30f, 0.80f, l) * (1 - smooth(0.95f, 1f, l));
            t2 += w * 0.22f * smooth(0.55f, 1f, l);
            if (c != 0) {
                // A smooth S-curve around mid grey that never flips the order of tones.
                t2 = t2 - c * 0.6f * (float) Math.sin(2 * Math.PI * t2) / (float) (2 * Math.PI);
            }
            float d = t2 - l;
            rgb[0] += d;
            rgb[1] += d;
            rgb[2] += d;
        }
        if (sat != 0 || vib != 0) {
            float l = luma(rgb);
            float spread = Math.max(rgb[0], Math.max(rgb[1], rgb[2])) - Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
            float skin = vib > 0 ? 1 - 0.65f * skinWeight(rgb) : 1f; // keep faces from going orange
            float factor = (1 + sat) * (1 + vib * 1.6f * skin * (1 - Math.min(1f, spread * 1.6f)));
            if (vib < 0) {
                factor = (1 + sat) * (1 + vib * 0.9f * Math.min(1f, spread * 1.6f));
            }
            factor = Math.max(factor, 0f);
            for (int k = 0; k < 3; k++) {
                rgb[k] = l + (rgb[k] - l) * factor;
            }
        }
        mixAndTint(rgb);
    }

    private void mixAndTint(float[] rgb) {
        boolean mixing = false;
        for (int[] band : mix) {
            if (band[0] != 0 || band[1] != 0 || band[2] != 0) {
                mixing = true;
            }
        }
        if (mixing) {
            for (int k = 0; k < 3; k++) {
                rgb[k] = Math.max(0f, Math.min(1f, rgb[k]));
            }
            float max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
            float min = Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
            float delta = max - min;
            if (delta > 1e-4f && max > 1e-4f) {
                float h = hueOf(rgb, max, delta);
                float s = delta / max;
                float gate = Math.min(1f, s * 4f); // greys stay grey
                float sumW = 0;
                float hueShift = 0;
                float satAdj = 0;
                float lumAdj = 0;
                for (int i = 0; i < BANDS; i++) {
                    float d = Math.abs(h - BAND_HUE[i]);
                    d = Math.min(d, 360 - d);
                    float w = Math.max(0f, 1 - d / 32f);
                    if (w > 0) {
                        sumW += w;
                        hueShift += w * mix[i][HUE];
                        satAdj += w * mix[i][SAT];
                        lumAdj += w * mix[i][LUM];
                    }
                }
                if (sumW > 0) {
                    float norm = 1f / Math.max(1f, sumW);
                    h = (h + hueShift * norm * gate * 0.3f + 360f) % 360f;
                    s = Math.max(0f, Math.min(1f, s * (1 + satAdj * norm * gate)));
                    float lm = lumAdj * norm * gate;
                    float v = lm > 0 ? max + (1 - max) * lm * 0.6f : max * (1 + lm * 0.7f);
                    float[] out = hsv(h, s, Math.max(0f, Math.min(v, 1f)));
                    rgb[0] = out[0];
                    rgb[1] = out[1];
                    rgb[2] = out[2];
                }
            }
        }
        if (tintSat[0] != 0 || tintSat[1] != 0 || tintSat[2] != 0) {
            float l = luma(rgb);
            float shifted = l + 0.25f * balance / 100f;
            float shadow = 1 - smooth(0.15f, 0.55f, shifted);
            float high = smooth(0.45f, 0.85f, shifted);
            float mid = Math.max(0f, 1 - shadow - high);
            float[] weight = {shadow, mid, high};
            for (int r = 0; r < 3; r++) {
                if (tintSat[r] == 0) {
                    continue;
                }
                float[] tone = hsv(tintHue[r], 1f, 1f);
                float tl = luma(tone);
                float amount = tintSat[r] / 100f * 0.25f * weight[r];
                for (int k = 0; k < 3; k++) {
                    rgb[k] += (tone[k] - tl) * amount;
                }
            }
        }
    }

    private float skinWeight(float[] rgb) {
        float max = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
        float delta = max - Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
        if (delta < 1e-4f) {
            return 0f;
        }
        float h = hueOf(rgb, max, delta);
        return Math.max(0f, 1 - Math.abs(h - 28f) / 28f);
    }

    private static float hueOf(float[] rgb, float max, float delta) {
        float h;
        if (max == rgb[0]) {
            h = ((rgb[1] - rgb[2]) / delta) % 6f;
        } else if (max == rgb[1]) {
            h = (rgb[2] - rgb[0]) / delta + 2f;
        } else {
            h = (rgb[0] - rgb[1]) / delta + 4f;
        }
        h *= 60f;
        return h < 0 ? h + 360f : h;
    }

    private static float[] hsv(float hueDegrees, float s, float v) {
        float h = ((hueDegrees % 360f) + 360f) % 360f / 60f;
        float c = v * s;
        float x = c * (1 - Math.abs(h % 2f - 1));
        float m = v - c;
        float r;
        float g;
        float b;
        int sector = (int) h;
        switch (sector) {
            case 0: r = c; g = x; b = 0; break;
            case 1: r = x; g = c; b = 0; break;
            case 2: r = 0; g = c; b = x; break;
            case 3: r = 0; g = x; b = c; break;
            case 4: r = x; g = 0; b = c; break;
            default: r = c; g = 0; b = x; break;
        }
        return new float[] {r + m, g + m, b + m};
    }

    /**
     * A new table that first applies {@code base} (the log conversion and/or a look; null for none) and then this
     * grade.
     */
    public CubeLut bake(CubeLut base) {
        return CubeLut.generate(base == null ? "Grade" : base.title + " + grade", BAKE_SIZE, rgb -> {
            if (base != null) {
                base.apply(rgb);
            }
            apply(rgb);
        });
    }

    private static float luma(float[] rgb) {
        return 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2];
    }

    private static float smooth(float a, float b2, float x) {
        float t = Math.max(0f, Math.min(1f, (x - a) / (b2 - a)));
        return t * t * (3 - 2 * t);
    }
}
