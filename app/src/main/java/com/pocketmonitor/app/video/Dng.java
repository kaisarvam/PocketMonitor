package com.pocketmonitor.app.video;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/**
 * Develops the camera's RAW stills. Android's own decoder only hands back the small preview stored inside
 * a DNG, so the sensor data is read here: uncompressed 16-bit Bayer, turned into an sRGB picture with the
 * white balance, colour matrix, exposure and tone curve the camera wrote beside it.
 */
public final class Dng {
    public int width;
    public int height;
    private long offset;
    private int[] pattern = {0, 1, 1, 2};
    private float black;
    private float white = 65535;
    private float[] neutral = {1, 1, 1};
    private float[] matrix;
    private float exposure;
    private float[] curve;
    private ByteOrder order;

    private Dng() {
    }

    /** Null when the file is not a RAW of the kind read here. */
    public static Dng read(File file) {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            ByteBuffer d = in.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, in.length());
            Dng dng = new Dng();
            dng.order = d.get(0) == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
            d.order(dng.order);
            dng.ifd(d, d.getInt(4), 0);
            boolean whole = dng.width > 1 && dng.height > 1 && dng.offset > 0
                    && dng.offset + 2L * dng.width * dng.height <= in.length();
            return whole ? dng : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private void ifd(ByteBuffer d, int at, int depth) {
        int count = d.getShort(at) & 0xFFFF;
        int type = -1;
        int bits = 0;
        int compression = 0;
        int w = 0;
        int h = 0;
        long strip = 0;
        for (int i = 0; i < count; i++) {
            int e = at + 2 + 12 * i;
            int tag = d.getShort(e) & 0xFFFF;
            int kind = d.getShort(e + 2) & 0xFFFF;
            int n = d.getInt(e + 4);
            int unit = kind == 3 || kind == 8 ? 2 : kind == 4 || kind == 9 || kind == 11 ? 4
                    : kind == 5 || kind == 10 || kind == 12 ? 8 : 1;
            int v = (long) unit * n <= 4 ? e + 8 : d.getInt(e + 8);
            switch (tag) {
                case 256:
                    w = (int) number(d, v, kind, 0);
                    break;
                case 257:
                    h = (int) number(d, v, kind, 0);
                    break;
                case 258:
                    bits = (int) number(d, v, kind, 0);
                    break;
                case 259:
                    compression = (int) number(d, v, kind, 0);
                    break;
                case 262:
                    type = (int) number(d, v, kind, 0);
                    break;
                case 273:
                    strip = (long) number(d, v, kind, 0);
                    break;
                case 330:
                    for (int k = 0; k < n && depth == 0; k++) {
                        ifd(d, (int) number(d, v, kind, k), 1);
                    }
                    break;
                case 33422:
                    for (int k = 0; k < 4 && k < n; k++) {
                        pattern[k] = d.get(v + k);
                    }
                    break;
                case 50714:
                    black = (float) number(d, v, kind, 0);
                    break;
                case 50717:
                    white = (float) number(d, v, kind, 0);
                    break;
                case 50721: // colour matrix for warm light; the daylight one replaces it
                    if (matrix == null) {
                        matrix = numbers(d, v, kind, 9);
                    }
                    break;
                case 50722:
                    matrix = numbers(d, v, kind, 9);
                    break;
                case 50728:
                    neutral = numbers(d, v, kind, 3);
                    break;
                case 50730:
                    exposure = (float) number(d, v, kind, 0);
                    break;
                case 50940:
                    curve = numbers(d, v, kind, n);
                    break;
                default:
                    break;
            }
        }
        if (type == 32803 && bits == 16 && compression == 1) {
            width = w;
            height = h;
            offset = strip;
        }
    }

    private static double number(ByteBuffer d, int at, int kind, int i) {
        switch (kind) {
            case 3:
                return d.getShort(at + 2 * i) & 0xFFFF;
            case 4:
            case 13:
                return d.getInt(at + 4 * i) & 0xFFFFFFFFL;
            case 5:
                return (d.getInt(at + 8 * i) & 0xFFFFFFFFL) / (double) (d.getInt(at + 8 * i + 4) & 0xFFFFFFFFL);
            case 10:
                return d.getInt(at + 8 * i) / (double) d.getInt(at + 8 * i + 4);
            case 11:
                return d.getFloat(at + 4 * i);
            default:
                return d.get(at + i) & 0xFF;
        }
    }

    private static float[] numbers(ByteBuffer d, int at, int kind, int n) {
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            out[i] = (float) number(d, at, kind, i);
        }
        return out;
    }

    /** How far to shrink so that no more than {@code pixels} come out: 1, 2, 4 and so on. */
    public int step(long pixels) {
        int step = 1;
        while ((long) (width / step) * (height / step) > pixels) {
            step *= 2;
        }
        return step;
    }

    /**
     * Develops into ARGB rows. {@code step} 1 gives every pixel; larger steps average each block, which is
     * faster and cleaner than shrinking afterwards.
     */
    public void develop(File file, int step, Rows rows) throws IOException {
        float[] m = cameraToSrgb();
        float gain = (float) Math.pow(2, exposure);
        byte[] tone = tone();
        int outWidth = width / step;
        int outHeight = height / step;
        float[] balance = {gain / neutral[0], gain / neutral[1], gain / neutral[2]};
        float range = 1f / Math.max(1f, white - black);
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            ByteBuffer d = in.getChannel().map(FileChannel.MapMode.READ_ONLY, offset, 2L * width * height)
                    .order(order);
            int[] out = new int[outWidth];
            float[] rgb = new float[3];
            int[] seen = new int[3];
            for (int y = 0; y < outHeight; y++) {
                for (int x = 0; x < outWidth; x++) {
                    rgb[0] = rgb[1] = rgb[2] = 0;
                    seen[0] = seen[1] = seen[2] = 0;
                    // Full size fills the two missing colours from the neighbours; smaller sizes have
                    // all three inside the block.
                    int left = step == 1 ? Math.max(0, x - 1) : x * step;
                    int top = step == 1 ? Math.max(0, y - 1) : y * step;
                    int right = step == 1 ? Math.min(width - 1, x + 1) : left + step - 1;
                    int bottom = step == 1 ? Math.min(height - 1, y + 1) : top + step - 1;
                    for (int sy = top; sy <= bottom; sy++) {
                        for (int sx = left; sx <= right; sx++) {
                            int colour = pattern[((sy & 1) << 1) | (sx & 1)];
                            rgb[colour] += d.getShort(2 * (sy * width + sx)) & 0xFFFF;
                            seen[colour]++;
                        }
                    }
                    if (step == 1) {
                        int own = pattern[((y & 1) << 1) | (x & 1)];
                        rgb[own] = d.getShort(2 * (y * width + x)) & 0xFFFF;
                        seen[own] = 1;
                    }
                    for (int c = 0; c < 3; c++) {
                        float v = seen[c] == 0 ? 0 : (rgb[c] / seen[c] - black) * range * balance[c];
                        rgb[c] = Math.max(0f, Math.min(1f, v));
                    }
                    float r = m[0] * rgb[0] + m[1] * rgb[1] + m[2] * rgb[2];
                    float g = m[3] * rgb[0] + m[4] * rgb[1] + m[5] * rgb[2];
                    float b = m[6] * rgb[0] + m[7] * rgb[1] + m[8] * rgb[2];
                    out[x] = 0xFF000000 | encode(tone, r) << 16 | encode(tone, g) << 8 | encode(tone, b);
                }
                rows.row(y, out);
            }
        }
    }

    /** The developed picture as a mutable bitmap, shrunk by {@code step}. */
    public android.graphics.Bitmap bitmap(File file, int step) throws IOException {
        int w = width / step;
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(w, height / step,
                android.graphics.Bitmap.Config.ARGB_8888);
        develop(file, step, (y, row) -> out.setPixels(row, 0, w, 0, y, w, 1));
        return out;
    }

    public interface Rows {
        void row(int y, int[] argb);
    }

    private static int encode(byte[] tone, float v) {
        return tone[v <= 0 ? 0 : v >= 1 ? tone.length - 1 : (int) (v * (tone.length - 1))] & 0xFF;
    }

    /** Linear light to screen values, through the camera's tone curve when it has one. */
    private byte[] tone() {
        byte[] out = new byte[4096];
        int point = 0;
        for (int i = 0; i < out.length; i++) {
            float x = i / (out.length - 1f);
            float y = x;
            if (curve != null && curve.length >= 4) {
                while (point + 4 < curve.length && curve[point + 2] < x) {
                    point += 2;
                }
                float span = curve[point + 2] - curve[point];
                float along = span <= 0 ? 0 : Math.max(0, Math.min(1, (x - curve[point]) / span));
                y = curve[point + 1] + (curve[point + 3] - curve[point + 1]) * along;
            }
            double s = y <= 0.0031308 ? y * 12.92 : 1.055 * Math.pow(y, 1 / 2.4) - 0.055;
            out[i] = (byte) Math.max(0, Math.min(255, Math.round(s * 255)));
        }
        return out;
    }

    /**
     * The file's matrix goes from XYZ to the sensor. Chaining it after sRGB-to-XYZ, making grey stay grey
     * and inverting gives the way back.
     */
    private float[] cameraToSrgb() {
        float[] identity = {1, 0, 0, 0, 1, 0, 0, 0, 1};
        if (matrix == null) {
            return identity;
        }
        float[] xyz = {0.4124f, 0.3576f, 0.1805f, 0.2126f, 0.7152f, 0.0722f, 0.0193f, 0.1192f, 0.9505f};
        float[] a = new float[9];
        for (int r = 0; r < 3; r++) {
            float sum = 0;
            for (int c = 0; c < 3; c++) {
                for (int k = 0; k < 3; k++) {
                    a[r * 3 + c] += matrix[r * 3 + k] * xyz[k * 3 + c];
                }
                sum += a[r * 3 + c];
            }
            for (int c = 0; c < 3; c++) {
                a[r * 3 + c] /= sum;
            }
        }
        float[] inv = {
                a[4] * a[8] - a[5] * a[7], a[2] * a[7] - a[1] * a[8], a[1] * a[5] - a[2] * a[4],
                a[5] * a[6] - a[3] * a[8], a[0] * a[8] - a[2] * a[6], a[2] * a[3] - a[0] * a[5],
                a[3] * a[7] - a[4] * a[6], a[1] * a[6] - a[0] * a[7], a[0] * a[4] - a[1] * a[3]};
        float det = a[0] * inv[0] + a[1] * inv[3] + a[2] * inv[6];
        if (Math.abs(det) < 1e-6f) {
            return identity;
        }
        for (int i = 0; i < 9; i++) {
            inv[i] /= det;
        }
        return inv;
    }
}
