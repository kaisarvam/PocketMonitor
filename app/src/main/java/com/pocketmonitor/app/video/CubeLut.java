package com.pocketmonitor.app.video;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.Locale;

/**
 * A 3D colour lookup table. {@code data} holds red, green, blue floats in 0..1, red changing fastest, as in
 * the .cube format: index = ((b * size + g) * size + r) * 3.
 */
public final class CubeLut {
    public final String title;
    public final int size;
    public final float[] data;

    public CubeLut(String title, int size, float[] data) {
        if (size < 2 || size > 65 || data.length != size * size * size * 3) {
            throw new IllegalArgumentException("not a valid 3D LUT");
        }
        this.title = title;
        this.size = size;
        this.data = data;
    }

    public interface Mapper {
        /** Receives and returns red, green, blue in 0..1. */
        void map(float[] rgb);
    }

    public static CubeLut identity(int size) {
        return generate("Original", size, rgb -> { });
    }

    /** Builds a table by running {@code mapper} on every grid colour. */
    public static CubeLut generate(String title, int size, Mapper mapper) {
        float[] data = new float[size * size * size * 3];
        float[] rgb = new float[3];
        int i = 0;
        for (int b = 0; b < size; b++) {
            for (int g = 0; g < size; g++) {
                for (int r = 0; r < size; r++) {
                    rgb[0] = r / (float) (size - 1);
                    rgb[1] = g / (float) (size - 1);
                    rgb[2] = b / (float) (size - 1);
                    mapper.map(rgb);
                    data[i++] = clamp(rgb[0]);
                    data[i++] = clamp(rgb[1]);
                    data[i++] = clamp(rgb[2]);
                }
            }
        }
        return new CubeLut(title, size, data);
    }

    /** Reads an Adobe/Resolve style .cube file. 1D tables are not supported. */
    public static CubeLut parse(Reader reader) throws IOException {
        BufferedReader lines = new BufferedReader(reader);
        String title = "LUT";
        int size = 0;
        float[] min = {0, 0, 0};
        float[] max = {1, 1, 1};
        float[] data = null;
        int filled = 0;
        String line;
        while ((line = lines.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String upper = line.toUpperCase(Locale.ROOT);
            try {
                if (upper.startsWith("TITLE")) {
                    int a = line.indexOf('"');
                    int b = line.lastIndexOf('"');
                    title = a >= 0 && b > a ? line.substring(a + 1, b) : line.substring(5).trim();
                } else if (upper.startsWith("LUT_1D_SIZE")) {
                    throw new IOException("This is a 1D LUT. Only 3D .cube files are supported.");
                } else if (upper.startsWith("LUT_3D_SIZE")) {
                    size = Integer.parseInt(line.substring(11).trim());
                    if (size < 2 || size > 65) {
                        throw new IOException("LUT size " + size + " is not supported (2 to 65).");
                    }
                    data = new float[size * size * size * 3];
                } else if (upper.startsWith("DOMAIN_MIN")) {
                    min = triple(line.substring(10));
                } else if (upper.startsWith("DOMAIN_MAX")) {
                    max = triple(line.substring(10));
                } else if (Character.isLetter(line.charAt(0))) {
                    continue; // other keywords such as LUT_IN_VIDEO_RANGE
                } else {
                    if (data == null) {
                        throw new IOException("The file has no LUT_3D_SIZE line.");
                    }
                    if (filled >= data.length) {
                        throw new IOException("The file has more colours than its size says.");
                    }
                    float[] v = triple(line);
                    for (int k = 0; k < 3; k++) {
                        float span = max[k] - min[k];
                        data[filled++] = clamp(span == 0 ? v[k] : (v[k] - min[k]) / span);
                    }
                }
            } catch (NumberFormatException e) {
                throw new IOException("Could not read a number in: " + line);
            }
        }
        if (data == null || filled != data.length) {
            throw new IOException("The file is incomplete: expected " + (data == null ? 0 : data.length / 3)
                    + " colours, found " + filled / 3 + ".");
        }
        return new CubeLut(title, size, data);
    }

    private static float[] triple(String text) {
        String[] parts = text.trim().split("\\s+");
        if (parts.length < 3) {
            throw new NumberFormatException("need three numbers");
        }
        return new float[] {Float.parseFloat(parts[0]), Float.parseFloat(parts[1]), Float.parseFloat(parts[2])};
    }

    /** {@code strength} 0 gives the original picture, 1 the full look. */
    public CubeLut mix(float strength) {
        float s = clamp(strength);
        float[] out = new float[data.length];
        int i = 0;
        for (int b = 0; b < size; b++) {
            for (int g = 0; g < size; g++) {
                for (int r = 0; r < size; r++) {
                    float[] id = {r / (float) (size - 1), g / (float) (size - 1), b / (float) (size - 1)};
                    for (int k = 0; k < 3; k++, i++) {
                        out[i] = id[k] + (data[i] - id[k]) * s;
                    }
                }
            }
        }
        return new CubeLut(title, size, out);
    }

    /** Fades from one table to another of the same size: 0 gives {@code from}, 1 gives {@code to}. */
    public static CubeLut blend(CubeLut from, CubeLut to, float strength) {
        if (from.size != to.size) {
            CubeLut resampled = generate(from.title, to.size, rgb -> from.apply(rgb));
            return blend(resampled, to, strength);
        }
        float s = clamp(strength);
        float[] out = new float[to.data.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = from.data[i] + (to.data[i] - from.data[i]) * s;
        }
        return new CubeLut(to.title, to.size, out);
    }

    /** Looks one colour up with trilinear blending between grid points. */
    public void apply(float[] rgb) {
        float fr = clamp(rgb[0]) * (size - 1);
        float fg = clamp(rgb[1]) * (size - 1);
        float fb = clamp(rgb[2]) * (size - 1);
        int r0 = Math.min((int) fr, size - 2);
        int g0 = Math.min((int) fg, size - 2);
        int b0 = Math.min((int) fb, size - 2);
        float tr = fr - r0;
        float tg = fg - g0;
        float tb = fb - b0;
        for (int k = 0; k < 3; k++) {
            float c00 = lerp(at(r0, g0, b0, k), at(r0 + 1, g0, b0, k), tr);
            float c10 = lerp(at(r0, g0 + 1, b0, k), at(r0 + 1, g0 + 1, b0, k), tr);
            float c01 = lerp(at(r0, g0, b0 + 1, k), at(r0 + 1, g0, b0 + 1, k), tr);
            float c11 = lerp(at(r0, g0 + 1, b0 + 1, k), at(r0 + 1, g0 + 1, b0 + 1, k), tr);
            rgb[k] = lerp(lerp(c00, c10, tg), lerp(c01, c11, tg), tb);
        }
    }

    private float at(int r, int g, int b, int channel) {
        return data[((b * size + g) * size + r) * 3 + channel];
    }

    /** Bytes for a 3D texture, red fastest. */
    public byte[] toRgb8() {
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i++) {
            out[i] = (byte) Math.round(clamp(data[i]) * 255f);
        }
        return out;
    }

    /** The shape Media3's SingleColorLut wants: [red][green][blue] as opaque ARGB. */
    public int[][][] toColorCube() {
        int[][][] cube = new int[size][size][size];
        for (int b = 0; b < size; b++) {
            for (int g = 0; g < size; g++) {
                for (int r = 0; r < size; r++) {
                    int i = ((b * size + g) * size + r) * 3;
                    cube[r][g][b] = 0xFF000000
                            | Math.round(clamp(data[i]) * 255f) << 16
                            | Math.round(clamp(data[i + 1]) * 255f) << 8
                            | Math.round(clamp(data[i + 2]) * 255f);
                }
            }
        }
        return cube;
    }

    static float clamp(float v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
