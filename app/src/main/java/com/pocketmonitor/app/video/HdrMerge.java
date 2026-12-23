package com.pocketmonitor.app.video;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Rect;
import android.media.ExifInterface;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Several shots of one scene become one picture. The exposure written in each file and the camera's tone curve
 * turn pixel values back into light, so the shots together make one record of the scene. That record is then
 * developed several times, from dark to bright, and the results are blended level by level of detail (exposure
 * fusion): bright things come from the darker developments and shadows from the brighter ones, with no edges
 * between them.
 */
public final class HdrMerge {
    private static final int SMALL = 1920;
    private static final int BAND = 256;
    /** The side of the full-size tiles by which shots are lined up. */
    private static final int TILE = 384;
    /** How far, in full-size pixels, a shot may have drifted from the one next to it. */
    private static final int DRIFT = 32;
    /** Rows that have their grain taken out together. */
    private static final int STRIP = 48;
    /** The camera's tone curve, as the logarithm of light at every eighth pixel value and at 255. */
    private static final float[] CURVE = {
            -5.211f, -4.640f, -4.105f, -3.690f, -3.400f, -3.148f, -2.923f, -2.719f, -2.524f, -2.368f, -2.228f,
            -2.092f, -1.966f, -1.852f, -1.745f, -1.620f, -1.514f, -1.390f, -1.278f, -1.175f, -1.077f, -0.969f,
            -0.849f, -0.720f, -0.591f, -0.456f, -0.321f, -0.150f, 0.008f, 0.160f, 0.281f, 0.316f, 0.316f};
    private static final float[] LIGHT = new float[256];
    private static final int STEPS = 4096;
    /** The most light a pixel can hold: what the camera records as full white. */
    private static final float WHITE;
    /** The pixel value, 0 to 1, for each step of light from 0 to {@link #WHITE}. */
    private static final float[] VALUE = new float[STEPS + 1];
    static {
        for (int v = 0; v < 256; v++) {
            int low = Math.min(31, v / 8);
            int from = low * 8;
            int to = low == 31 ? 255 : from + 8;
            float t = (v - from) / (float) (to - from);
            // Counted from the camera's black: left in, that floor is multiplied up with a darker shot's
            // readings and turns strong colours grey.
            LIGHT[v] = (float) (Math.exp(CURVE[low] + t * (CURVE[low + 1] - CURVE[low])) - Math.exp(CURVE[0]));
        }
        WHITE = LIGHT[255];
        int v = 0;
        for (int i = 0; i <= STEPS; i++) {
            float light = i * WHITE / STEPS;
            while (v < 254 && LIGHT[v + 1] < light) {
                v++;
            }
            float t = (light - LIGHT[v]) / Math.max(1e-6f, LIGHT[v + 1] - LIGHT[v]);
            VALUE[i] = i == STEPS ? 1 : (v + Math.max(0, Math.min(1, t))) / 255f;
        }
    }

    private HdrMerge() {
    }

    /** What the small copies decide for every full-size pixel. */
    static final class Plan {
        int width;
        int height;
        /** The main shot. */
        int main;
        /** The other shots, lightest first. */
        int[] others;
        /** Per other shot: how many times less light it took than the main shot; under 1 for a brighter one. */
        float[] ratio;
        /** For each place of the small copy, what its light is multiplied by in the picture. */
        float[] gain;
        /** The pixel value that becomes black. */
        float black;
    }

    public static Bitmap merge(File[] shots, IntConsumer percent) throws IOException {
        int n = shots.length;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(shots[0].getPath(), bounds);
        int width = bounds.outWidth;
        int height = bounds.outHeight;
        if (width <= 0 || height <= 0) {
            throw new IOException("a shot could not be read");
        }
        float scale = Math.max(1f, Math.max(width, height) / (float) SMALL);
        int w = Math.round(width / scale);
        int h = Math.round(height / scale);
        int[][] small = new int[n][w * h];
        float[] exposure = new float[n];
        for (int i = 0; i < n; i++) {
            exposure[i] = exposure(shots[i]);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = Math.max(1, Integer.highestOneBit((int) scale));
            Bitmap part = BitmapFactory.decodeFile(shots[i].getPath(), options);
            if (part == null) {
                throw new IOException("a shot could not be read");
            }
            Bitmap fitted = Bitmap.createScaledBitmap(part, w, h, true);
            fitted.getPixels(small[i], 0, w, 0, 0, w, h);
            if (fitted != part) {
                fitted.recycle();
            }
            part.recycle();
        }
        // A gimbal holds the camera still to within a few pixels, not exactly.
        int[][] shift = drift(shots, exposure, width, height);
        for (int i = 1; i < n; i++) {
            move(small[i], w, h, Math.round(shift[i][0] / scale), Math.round(shift[i][1] / scale));
        }
        percent.accept(10);
        Plan plan = plan(small, exposure, w, h);
        percent.accept(30);

        int used = plan.others.length + 1;
        int[] source = new int[used];
        source[0] = plan.main;
        System.arraycopy(plan.others, 0, source, 1, used - 1);
        BitmapRegionDecoder[] readers = new BitmapRegionDecoder[used];
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            for (int i = 0; i < used; i++) {
                readers[i] = region(shots[source[i]]);
                if (readers[i].getWidth() != width || readers[i].getHeight() != height) {
                    throw new IOException("the shots are different sizes");
                }
            }
            int[][] band = new int[used][];
            int[] from = new int[used];
            int[] out = new int[width * BAND];
            // The main shot carries the shadows, so its grain is measured and taken out before they are lifted.
            float grain = noise(readers[0], width, height);
            int fine = Math.max(1, Math.round(width / 2400f));
            int margin = 8 * fine;
            for (int top = 0; top < height; top += BAND) {
                int rows = Math.min(BAND, height - top);
                for (int i = 0; i < used; i++) {
                    int dy = shift[source[i]][1];
                    int above = i == 0 ? Math.max(0, top - margin)
                            : Math.max(0, Math.min(height - 1, top + dy));
                    int under = i == 0 ? Math.min(height, top + rows + margin)
                            : Math.max(above + 1, Math.min(height, top + rows + dy));
                    Bitmap piece = readers[i].decodeRegion(new Rect(0, above, width, under), null);
                    band[i] = new int[width * (under - above)];
                    piece.getPixels(band[i], 0, width, 0, 0, width, under - above);
                    piece.recycle();
                    from[i] = above;
                    if (i == 0) {
                        clean(band[i], width, under - above, grain, fine);
                    }
                }
                int first = top;
                // A row for each core: the pixels do not depend on one another.
                IntStream.range(0, rows).parallel().forEach(y -> {
                    int[] pixel = new int[used];
                    float[] light = new float[3];
                    for (int x = 0; x < width; x++) {
                        for (int i = 0; i < used; i++) {
                            int[] moved = shift[source[i]];
                            int row = Math.max(0, Math.min(band[i].length / width - 1, first + y + moved[1] - from[i]));
                            pixel[i] = band[i][row * width + Math.max(0, Math.min(width - 1, x + moved[0]))];
                        }
                        out[y * width + x] = pixel(plan, pixel, light, (x + 0.5f) * plan.width / width - 0.5f,
                                (first + y + 0.5f) * plan.height / height - 0.5f);
                    }
                });
                result.setPixels(out, 0, width, 0, top, width, rows);
                percent.accept(30 + 60 * (top + rows) / height);
            }
            sharpen(result, percent);
        } catch (IOException | RuntimeException e) {
            result.recycle();
            throw e;
        } finally {
            for (BitmapRegionDecoder reader : readers) {
                if (reader != null) {
                    reader.recycle();
                }
            }
        }
        return result;
    }

    /**
     * How far each shot sits from the main one, in full-size pixels. Each is matched to the shot next to it in
     * exposure, which looks most like it, working outwards from the main shot.
     */
    private static int[][] drift(File[] shots, float[] exposure, int width, int height) throws IOException {
        int n = shots.length;
        int side = Math.min(TILE, Math.min(width, height) / 4);
        int[][][] tiles = new int[n][9][side * side];
        for (int i = 0; i < n; i++) {
            BitmapRegionDecoder reader = region(shots[i]);
            for (int t = 0; t < 9; t++) {
                int left = (width - side) * (1 + 2 * (t % 3)) / 6;
                int top = (height - side) * (1 + 2 * (t / 3)) / 6;
                Bitmap piece = reader.decodeRegion(new Rect(left, top, left + side, top + side), null);
                piece.getPixels(tiles[i][t], 0, side, 0, 0, side, side);
                piece.recycle();
            }
            reader.recycle();
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        Arrays.sort(order, (a, b) -> Float.compare(exposure[a], exposure[b]));
        int main = Arrays.asList(order).indexOf(0);
        int[][] shift = new int[n][2];
        for (int way = -1; way <= 1; way += 2) {
            for (int k = main + way; k >= 0 && k < n; k += way) {
                int[] near = shift[order[k - way]];
                int[] step = match(tiles[order[k - way]], tiles[order[k]], side);
                shift[order[k]] = new int[] {near[0] + step[0], near[1] + step[1]};
            }
        }
        return shift;
    }

    /**
     * Where in {@code other} the picture of {@code still} lies: the move under which the two differ by the most
     * even amount. Only places both show clearly are compared, and with too few of them, or no clear best
     * place, the shot is left where it is.
     */
    static int[] match(int[][] still, int[][] other, int side) {
        float[][] a = new float[still.length][];
        float[][] b = new float[still.length][];
        float[][] smallA = new float[still.length][];
        float[][] smallB = new float[still.length][];
        for (int t = 0; t < still.length; t++) {
            a[t] = clear(still[t]);
            b[t] = clear(other[t]);
            smallA[t] = quarter(a[t], side);
            smallB[t] = quarter(b[t], side);
        }
        int[] rough = best(smallA, smallB, side / 4, 0, 0, DRIFT / 4, 1);
        int[] fine = best(a, b, side, rough[0] * 4, rough[1] * 4, 4, 2);
        double moved = spread(a, b, side, fine[0], fine[1], 2);
        double stayed = spread(a, b, side, 0, 0, 2);
        return moved < 0.97 * stayed ? fine : new int[] {0, 0};
    }

    /** The logarithm of light where a pixel is neither near black nor near white, else not a number. */
    private static float[] clear(int[] pixels) {
        float[] out = new float[pixels.length];
        for (int k = 0; k < pixels.length; k++) {
            int p = pixels[k];
            int top = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255));
            out[k] = top < 24 || top > 235 ? Float.NaN
                    : (float) Math.log(0.002f + luma(LIGHT[(p >> 16) & 255], LIGHT[(p >> 8) & 255], LIGHT[p & 255]));
        }
        return out;
    }

    private static float[] quarter(float[] from, int side) {
        int small = side / 4;
        float[] to = new float[small * small];
        for (int y = 0; y < small; y++) {
            for (int x = 0; x < small; x++) {
                float sum = 0;
                for (int k = 0; k < 16; k++) {
                    sum += from[(y * 4 + k / 4) * side + x * 4 + k % 4];
                }
                to[y * small + x] = sum / 16;
            }
        }
        return to;
    }

    private static int[] best(float[][] a, float[][] b, int side, int cx, int cy, int reach, int every) {
        int width = 2 * reach + 1;
        double[] found = new double[width * width];
        IntStream.range(0, found.length).parallel().forEach(k ->
                found[k] = spread(a, b, side, cx + k % width - reach, cy + k / width - reach, every));
        int least = reach * width + reach;
        for (int k = 0; k < found.length; k++) {
            if (found[k] < found[least]) {
                least = k;
            }
        }
        return new int[] {cx + least % width - reach, cy + least / width - reach};
    }

    /** How unevenly the two differ when the second is read {@code dx}, {@code dy} further on. */
    private static double spread(float[][] a, float[][] b, int side, int dx, int dy, int every) {
        double sum = 0;
        double squares = 0;
        long count = 0;
        long places = 0;
        for (int t = 0; t < a.length; t++) {
            for (int y = Math.max(0, -dy); y < Math.min(side, side - dy); y += every) {
                for (int x = Math.max(0, -dx); x < Math.min(side, side - dx); x += every) {
                    float d = b[t][(y + dy) * side + x + dx] - a[t][y * side + x];
                    places++;
                    if (d == d) {
                        sum += d;
                        squares += d * d;
                        count++;
                    }
                }
            }
        }
        if (count < 200 || count < places / 100) {
            return Double.MAX_VALUE;
        }
        return squares / count - (sum / count) * (sum / count);
    }

    /** Reads every place of a small copy {@code dx}, {@code dy} further on. */
    private static void move(int[] pixels, int w, int h, int dx, int dy) {
        if (dx == 0 && dy == 0) {
            return;
        }
        int[] from = pixels.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = from[Math.max(0, Math.min(h - 1, y + dy)) * w
                        + Math.max(0, Math.min(w - 1, x + dx))];
            }
        }
    }

    /** Brings out fine detail, a band at a time. */
    private static void sharpen(Bitmap picture, IntConsumer percent) {
        int width = picture.getWidth();
        int height = picture.getHeight();
        int reach = 2;
        // The rows above a band have been changed by the band before it, so what they were is kept.
        int[] above = new int[0];
        for (int top = 0; top < height; top += BAND) {
            int rows = Math.min(BAND, height - top);
            int under = Math.min(height, top + rows + reach);
            int kept = above.length / width;
            int[] pixels = new int[width * (kept + under - top)];
            System.arraycopy(above, 0, pixels, 0, above.length);
            picture.getPixels(pixels, above.length, width, 0, top, width, under - top);
            above = Arrays.copyOfRange(pixels, (kept + rows - Math.min(reach, rows)) * width,
                    (kept + rows) * width);
            detail(pixels, width, kept + under - top);
            picture.setPixels(pixels, kept * width, width, 0, top, width, rows);
            percent.accept(90 + 10 * (top + rows) / height);
        }
    }

    /**
     * Raises what differs from its near surroundings. No pixel is taken past the lightest or darkest of its
     * neighbours, so edges get crisper without a pale or dark line beside them, and differences as small as
     * grain are left alone.
     */
    static void detail(int[] pixels, int width, int height) {
        int[] light = new int[pixels.length];
        for (int k = 0; k < pixels.length; k++) {
            light[k] = Math.round(255 * luma(pixels[k]));
        }
        int[] out = pixels.clone();
        IntStream.range(2, Math.max(2, height - 2)).parallel().forEach(y -> {
            for (int x = 2; x < width - 2; x++) {
                int k = y * width + x;
                int own = light[k];
                int sum = 0;
                int least = own;
                int most = own;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int v = light[k + dy * width + dx];
                        sum += v;
                        if (Math.abs(dx) < 2 && Math.abs(dy) < 2) {
                            least = Math.min(least, v);
                            most = Math.max(most, v);
                        }
                    }
                }
                float differs = own - sum / 25f;
                float raised = own + 1.5f * Math.signum(differs) * Math.max(0, Math.abs(differs) - 2);
                int change = Math.round(Math.max(least, Math.min(most, raised)) - own);
                if (change != 0) {
                    int p = pixels[k];
                    out[k] = 0xFF000000 | clamp(((p >> 16) & 255) + change) << 16
                            | clamp(((p >> 8) & 255) + change) << 8 | clamp((p & 255) + change);
                }
            }
        });
        System.arraycopy(out, 0, pixels, 0, pixels.length);
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /** The grain of a shot, from tiles spread across it. */
    private static float noise(BitmapRegionDecoder reader, int width, int height) {
        int side = Math.min(256, Math.min(width, height));
        float[] found = new float[9];
        int[] tile = new int[side * side];
        for (int i = 0; i < 9; i++) {
            int left = (width - side) * (i % 3) / 2;
            int top = (height - side) * (i / 3) / 2;
            Bitmap piece = reader.decodeRegion(new Rect(left, top, left + side, top + side), null);
            piece.getPixels(tile, 0, side, 0, 0, side, side);
            piece.recycle();
            found[i] = noise(tile, side, side);
        }
        Arrays.sort(found);
        // Texture only adds to the measure, so the quieter tiles are nearer the truth.
        return found[3];
    }

    /**
     * The spread of brightness, 0 to 1, in the quieter small squares of a picture. Squares that are black or
     * near white show no grain, so they are left out.
     */
    static float noise(int[] pixels, int width, int height) {
        float[] spread = new float[(width / 8) * (height / 8)];
        int found = 0;
        for (int top = 0; top + 8 <= height; top += 8) {
            for (int left = 0; left + 8 <= width; left += 8) {
                float sum = 0;
                float squares = 0;
                for (int y = top; y < top + 8; y++) {
                    for (int x = left; x < left + 8; x++) {
                        float v = luma(pixels[y * width + x]);
                        sum += v;
                        squares += v * v;
                    }
                }
                float mean = sum / 64;
                if (mean > 0.04f && mean < 0.8f) {
                    spread[found++] = (float) Math.sqrt(Math.max(0, squares / 64 - mean * mean));
                }
            }
        }
        if (found == 0) {
            return 0;
        }
        Arrays.sort(spread, 0, found);
        return spread[found / 4];
    }

    /**
     * Smooths grain in place and keeps edges: brightness is smoothed only where it varies no more than the
     * grain does, and colour, whose grain shows as blotches, over twice the distance.
     */
    static void clean(int[] pixels, int width, int height, float grain, int r) {
        if (grain < 0.003f) {
            return;
        }
        // A thin strip at a time, each with enough rows around it: the working numbers of a whole band of
        // a large photo do not fit in the memory an app is given.
        int reach = 6 * r;
        int[] done = new int[pixels.length];
        for (int top = 0; top < height; top += STRIP) {
            int above = Math.max(0, top - reach);
            int under = Math.min(height, top + STRIP + reach);
            int[] strip = Arrays.copyOfRange(pixels, above * width, under * width);
            cleanStrip(strip, width, under - above, grain, r);
            System.arraycopy(strip, (top - above) * width, done, top * width,
                    (Math.min(height, top + STRIP) - top) * width);
        }
        System.arraycopy(done, 0, pixels, 0, pixels.length);
    }

    private static void cleanStrip(int[] pixels, int width, int height, float grain, int r) {
        int size = width * height;
        float[] y = new float[size];
        float[] red = new float[size];
        float[] blue = new float[size];
        for (int k = 0; k < size; k++) {
            int p = pixels[k];
            y[k] = luma(p);
            red[k] = ((p >> 16) & 255) / 255f - y[k];
            blue[k] = (p & 255) / 255f - y[k];
        }
        float limit = Math.min(0.06f, 1.8f * grain);
        float[] smooth = guided(y, y, width, height, r, limit * limit);
        float[][] colour = {red, blue};
        IntStream.range(0, 2).parallel().forEach(c ->
                colour[c] = guided(smooth, colour[c], width, height, 2 * r, limit * limit));
        for (int k = 0; k < size; k++) {
            // A little of the grain stays, so smooth things do not look painted.
            float light = smooth[k] + 0.15f * (y[k] - smooth[k]);
            float cr = colour[0][k];
            float cb = colour[1][k];
            float cg = -(0.299f * cr + 0.114f * cb) / 0.587f;
            pixels[k] = 0xFF000000 | channel(light + cr) << 16 | channel(light + cg) << 8 | channel(light + cb);
        }
    }

    private static float[] guided(float[] guide, float[] value, int w, int h, int r, float eps) {
        float[][] fit = fit(guide, value, w, h, r, eps);
        float[] out = fit[0];
        for (int k = 0; k < w * h; k++) {
            out[k] = out[k] * guide[k] + fit[1][k];
        }
        return out;
    }

    /** How much light a shot took: its ISO times its shutter time. */
    private static float exposure(File shot) throws IOException {
        ExifInterface exif = new ExifInterface(shot.getPath());
        double light = exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
                * exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0);
        if (light <= 0) {
            throw new IOException("a shot does not say how it was exposed");
        }
        return (float) light;
    }

    /** Works out, from small copies, how much each place of the picture is brightened or darkened. */
    static Plan plan(int[][] shots, float[] exposure, int w, int h) {
        int n = shots.length;
        int size = w * h;
        Plan plan = new Plan();
        plan.width = w;
        plan.height = h;
        // The first shot is the main one, at the normal exposure.
        plan.main = 0;
        Integer[] order = new Integer[n - 1];
        for (int i = 1; i < n; i++) {
            order[i - 1] = i;
        }
        Arrays.sort(order, (a, b) -> Float.compare(exposure[b], exposure[a]));
        plan.others = new int[n - 1];
        plan.ratio = new float[n - 1];
        // The camera stands on a tripod, so the shots lie exactly on one another. Sliding them to fit is not
        // tried: a nearly black shot has nothing to fit by and would be slid off its place.
        for (int k = 0; k < n - 1; k++) {
            plan.others[k] = order[k];
            plan.ratio[k] = exposure[plan.main] / exposure[order[k]];
        }

        float[] light = new float[size];
        IntStream.range(0, h).parallel().forEach(y -> {
            int[] pixel = new int[n];
            float[] rgb = new float[3];
            for (int x = 0; x < w; x++) {
                pixel[0] = shots[plan.main][y * w + x];
                for (int k = 0; k < n - 1; k++) {
                    pixel[k + 1] = shots[plan.others[k]][y * w + x];
                }
                radiance(plan, pixel, rgb);
                light[y * w + x] = luma(rgb[0], rgb[1], rgb[2]);
            }
        });
        develop(plan, light, w, h);
        return plan;
    }

    /** The exposure fusion: fills in {@code plan.gain} and {@code plan.black}. */
    private static void develop(Plan plan, float[] light, int w, int h) {
        int size = w * h;
        float[] sorted = light.clone();
        Arrays.sort(sorted);
        float shadows = Math.max(1e-4f, sorted[(int) (0.25 * (size - 1))]);
        float highlights = Math.max(1e-4f, sorted[(int) (0.99 * (size - 1))]);
        // From the development that holds the brightest things to the one that opens the shadows. The limit
        // keeps a scene that is meant to be dark from being turned into day.
        double dark = LIGHT[212] / highlights;
        double bright = Math.min(12, LIGHT[120] / shadows);
        dark = Math.min(dark, bright);
        int count = Math.max(3, Math.min(7, (int) Math.ceil(Math.log(bright / dark) / Math.log(2) / 1.5) + 1));

        float[][] developed = new float[count][size];
        float[][] weight = new float[count][size];
        float[] total = new float[size];
        for (int i = 0; i < count; i++) {
            float gain = (float) (dark * Math.pow(bright / dark, i / (double) (count - 1)));
            for (int k = 0; k < size; k++) {
                float v = value(Math.min(WHITE, light[k] * gain));
                developed[i][k] = v;
                // Each development counts most where it shows a place at a middle brightness.
                weight[i][k] = (float) Math.exp(-(v - 0.5f) * (v - 0.5f) / 0.08f) + 1e-6f;
                total[k] += weight[i][k];
            }
        }
        for (float[] one : weight) {
            for (int k = 0; k < size; k++) {
                one[k] /= total[k];
            }
        }
        float[] fused = fuse(developed, weight, w, h);
        plan.gain = new float[size];
        for (int k = 0; k < size; k++) {
            float v = Math.max(0, Math.min(1, fused[k]));
            fused[k] = v;
            plan.gain[k] = (float) Math.min(bright, LIGHT[Math.round(v * 255)] / Math.max(1e-6f, light[k]));
        }
        Arrays.sort(fused);
        plan.black = Math.min(0.05f, fused[(int) (0.005 * (size - 1))]);
    }

    /**
     * Blends the pictures level by level: the fine detail of each with its weight at that fineness, the broad
     * tones with a weight softened as broadly, so no border between two of them can show.
     */
    private static float[] fuse(float[][] pictures, float[][] weights, int width, int height) {
        int levels = 1;
        while (levels < 8 && Math.min(width, height) >> levels > 3) {
            levels++;
        }
        float[][] sum = new float[levels + 1][];
        int[] wide = new int[levels + 1];
        int[] high = new int[levels + 1];
        wide[0] = width;
        high[0] = height;
        for (int l = 1; l <= levels; l++) {
            wide[l] = (wide[l - 1] + 1) / 2;
            high[l] = (high[l - 1] + 1) / 2;
        }
        for (int l = 0; l <= levels; l++) {
            sum[l] = new float[wide[l] * high[l]];
        }
        for (int i = 0; i < pictures.length; i++) {
            float[] picture = pictures[i];
            float[] weight = weights[i];
            for (int l = 0; l < levels; l++) {
                float[] smaller = down(picture, wide[l], high[l]);
                float[] back = up(smaller, wide[l], high[l]);
                for (int k = 0; k < back.length; k++) {
                    sum[l][k] += (picture[k] - back[k]) * weight[k];
                }
                picture = smaller;
                weight = down(weight, wide[l], high[l]);
            }
            for (int k = 0; k < picture.length; k++) {
                sum[levels][k] += picture[k] * weight[k];
            }
        }
        float[] out = sum[levels];
        for (int l = levels - 1; l >= 0; l--) {
            float[] wider = up(out, wide[l], high[l]);
            for (int k = 0; k < wider.length; k++) {
                sum[l][k] += wider[k];
            }
            out = sum[l];
        }
        return out;
    }

    private static final float[] SPREAD = {1, 4, 6, 4, 1};

    /** Half the size, each value the soft average around every second place. */
    private static float[] down(float[] from, int w, int h) {
        int halfW = (w + 1) / 2;
        int halfH = (h + 1) / 2;
        float[] across = new float[halfW * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < halfW; x++) {
                float sum = 0;
                for (int d = -2; d <= 2; d++) {
                    sum += SPREAD[d + 2] * from[y * w + Math.max(0, Math.min(w - 1, 2 * x + d))];
                }
                across[y * halfW + x] = sum / 16;
            }
        });
        float[] to = new float[halfW * halfH];
        IntStream.range(0, halfH).parallel().forEach(y -> {
            for (int d = -2; d <= 2; d++) {
                int row = Math.max(0, Math.min(h - 1, 2 * y + d)) * halfW;
                for (int x = 0; x < halfW; x++) {
                    to[y * halfW + x] += SPREAD[d + 2] / 16 * across[row + x];
                }
            }
        });
        return to;
    }

    /** Back to {@code w} by {@code h} from the half size, filled in smoothly. */
    private static float[] up(float[] from, int w, int h) {
        int halfW = (w + 1) / 2;
        int halfH = (h + 1) / 2;
        float[] across = new float[w * halfH];
        IntStream.range(0, halfH).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                float sum = 0;
                float share = 0;
                for (int d = -2; d <= 2; d++) {
                    int at = x + d;
                    if ((at & 1) == 0 && at >= 0 && at < w) {
                        sum += SPREAD[d + 2] * from[y * halfW + at / 2];
                        share += SPREAD[d + 2];
                    }
                }
                across[y * w + x] = sum / share;
            }
        });
        float[] to = new float[w * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            float share = 0;
            for (int d = -2; d <= 2; d++) {
                int at = y + d;
                if ((at & 1) == 0 && at >= 0 && at < h) {
                    share += SPREAD[d + 2];
                }
            }
            for (int d = -2; d <= 2; d++) {
                int at = y + d;
                if ((at & 1) == 0 && at >= 0 && at < h) {
                    for (int x = 0; x < w; x++) {
                        to[y * w + x] += SPREAD[d + 2] / share * across[at / 2 * w + x];
                    }
                }
            }
        });
        return to;
    }

    /**
     * One full-size pixel from the same place in the main shot and each other one; {@code x} and {@code y} are
     * that place in the small copy.
     */
    static int pixel(Plan plan, int[] pixels, float x, float y) {
        return pixel(plan, pixels, new float[3], x, y);
    }

    private static int pixel(Plan plan, int[] pixels, float[] light, float x, float y) {
        radiance(plan, pixels, light);
        tone(plan, light, gain(plan, x, y));
        return 0xFF000000 | channel(light[0]) << 16 | channel(light[1]) << 8 | channel(light[2]);
    }

    private static float gain(Plan plan, float x, float y) {
        float cx = Math.max(0, Math.min(plan.width - 1, x));
        float cy = Math.max(0, Math.min(plan.height - 1, y));
        int left = (int) cx;
        int top = (int) cy;
        int right = Math.min(plan.width - 1, left + 1);
        int bottom = Math.min(plan.height - 1, top + 1);
        float fx = cx - left;
        float fy = cy - top;
        float upper = plan.gain[top * plan.width + left] * (1 - fx) + plan.gain[top * plan.width + right] * fx;
        float lower = plan.gain[bottom * plan.width + left] * (1 - fx) + plan.gain[bottom * plan.width + right] * fx;
        return upper * (1 - fy) + lower * fy;
    }

    /**
     * The light of the scene at one place, 1 being about the main shot's white: every shot's own reading,
     * weighted by how much it can be trusted there.
     */
    private static void radiance(Plan plan, int[] pixels, float[] out) {
        float red = 0;
        float green = 0;
        float blue = 0;
        float total = 0;
        int count = plan.others.length;
        int first = pixels[0];
        float brightest = Math.max((first >> 16) & 255, Math.max((first >> 8) & 255, first & 255)) / 255f;
        // The darker shots are needed only where the main shot is nearly burnt out, and the brighter ones only
        // where it is dim, so that something that moved between shots does not show twice.
        float burning = step(0.65f, 0.85f, brightest);
        float dim = 1 - step(0.25f, 0.45f, brightest);
        float own = luma(LIGHT[(first >> 16) & 255], LIGHT[(first >> 8) & 255], LIGHT[first & 255]);
        for (int i = 0; i <= count; i++) {
            int p = pixels[i];
            float ratio = i == 0 ? 1 : plan.ratio[i - 1];
            float top = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255)) / 255f;
            // A shot that took more light has less noise and counts for more.
            float weight = (1 - step(0.75f, 0.97f, top)) / ratio;
            // A darker shot's near black is only noise, and multiplied up it would show as bright specks.
            if (i > 0) {
                weight *= step(0.02f, 0.14f, top) * (ratio > 1 ? burning : dim);
            }
            // A brighter shot that disagrees with the main one saw something else there.
            if (ratio < 1) {
                float seen = ratio * luma(LIGHT[(p >> 16) & 255], LIGHT[(p >> 8) & 255], LIGHT[p & 255]);
                weight *= 1 - step(0.5f, 1.2f, (float) Math.abs(Math.log((seen + 0.01f) / (own + 0.01f))));
            }
            // Where every shot is burnt out the darkest still knows best.
            if (i == count) {
                weight += 1e-5f / ratio;
            }
            red += weight * ratio * LIGHT[(p >> 16) & 255];
            green += weight * ratio * LIGHT[(p >> 8) & 255];
            blue += weight * ratio * LIGHT[p & 255];
            total += weight;
        }
        // Black in a shot that stands alone there: nothing else has anything to say.
        if (total <= 0) {
            total = 1;
            red = LIGHT[(first >> 16) & 255];
            green = LIGHT[(first >> 8) & 255];
            blue = LIGHT[first & 255];
        }
        // A place burnt out in the main shot is at least as bright as its white.
        float burnt = step(0.85f, 0.97f, brightest);
        out[0] = Math.max(red / total, burnt * LIGHT[(first >> 16) & 255]);
        out[1] = Math.max(green / total, burnt * LIGHT[(first >> 8) & 255]);
        out[2] = Math.max(blue / total, burnt * LIGHT[first & 255]);
    }

    /** Turns light in the scene into pixel values 0 to 1, in place, keeping each colour's balance. */
    private static void tone(Plan plan, float[] rgb, float gain) {
        float r = rgb[0] * gain;
        float g = rgb[1] * gain;
        float b = rgb[2] * gain;
        float most = Math.max(r, Math.max(g, b));
        if (most > WHITE) {
            // All three down together, so the colour stays: pulling towards grey leaves pale blotches on
            // strongly coloured things.
            float fit = WHITE / most;
            r *= fit;
            g *= fit;
            b *= fit;
        }
        rgb[0] = black(plan, value(r));
        rgb[1] = black(plan, value(g));
        rgb[2] = black(plan, value(b));
    }

    private static float black(Plan plan, float value) {
        return Math.max(0, Math.min(1, (value - plan.black) / (1 - plan.black)));
    }

    private static float value(float light) {
        return VALUE[Math.max(0, Math.min(STEPS, Math.round(light / WHITE * STEPS)))];
    }

    private static int channel(float value) {
        return Math.max(0, Math.min(255, Math.round(value * 255)));
    }

    /** 0 below {@code from}, 1 above {@code to}, and a soft rise between. */
    private static float step(float from, float to, float value) {
        float t = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

    private static float luma(int p) {
        return (0.299f * ((p >> 16) & 255) + 0.587f * ((p >> 8) & 255) + 0.114f * (p & 255)) / 255f;
    }

    private static float luma(float red, float green, float blue) {
        return 0.299f * red + 0.587f * green + 0.114f * blue;
    }

    // The replacement needs Android 12; this one works on every version the app runs on.
    @SuppressWarnings("deprecation")
    private static BitmapRegionDecoder region(File file) throws IOException {
        return BitmapRegionDecoder.newInstance(file.getPath(), false);
    }

    /** The guided filter's slope and offset at every place. */
    private static float[][] fit(float[] guide, float[] value, int w, int h, int r, float eps) {
        float[] product = new float[w * h];
        float[] square = new float[w * h];
        for (int k = 0; k < w * h; k++) {
            product[k] = guide[k] * value[k];
            square[k] = guide[k] * guide[k];
        }
        float[] meanGuide = box(guide, w, h, r);
        float[] meanValue = box(value, w, h, r);
        float[] meanProduct = box(product, w, h, r);
        float[] meanSquare = box(square, w, h, r);
        float[] slope = new float[w * h];
        float[] offset = new float[w * h];
        for (int k = 0; k < w * h; k++) {
            float spread = Math.max(0, meanSquare[k] - meanGuide[k] * meanGuide[k]);
            slope[k] = (meanProduct[k] - meanGuide[k] * meanValue[k]) / (spread + eps);
            offset[k] = meanValue[k] - slope[k] * meanGuide[k];
        }
        return new float[][] {box(slope, w, h, r), box(offset, w, h, r)};
    }

    /** The average of the square of side 2r+1 around each place, cut off at the borders. */
    private static float[] box(float[] from, int w, int h, int r) {
        double[] sum = new double[(w + 1) * (h + 1)];
        for (int y = 0; y < h; y++) {
            double row = 0;
            for (int x = 0; x < w; x++) {
                row += from[y * w + x];
                sum[(y + 1) * (w + 1) + x + 1] = sum[y * (w + 1) + x + 1] + row;
            }
        }
        float[] to = new float[w * h];
        for (int y = 0; y < h; y++) {
            int top = Math.max(0, y - r);
            int bottom = Math.min(h, y + r + 1);
            for (int x = 0; x < w; x++) {
                int left = Math.max(0, x - r);
                int right = Math.min(w, x + r + 1);
                double inside = sum[bottom * (w + 1) + right] - sum[top * (w + 1) + right]
                        - sum[bottom * (w + 1) + left] + sum[top * (w + 1) + left];
                to[y * w + x] = (float) (inside / ((bottom - top) * (right - left)));
            }
        }
        return to;
    }
}
