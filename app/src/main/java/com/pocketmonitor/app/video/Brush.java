package com.pocketmonitor.app.video;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;

import java.util.ArrayList;
import java.util.List;

/**
 * Painted changes to parts of a photo. Strokes are kept as fractions of the unturned picture, so they stay
 * on the same spot after cropping or rotating and at any size. The person chooses the area; nothing is
 * picked out by colour.
 */
public final class Brush {
    public static final String[] NAMES = {"Lighten", "Darken", "Warmer", "Cooler", "Colour +", "Colour −",
            "Sharpen", "Blur", "Smooth skin", "Brighten face", "Eye detail", "Whiten teeth", "Blur background"};
    /** The first entries are general; the rest are the portrait tools. */
    public static final int PORTRAIT = 8;
    /** Removes what is painted over, filling it from the surroundings. Not one of {@link #NAMES}. */
    public static final int HEAL = 13;

    public static final class Stroke {
        public int effect;
        public boolean erase;
        /** Brush width in thousandths of the picture's width. */
        public int size;
        public int feather;
        public int strength;
        /** x, y pairs in ten-thousandths of the picture. */
        public final List<int[]> points = new ArrayList<>();

        String encode() {
            StringBuilder text = new StringBuilder();
            text.append(effect).append(',').append(erase ? 1 : 0).append(',').append(size).append(',')
                    .append(feather).append(',').append(strength).append(',');
            for (int[] p : points) {
                text.append(p[0]).append(':').append(p[1]).append('/');
            }
            return text.toString();
        }

        /** Null when unreadable. */
        static Stroke decode(String text) {
            String[] part = text.split(",");
            if (part.length != 6) {
                return null;
            }
            try {
                Stroke s = new Stroke();
                s.effect = Math.max(0, Math.min(HEAL, Integer.parseInt(part[0])));
                s.erase = "1".equals(part[1]);
                s.size = Integer.parseInt(part[2]);
                s.feather = Integer.parseInt(part[3]);
                s.strength = Integer.parseInt(part[4]);
                for (String pair : part[5].split("/")) {
                    String[] xy = pair.split(":");
                    s.points.add(new int[] {Integer.parseInt(xy[0]), Integer.parseInt(xy[1])});
                }
                return s;
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                return null;
            }
        }
    }

    private Brush() {
    }

    /** Paints every stroke onto a mutable bitmap of the unturned picture. */
    public static void paint(Bitmap picture, List<Stroke> strokes) {
        paint(picture, strokes, picture.getWidth());
    }

    /** @param wholeWidth the width of the whole picture, when this is only a part of it */
    public static void paint(Bitmap picture, List<Stroke> strokes, int wholeWidth) {
        for (int i = 0; i < strokes.size(); i++) {
            Stroke s = strokes.get(i);
            if (s.effect == HEAL && !s.erase) {
                List<Stroke> one = new ArrayList<>();
                one.add(s);
                for (Stroke later : strokes.subList(i + 1, strokes.size())) {
                    if (later.erase) {
                        one.add(later);
                    }
                }
                heal(picture, s, one);
            }
        }
        for (int effect = 0; effect < NAMES.length; effect++) {
            boolean used = false;
            for (Stroke s : strokes) {
                used |= !s.erase && s.effect == effect;
            }
            if (used) {
                apply(picture, effect, mask(picture.getWidth(), picture.getHeight(), effect, strokes), wholeWidth);
            }
        }
    }

    /** Works on the painted area and a border around it only. */
    private static void heal(Bitmap picture, Stroke s, List<Stroke> one) {
        int w = picture.getWidth();
        int h = picture.getHeight();
        int brush = Math.max(4, Math.round(s.size / 1000f * w));
        int left = w;
        int top = h;
        int right = 0;
        int bottom = 0;
        for (int[] p : s.points) {
            int x = Math.round(p[0] / 10_000f * w);
            int y = Math.round(p[1] / 10_000f * h);
            left = Math.min(left, x);
            right = Math.max(right, x);
            top = Math.min(top, y);
            bottom = Math.max(bottom, y);
        }
        // Room for the source to be taken from up to a few brush widths away.
        int room = brush * 5;
        left = Math.max(0, left - room);
        top = Math.max(0, top - room);
        right = Math.min(w, right + room);
        bottom = Math.min(h, bottom + room);
        int cw = right - left;
        int ch = bottom - top;
        if (cw < 2 || ch < 2) {
            return;
        }
        Bitmap mask = mask(w, h, HEAL, one);
        Bitmap part = Bitmap.createBitmap(mask, left, top, cw, ch);
        java.nio.ByteBuffer alpha = java.nio.ByteBuffer.allocate(part.getRowBytes() * ch);
        part.copyPixelsToBuffer(alpha);
        byte[] a = alpha.array();
        int stride = part.getRowBytes();
        float[] cover = new float[cw * ch];
        for (int y = 0; y < ch; y++) {
            for (int x = 0; x < cw; x++) {
                cover[y * cw + x] = (a[y * stride + x] & 0xFF) / 255f;
            }
        }
        int[] pixels = new int[cw * ch];
        picture.getPixels(pixels, 0, cw, left, top, cw, ch);
        patch(pixels, cover, cw, ch, brush);
        picture.setPixels(pixels, 0, cw, left, top, cw, ch);
    }

    /**
     * Replaces the covered pixels with a nearby patch whose surroundings match best, shifted to the
     * surrounding brightness. False when there is nowhere clean to take it from.
     */
    static boolean patch(int[] pixels, float[] cover, int w, int h, int brush) {
        int reach = Math.max(2, brush / 4);
        int step = Math.max(1, brush / 16);
        List<int[]> hole = new ArrayList<>();
        List<int[]> ring = new ArrayList<>();
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                if (cover[y * w + x] > 0.02f) {
                    hole.add(new int[] {x, y});
                } else if (near(cover, w, h, x, y, reach)) {
                    ring.add(new int[] {x, y});
                }
            }
        }
        if (hole.isEmpty() || ring.isEmpty()) {
            return false;
        }
        double best = Double.MAX_VALUE;
        int bestX = 0;
        int bestY = 0;
        float[] shift = new float[3];
        for (float far : new float[] {1.1f, 1.5f, 2.1f, 3f, 4f}) {
            for (int turn = 0; turn < 24; turn++) {
                int dx = (int) Math.round(Math.cos(turn * Math.PI / 12) * far * brush);
                int dy = (int) Math.round(Math.sin(turn * Math.PI / 12) * far * brush);
                if (!clean(hole, cover, w, h, dx, dy)) {
                    continue;
                }
                double[] sum = new double[3];
                double squares = 0;
                int count = 0;
                for (int[] p : ring) {
                    int x = p[0] + dx;
                    int y = p[1] + dy;
                    if (x < 0 || y < 0 || x >= w || y >= h || cover[y * w + x] > 0.02f) {
                        continue;
                    }
                    int to = pixels[p[1] * w + p[0]];
                    int from = pixels[y * w + x];
                    for (int c = 0; c < 3; c++) {
                        int off = ((to >> (16 - 8 * c)) & 255) - ((from >> (16 - 8 * c)) & 255);
                        sum[c] += off;
                        squares += off * off;
                    }
                    count++;
                }
                if (count < ring.size() / 2) {
                    continue;
                }
                // What is left after the overall brightness difference is allowed for.
                double score = squares;
                for (double total : sum) {
                    score -= total * total / count;
                }
                score /= count;
                if (score < best) {
                    best = score;
                    bestX = dx;
                    bestY = dy;
                    for (int c = 0; c < 3; c++) {
                        shift[c] = (float) (sum[c] / count);
                    }
                }
            }
        }
        if (best == Double.MAX_VALUE) {
            return false;
        }
        int[] before = pixels.clone();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float amount = Math.min(1f, cover[y * w + x] * 1.6f);
                int sx = x + bestX;
                int sy = y + bestY;
                if (amount == 0 || sx < 0 || sy < 0 || sx >= w || sy >= h) {
                    continue;
                }
                int p = before[y * w + x];
                int from = before[sy * w + sx];
                int out = p & 0xFF000000;
                for (int c = 0; c < 3; c++) {
                    int bits = 16 - 8 * c;
                    out |= mix((p >> bits) & 255, ((from >> bits) & 255) + shift[c], amount) << bits;
                }
                pixels[y * w + x] = out;
            }
        }
        return true;
    }

    private static boolean near(float[] cover, int w, int h, int x, int y, int reach) {
        for (int k = 0; k < 8; k++) {
            int nx = x + (int) Math.round(Math.cos(k * Math.PI / 4) * reach);
            int ny = y + (int) Math.round(Math.sin(k * Math.PI / 4) * reach);
            if (nx >= 0 && ny >= 0 && nx < w && ny < h && cover[ny * w + nx] > 0.02f) {
                return true;
            }
        }
        return false;
    }

    private static boolean clean(List<int[]> hole, float[] cover, int w, int h, int dx, int dy) {
        for (int[] p : hole) {
            int x = p[0] + dx;
            int y = p[1] + dy;
            if (x < 0 || y < 0 || x >= w || y >= h || cover[y * w + x] > 0.02f) {
                return false;
            }
        }
        return true;
    }

    /** How strongly this effect reaches each pixel; erasing strokes take it away again. */
    private static Bitmap mask(int w, int h, int effect, List<Stroke> strokes) {
        Bitmap mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        Canvas canvas = new Canvas(mask);
        for (Stroke s : strokes) {
            if (!s.erase && s.effect != effect) {
                continue;
            }
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            float width = Math.max(2f, s.size / 1000f * w);
            float soft = width / 2 * s.feather / 100f;
            paint.setStrokeWidth(Math.max(1f, width - soft));
            if (soft >= 1) {
                paint.setMaskFilter(new BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL));
            }
            paint.setAlpha(Math.round(255 * s.strength / 100f));
            if (s.erase) {
                paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            }
            Path path = new Path();
            for (int i = 0; i < s.points.size(); i++) {
                float x = s.points.get(i)[0] / 10_000f * w;
                float y = s.points.get(i)[1] / 10_000f * h;
                if (i == 0) {
                    path.moveTo(x, y);
                    path.lineTo(x + 0.1f, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            canvas.drawPath(path, paint);
        }
        return mask;
    }

    private static void apply(Bitmap picture, int effect, Bitmap mask, int wholeWidth) {
        int w = picture.getWidth();
        int h = picture.getHeight();
        int[] pixels = new int[w * h];
        picture.getPixels(pixels, 0, w, 0, 0, w, h);
        String name = NAMES[effect];
        int radius = 0;
        if (name.equals("Sharpen") || name.equals("Eye detail")) {
            radius = Math.max(1, wholeWidth / 1200);
        } else if (name.equals("Smooth skin")) {
            radius = Math.max(2, wholeWidth / 250);
        } else if (name.equals("Blur") || name.equals("Blur background")) {
            radius = Math.max(3, wholeWidth / 120);
        }
        int[] soft = radius == 0 ? null : blur(pixels, w, h, radius);
        java.nio.ByteBuffer alpha = java.nio.ByteBuffer.allocate(mask.getRowBytes() * h);
        mask.copyPixelsToBuffer(alpha);
        byte[] a = alpha.array();
        int stride = mask.getRowBytes();
        mask.recycle();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float amount = (a[y * stride + x] & 0xFF) / 255f;
                if (amount == 0) {
                    continue;
                }
                int i = y * w + x;
                pixels[i] = pixel(effect, pixels[i], soft == null ? pixels[i] : soft[i], amount);
            }
        }
        picture.setPixels(pixels, 0, w, 0, 0, w, h);
    }

    /** One pixel under the brush; {@code near} is the same spot blurred. */
    static int pixel(int effect, int p, int near, float amount) {
        float r = (p >> 16) & 255;
        float g = (p >> 8) & 255;
        float b = p & 255;
        float nr = (near >> 16) & 255;
        float ng = (near >> 8) & 255;
        float nb = near & 255;
        float luma = 0.299f * r + 0.587f * g + 0.114f * b;
        float tr = r;
        float tg = g;
        float tb = b;
        switch (NAMES[effect]) {
            case "Lighten":
                tr = lift(r, 0.45f);
                tg = lift(g, 0.45f);
                tb = lift(b, 0.45f);
                break;
            case "Darken":
                tr = r * 0.55f;
                tg = g * 0.55f;
                tb = b * 0.55f;
                break;
            case "Warmer":
                tr = r * 1.18f;
                tb = b * 0.82f;
                break;
            case "Cooler":
                tr = r * 0.82f;
                tb = b * 1.18f;
                break;
            case "Colour +":
                tr = luma + (r - luma) * 1.6f;
                tg = luma + (g - luma) * 1.6f;
                tb = luma + (b - luma) * 1.6f;
                break;
            case "Colour −":
                tr = tg = tb = luma;
                break;
            case "Sharpen":
            case "Eye detail":
                tr = r + (r - nr) * 1.5f;
                tg = g + (g - ng) * 1.5f;
                tb = b + (b - nb) * 1.5f;
                break;
            case "Blur":
            case "Blur background":
                tr = nr;
                tg = ng;
                tb = nb;
                break;
            case "Smooth skin": {
                // Small differences are pores and blemishes; large ones are edges, which stay.
                float apart = Math.abs(luma - (0.299f * nr + 0.587f * ng + 0.114f * nb));
                float keep = Math.max(0f, Math.min(1f, (apart - 12) / 30f));
                tr = nr + (r - nr) * (0.15f + 0.85f * keep);
                tg = ng + (g - ng) * (0.15f + 0.85f * keep);
                tb = nb + (b - nb) * (0.15f + 0.85f * keep);
                break;
            }
            case "Brighten face":
                tr = lift(r, 0.22f);
                tg = lift(g, 0.22f);
                tb = lift(b, 0.22f);
                break;
            case "Whiten teeth":
                tr = lift(r + (luma - r) * 0.7f, 0.18f);
                tg = lift(g + (luma - g) * 0.7f, 0.18f);
                tb = lift(b + (luma - b) * 0.7f, 0.2f);
                break;
            default:
                break;
        }
        return (p & 0xFF000000) | mix(r, tr, amount) << 16 | mix(g, tg, amount) << 8 | mix(b, tb, amount);
    }

    private static float lift(float v, float amount) {
        return v + (255 - v) * amount * (v / 255f + 0.25f);
    }

    private static int mix(float from, float to, float amount) {
        return Math.max(0, Math.min(255, Math.round(from + (to - from) * amount)));
    }

    /** A box blur, across then down, with a running sum so the radius costs nothing. */
    static int[] blur(int[] source, int w, int h, int radius) {
        int[] across = new int[source.length];
        int[] out = new int[source.length];
        for (int y = 0; y < h; y++) {
            line(source, across, y * w, 1, w, radius);
        }
        for (int x = 0; x < w; x++) {
            line(across, out, x, w, h, radius);
        }
        return out;
    }

    private static void line(int[] from, int[] to, int start, int step, int length, int radius) {
        int r = 0;
        int g = 0;
        int b = 0;
        for (int k = -radius; k <= radius; k++) {
            int p = from[start + step * Math.max(0, Math.min(length - 1, k))];
            r += (p >> 16) & 255;
            g += (p >> 8) & 255;
            b += p & 255;
        }
        int count = 2 * radius + 1;
        for (int i = 0; i < length; i++) {
            to[start + step * i] = 0xFF000000 | (r / count) << 16 | (g / count) << 8 | (b / count);
            int in = from[start + step * Math.min(length - 1, i + radius + 1)];
            int gone = from[start + step * Math.max(0, i - radius)];
            r += ((in >> 16) & 255) - ((gone >> 16) & 255);
            g += ((in >> 8) & 255) - ((gone >> 8) & 255);
            b += (in & 255) - (gone & 255);
        }
    }
}
