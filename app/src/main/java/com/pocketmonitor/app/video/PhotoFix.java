package com.pocketmonitor.app.video;

import android.graphics.Bitmap;
import android.graphics.Matrix;

/** Changes to a still's shape and detail, which a colour LUT cannot make. */
public final class PhotoFix {
    /** Width over height for each crop; 0 keeps the photo's own shape. */
    private static final float[] SHAPES = {0f, 1f, 4f / 5f, 3f / 2f, 16f / 9f, 9f / 16f};
    public static final String[] SHAPE_NAMES = {"Original", "1:1", "4:5", "3:2", "16:9", "9:16"};

    /** Quarter turns clockwise. */
    public int turns;
    public boolean flip;
    /** Degrees, -15 to 15. */
    public int tilt;
    public int shape;
    /** 0 to 100. */
    public int sharpen;
    /** 0 to 100. */
    public int smooth;
    /** -100 (darker corners) to 100. */
    public int vignette;
    /** Keystone correction, -30 to 30: positive widens the top, or the left side. */
    public int keyVertical;
    public int keyHorizontal;
    /** Tone curves for all, red, green and blue: five points each, -100 to 100 from straight. */
    public final int[][] curves = new int[4][5];
    /** Painted changes, in the order they were made. */
    public final java.util.List<Brush.Stroke> strokes = new java.util.ArrayList<>();

    public boolean isNeutral() {
        return !reshapes() && !retouches() && strokes.isEmpty();
    }

    public boolean reshapes() {
        return turns != 0 || flip || tilt != 0 || shape != 0 || keyVertical != 0 || keyHorizontal != 0;
    }

    public boolean retouches() {
        return sharpen != 0 || smooth != 0 || vignette != 0 || curved();
    }

    public PhotoFix copy() {
        return decode(encode());
    }

    public String encode() {
        StringBuilder text = new StringBuilder(turns + "," + (flip ? 1 : 0) + "," + tilt + "," + shape + ","
                + sharpen + "," + smooth + "," + vignette);
        if (keyVertical != 0 || keyHorizontal != 0 || curved()) {
            text.append(',').append(keyVertical).append(',').append(keyHorizontal);
            for (int[] curve : curves) {
                for (int point : curve) {
                    text.append(',').append(point);
                }
            }
        }
        for (Brush.Stroke stroke : strokes) {
            text.append(';').append(stroke.encode());
        }
        return text.toString();
    }

    /** Anything unreadable gives no change. */
    public static PhotoFix decode(String text) {
        PhotoFix fix = new PhotoFix();
        String[] whole = text == null ? new String[] {""} : text.split(";");
        String[] part = whole[0].split(",");
        if (part.length != 7 && part.length != 29) {
            return fix;
        }
        try {
            fix.turns = clamp(Integer.parseInt(part[0]), 0, 3);
            fix.flip = "1".equals(part[1]);
            fix.tilt = clamp(Integer.parseInt(part[2]), -15, 15);
            fix.shape = clamp(Integer.parseInt(part[3]), 0, SHAPES.length - 1);
            fix.sharpen = clamp(Integer.parseInt(part[4]), 0, 100);
            fix.smooth = clamp(Integer.parseInt(part[5]), 0, 100);
            fix.vignette = clamp(Integer.parseInt(part[6]), -100, 100);
            if (part.length == 29) {
                fix.keyVertical = clamp(Integer.parseInt(part[7]), -30, 30);
                fix.keyHorizontal = clamp(Integer.parseInt(part[8]), -30, 30);
                for (int i = 0; i < 20; i++) {
                    fix.curves[i / 5][i % 5] = clamp(Integer.parseInt(part[9 + i]), -100, 100);
                }
            }
        } catch (NumberFormatException e) {
            return new PhotoFix();
        }
        for (int i = 1; i < whole.length; i++) {
            Brush.Stroke stroke = Brush.Stroke.decode(whole[i]);
            if (stroke != null) {
                fix.strokes.add(stroke);
            }
        }
        return fix;
    }

    public boolean curved() {
        for (int[] curve : curves) {
            for (int point : curve) {
                if (point != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The output level for every input level of a curve with these five points. */
    public static int[] curveTable(int[] points) {
        float[] y = new float[5];
        for (int i = 0; i < 5; i++) {
            y[i] = Math.max(0, Math.min(255, i * 63.75f + points[i] * 0.96f));
        }
        int[] table = new int[256];
        for (int v = 0; v < 256; v++) {
            int i = Math.min(3, (int) (v / 63.75f));
            float t = v / 63.75f - i;
            float a = y[Math.max(0, i - 1)];
            float b = y[i];
            float c = y[i + 1];
            float e = y[Math.min(4, i + 2)];
            // Catmull-Rom; past the ends the line carries straight on.
            float m0 = i == 0 ? c - b : (c - a) / 2;
            float m1 = i == 3 ? c - b : (e - b) / 2;
            float t2 = t * t;
            float t3 = t2 * t;
            float out = (2 * t3 - 3 * t2 + 1) * b + (t3 - 2 * t2 + t) * m0 + (-2 * t3 + 3 * t2) * c
                    + (t3 - t2) * m1;
            table[v] = clamp(Math.round(out), 0, 255);
        }
        return table;
    }

    /** Red, green and blue tables: the curve for all, then the colour's own. */
    private int[][] tables() {
        int[] all = curveTable(curves[0]);
        int[][] out = new int[3][256];
        for (int c = 0; c < 3; c++) {
            int[] own = curveTable(curves[c + 1]);
            for (int v = 0; v < 256; v++) {
                out[c][v] = own[all[v]];
            }
        }
        return out;
    }

    /**
     * Stretches one edge outwards, so the frame stays filled. Null when no correction is set.
     */
    private Matrix keystone(float w, float h) {
        if (keyVertical == 0 && keyHorizontal == 0) {
            return null;
        }
        float top = Math.max(0, keyVertical) * 0.005f * w;
        float bottom = Math.max(0, -keyVertical) * 0.005f * w;
        float left = Math.max(0, keyHorizontal) * 0.005f * h;
        float right = Math.max(0, -keyHorizontal) * 0.005f * h;
        float[] from = {0, 0, w, 0, w, h, 0, h};
        float[] to = {-top, -left, w + top, -right, w + bottom, h + right, -bottom, h + left};
        Matrix matrix = new Matrix();
        matrix.setPolyToPoly(from, 0, to, 0, 4);
        return matrix;
    }

    private static int clamp(int v, int low, int high) {
        return Math.max(low, Math.min(high, v));
    }

    /**
     * How much to keep of a {@code width}×{@code height} picture turned by {@code degrees} so that no
     * empty corner shows.
     */
    static float inside(int width, int height, int degrees) {
        double angle = Math.toRadians(Math.abs(degrees));
        double long2short = (double) Math.max(width, height) / Math.min(width, height);
        return (float) (1 / (Math.cos(angle) + long2short * Math.sin(angle)));
    }

    /**
     * Where a point of the reshaped picture comes from, for a source of this size. Follows the same steps
     * as {@link #reshape}.
     */
    public Matrix toSource(int width, int height) {
        Matrix place = new Matrix();
        android.graphics.RectF box = new android.graphics.RectF(0, 0, width, height);
        Matrix turn = new Matrix();
        turn.postRotate(turns * 90);
        if (flip) {
            turn.postScale(-1, 1);
        }
        turn.mapRect(box);
        turn.postTranslate(-box.left, -box.top);
        place.postConcat(turn);
        float w = box.width();
        float h = box.height();
        if (tilt != 0) {
            float keep = inside((int) w, (int) h, tilt);
            Matrix lean = new Matrix();
            lean.postRotate(tilt);
            android.graphics.RectF leaned = new android.graphics.RectF(0, 0, w, h);
            lean.mapRect(leaned);
            float cw = w * keep;
            float ch = h * keep;
            lean.postTranslate(-leaned.left - (leaned.width() - cw) / 2, -leaned.top - (leaned.height() - ch) / 2);
            place.postConcat(lean);
            w = cw;
            h = ch;
        }
        Matrix key = keystone((int) w, (int) h);
        if (key != null) {
            place.postConcat(key);
        }
        if (shape != 0) {
            float cw = Math.min(w, h * SHAPES[shape]);
            float ch = Math.min(h, w / SHAPES[shape]);
            place.postTranslate(-(w - cw) / 2, -(h - ch) / 2);
        }
        Matrix back = new Matrix();
        place.invert(back);
        return back;
    }

    /** Turned, flipped, straightened and cropped. Returns {@code source} itself when nothing moves. */
    public Bitmap reshape(Bitmap source) {
        if (!reshapes()) {
            return source;
        }
        Matrix turn = new Matrix();
        turn.postRotate(turns * 90);
        if (flip) {
            turn.postScale(-1, 1);
        }
        Bitmap result = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), turn, true);
        if (tilt != 0) {
            int w = result.getWidth();
            int h = result.getHeight();
            float keep = inside(w, h, tilt);
            Matrix lean = new Matrix();
            lean.postRotate(tilt);
            Bitmap leaned = Bitmap.createBitmap(result, 0, 0, w, h, lean, true);
            int cw = Math.max(1, (int) (w * keep));
            int ch = Math.max(1, (int) (h * keep));
            result = Bitmap.createBitmap(leaned, (leaned.getWidth() - cw) / 2, (leaned.getHeight() - ch) / 2,
                    cw, ch);
        }
        Matrix key = keystone(result.getWidth(), result.getHeight());
        if (key != null) {
            Bitmap straight = Bitmap.createBitmap(result.getWidth(), result.getHeight(), Bitmap.Config.ARGB_8888);
            new android.graphics.Canvas(straight).drawBitmap(result, key,
                    new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            result = straight;
        }
        if (shape != 0) {
            int w = result.getWidth();
            int h = result.getHeight();
            int cw = Math.min(w, Math.round(h * SHAPES[shape]));
            int ch = Math.min(h, Math.round(w / SHAPES[shape]));
            result = Bitmap.createBitmap(result, (w - cw) / 2, (h - ch) / 2, cw, ch);
        }
        return result;
    }

    /** Noise reduction, sharpening and vignette, in place on a mutable bitmap. */
    public void retouch(Bitmap bitmap) {
        retouch(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight());
    }

    /** The same on a part of a picture: the vignette belongs to the whole, which starts this far up and left. */
    public void retouch(Bitmap bitmap, int left, int top, int wholeWidth, int wholeHeight) {
        if (!retouches()) {
            return;
        }
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        // Only three rows of the untouched picture are held, so a large photo needs no second copy.
        int[] above = new int[w];
        int[] here = new int[w];
        int[] below = new int[w];
        int[] out = new int[w];
        int[][] tone = curved() ? tables() : null;
        bitmap.getPixels(here, 0, w, 0, 0, w, 1);
        System.arraycopy(here, 0, above, 0, w);
        for (int y = 0; y < h; y++) {
            if (y + 1 < h) {
                bitmap.getPixels(below, 0, w, 0, y + 1, w, 1);
            } else {
                System.arraycopy(here, 0, below, 0, w);
            }
            row(above, here, below, out, y + top, wholeHeight, left, wholeWidth);
            if (tone != null) {
                for (int x = 0; x < w; x++) {
                    int p = out[x];
                    out[x] = (p & 0xFF000000) | tone[0][(p >> 16) & 255] << 16
                            | tone[1][(p >> 8) & 255] << 8 | tone[2][p & 255];
                }
            }
            bitmap.setPixels(out, 0, w, 0, y, w, 1);
            int[] spare = above;
            above = here;
            here = below;
            below = spare;
        }
    }

    /** One row of {@link #retouch}. */
    void row(int[] above, int[] here, int[] below, int[] out, int y, int height) {
        row(above, here, below, out, y, height, 0, here.length);
    }

    private void row(int[] above, int[] here, int[] below, int[] out, int y, int height, int left, int whole) {
        int w = here.length;
        float edge = 6 + smooth * 0.3f; // differences smaller than this count as noise
        float dy = height < 2 ? 0 : 2f * y / (height - 1) - 1;
        int[][] rows = {above, here, below};
        float[] c = new float[3];
        float[] blur = new float[3];
        float[] near = new float[3];
        for (int x = 0; x < w; x++) {
            int p = here[x];
            c[0] = (p >> 16) & 255;
            c[1] = (p >> 8) & 255;
            c[2] = p & 255;
            if (sharpen != 0 || smooth != 0) {
                float luma = luma(p);
                int count = 0;
                blur[0] = blur[1] = blur[2] = 0;
                near[0] = near[1] = near[2] = 0;
                for (int[] line : rows) {
                    for (int k = -1; k <= 1; k++) {
                        int q = line[Math.max(0, Math.min(w - 1, x + k))];
                        int r = (q >> 16) & 255;
                        int g = (q >> 8) & 255;
                        int b = q & 255;
                        blur[0] += r;
                        blur[1] += g;
                        blur[2] += b;
                        if (Math.abs(luma(q) - luma) <= edge) {
                            near[0] += r;
                            near[1] += g;
                            near[2] += b;
                            count++;
                        }
                    }
                }
                for (int i = 0; i < 3; i++) {
                    float detail = c[i] - blur[i] / 9f;
                    if (smooth != 0 && count > 0) {
                        c[i] += (near[i] / count - c[i]) * smooth / 100f;
                    }
                    c[i] += detail * sharpen * 0.015f;
                }
            }
            if (vignette != 0) {
                float dx = whole < 2 ? 0 : 2f * (x + left) / (whole - 1) - 1;
                float gain = 1 + vignette / 100f * 0.7f * (dx * dx + dy * dy) / 2;
                c[0] *= gain;
                c[1] *= gain;
                c[2] *= gain;
            }
            out[x] = (p & 0xFF000000) | byteOf(c[0]) << 16 | byteOf(c[1]) << 8 | byteOf(c[2]);
        }
    }

    private static float luma(int p) {
        return 0.299f * ((p >> 16) & 255) + 0.587f * ((p >> 8) & 255) + 0.114f * (p & 255);
    }

    private static int byteOf(float v) {
        return clamp(Math.round(v), 0, 255);
    }
}
