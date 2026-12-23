package com.pocketmonitor.app.video;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Joins a grid of zoomed-in shots, taken by turning the camera about one point, into one larger picture.
 *
 * <p>The turns the gimbal was asked for are only a first guess. Small patches that two neighbouring shots both
 * see are matched, and each shot's rotation, the focal length and the lens's distortion are solved from them.
 * Brightness and colour are then evened out, the joins are led along the places where the two shots agree, and
 * the picture is written one shot at a time, so that only one full-size shot is in memory.
 */
public final class SuperStitch {
    /** Width of the grey copies in which the shots are matched. */
    static final int MATCH_WIDTH = 1920;
    /** Width of the small canvas on which gains and joins are decided. */
    private static final int PLAN_WIDTH = 960;
    public static final int MAX_SHOTS = 36;
    /** About what the device can hold and save as one JPEG. */
    static final double MAX_PIXELS = 80e6;
    private static final int STRIP = 64;

    /** The shots, read one at a time. */
    public interface Shots {
        int width();

        int height();

        /** Shot {@code index} scaled to the given size, as ARGB pixels. */
        int[] read(int index, int width, int height) throws IOException;
    }

    /** Where the finished rows go. */
    public interface Sink {
        /** Called once with the picture's size, before any rows. */
        void size(int width, int height) throws IOException;

        void rows(int[] argb, int top, int count);

        /** Rows written earlier, to be mixed with the next shot. */
        void read(int[] argb, int top, int count);
    }

    /** The shots could not be lined up; the message says why, in words for the user. */
    public static final class Mismatch extends IOException {
        Mismatch(String why) {
            super(why);
        }
    }

    public static final class Result {
        public int width;
        public int height;
        /** Some overlap could not be matched and was left to the gimbal's angles. */
        public boolean unsure;
        /** Share of the overlaps, 0 to 1, where the shots disagree: something moved. */
        public float moved;
    }

    /** Pan (right) and tilt (up) in degrees, for each shot, from the middle of the grid. */
    public static final class Aim {
        public final double pan;
        public final double tilt;
        public final int column;
        public final int row;

        public Aim(double pan, double tilt, int column, int row) {
            this.pan = pan;
            this.tilt = tilt;
            this.column = column;
            this.row = row;
        }
    }

    /** A square grid, in the order it is taken. */
    public static Aim[] grid(int side, double panStep, double tiltStep) {
        return grid(side, side, panStep, tiltStep);
    }

    /** The shots in the order they are taken: row by row from the top, every second row right to left. */
    public static Aim[] grid(int columns, int rows, double panStep, double tiltStep) {
        Aim[] aims = new Aim[columns * rows];
        for (int row = 0; row < rows; row++) {
            for (int i = 0; i < columns; i++) {
                int column = row % 2 == 0 ? i : columns - 1 - i;
                aims[row * columns + i] = new Aim((column - (columns - 1) / 2.0) * panStep,
                        ((rows - 1) / 2.0 - row) * tiltStep, column, row);
            }
        }
        return aims;
    }

    /** The solved camera: one rotation a shot (camera to world), a focal length and a distortion term. */
    static final class Model {
        final double[][] r;
        /** Focal length as a share of the shot's width, so it holds at every scale. */
        double f;
        double k;

        /** @param lift how far up the middle of the grid was aimed, in degrees */
        Model(Aim[] aims, double f, double lift) {
            this.f = f;
            r = new double[aims.length][];
            // The gimbal turns about the upright, so with the camera tipped, panning also rolls the view. Each
            // rotation is taken as seen from the middle of the grid.
            double[] up = rotation(0, Math.toRadians(lift));
            for (int i = 0; i < aims.length; i++) {
                double[] to = rotation(Math.toRadians(aims[i].pan), Math.toRadians(lift + aims[i].tilt));
                double[] m = new double[9];
                for (int row = 0; row < 3; row++) {
                    for (int col = 0; col < 3; col++) {
                        m[row * 3 + col] = up[row] * to[col] + up[3 + row] * to[3 + col] + up[6 + row] * to[6 + col];
                    }
                }
                r[i] = m;
            }
        }

        private Model(Model from) {
            r = new double[from.r.length][];
            for (int i = 0; i < r.length; i++) {
                r[i] = from.r[i].clone();
            }
            f = from.f;
            k = from.k;
        }

        /** The direction seen at pixel (x, y) of shot i, which is w by h. */
        void ray(int i, double x, double y, int w, int h, double[] out) {
            double fp = f * w;
            double u = (x - (w - 1) / 2.0) / fp;
            double v = (y - (h - 1) / 2.0) / fp;
            double a = u;
            double b = v;
            for (int n = 0; n < 4; n++) {
                double scale = 1 + k * (a * a + b * b);
                a = u / scale;
                b = v / scale;
            }
            double[] m = r[i];
            out[0] = m[0] * a + m[1] * b + m[2];
            out[1] = m[3] * a + m[4] * b + m[5];
            out[2] = m[6] * a + m[7] * b + m[8];
        }

        /** Where shot i sees the direction d; false when it is behind the camera. */
        boolean pixel(int i, double dx, double dy, double dz, int w, int h, double[] out) {
            double[] m = r[i];
            double x = m[0] * dx + m[3] * dy + m[6] * dz;
            double y = m[1] * dx + m[4] * dy + m[7] * dz;
            double z = m[2] * dx + m[5] * dy + m[8] * dz;
            if (z <= 1e-6) {
                return false;
            }
            x /= z;
            y /= z;
            double scale = 1 + k * (x * x + y * y);
            out[0] = x * scale * f * w + (w - 1) / 2.0;
            out[1] = y * scale * f * w + (h - 1) / 2.0;
            return true;
        }
    }

    /** x right, y down, z forward: a turn by pan about the vertical after a lift by tilt. */
    static double[] rotation(double pan, double tilt) {
        double cp = Math.cos(pan);
        double sp = Math.sin(pan);
        double ct = Math.cos(tilt);
        double st = Math.sin(tilt);
        return new double[] {cp, sp * st, sp * ct, 0, ct, -st, -sp, cp * st, cp * ct};
    }

    private SuperStitch() {
    }

    /**
     * The finished picture is a cylinder about the upright, so that upright things stay straight however wide it
     * is: across it is the angle turned, and up it is the height on the cylinder.
     *
     * @param focal first guess of the focal length, as a share of a shot's width; the true one is found
     * @param lift  how far up the middle of the grid was aimed, in degrees
     * @param halfW half the wanted width, as an angle in radians
     * @param halfH half the wanted height on the cylinder (the tangent of the angle, when level)
     */
    public static Result stitch(Shots shots, Aim[] aims, double focal, double lift, double halfW, double halfH,
            Sink sink, IntConsumer percent) throws IOException {
        return stitch(shots, aims, focal, lift, halfW, halfH, false, sink, percent);
    }

    /**
     * @param forgiving join even where shots do not match: those are placed by the gimbal's angles, and may show
     *                  a doubled or broken edge there
     */
    public static Result stitch(Shots shots, Aim[] aims, double focal, double lift, double halfW, double halfH,
            boolean forgiving, Sink sink, IntConsumer percent) throws IOException {
        int n = aims.length;
        if (n < 2 || n > MAX_SHOTS) {
            throw new IOException("needs 2 to " + MAX_SHOTS + " shots");
        }
        int fullW = shots.width();
        int fullH = shots.height();
        int w = Math.min(MATCH_WIDTH, fullW);
        int h = Math.round(fullH * (w / (float) fullW));
        byte[][] grey = new byte[n][];
        for (int i = 0; i < n; i++) {
            grey[i] = grey(shots.read(i, w, h));
            percent.accept(2 + 18 * (i + 1) / n);
        }
        Model model = new Model(aims, focal, lift);
        boolean unsure = align(model, aims, grey, w, h, forgiving, percent);
        percent.accept(50);

        // The wanted area, or as much of it as the shots fill.
        double middle = -Math.tan(Math.toRadians(lift));
        double[] up = rotation(0, Math.toRadians(lift));
        double share = 0;
        double low = 0;
        double high = 1;
        if (covered(model, up, middle, halfW, halfH, w, h)) {
            share = 1;
        } else {
            for (int step = 0; step < 30; step++) {
                double mid = (low + high) / 2;
                if (covered(model, up, middle, halfW * mid, halfH * mid, w, h)) {
                    share = low = mid;
                } else {
                    high = mid;
                }
            }
        }
        if (share < 0.6) {
            throw new Mismatch("the shots do not cover the chosen area");
        }
        halfW *= share;
        halfH *= share;
        double fp = model.f * fullW;
        fp = Math.min(fp, Math.sqrt(MAX_PIXELS / (4 * halfW * halfH)));
        int outW = (int) Math.floor(2 * halfW * fp) / 2 * 2;
        int outH = (int) Math.floor(2 * halfH * fp) / 2 * 2;

        // Small canvas: what each shot shows where.
        // A smaller working canvas for many shots, to stay within memory.
        int pw = Math.min(n > 12 ? PLAN_WIDTH * 2 / 3 : PLAN_WIDTH, outW);
        int ph = Math.max(2, (int) Math.round(pw * halfH / halfW));
        int sw = Math.min(PLAN_WIDTH, fullW);
        int sh = Math.round(fullH * (sw / (float) fullW));
        int[][] on = new int[n][pw * ph];
        boolean[][] seen = new boolean[n][pw * ph];
        for (int i = 0; i < n; i++) {
            int[] small = shots.read(i, sw, sh);
            double[] at = new double[2];
            double[] ray = new double[3];
            for (int y = 0; y < ph; y++) {
                double dy = middle + ((y + 0.5) / ph * 2 - 1) * halfH;
                for (int x = 0; x < pw; x++) {
                    direction(up, ((x + 0.5) / pw * 2 - 1) * halfW, dy, ray);
                    if (model.pixel(i, ray[0], ray[1], ray[2], sw, sh, at) && at[0] >= 0 && at[1] >= 0
                            && at[0] <= sw - 1 && at[1] <= sh - 1) {
                        on[i][y * pw + x] = bilinear(small, sw, sh, at[0], at[1]);
                        seen[i][y * pw + x] = true;
                    }
                }
            }
        }
        float[][] gain = gains(on, seen);
        for (int i = 0; i < n; i++) {
            for (int p = 0; p < pw * ph; p++) {
                on[i][p] = scaled(on[i][p], gain[i]);
            }
        }
        percent.accept(60);

        float moved = moved(on, seen, pw, ph);
        // Where the middle of each shot lies on the canvas, which is where its joins are looked for.
        double[][] centre = new double[n][2];
        for (int i = 0; i < n; i++) {
            double[] m = model.r[i];
            double wx = up[0] * m[2] + up[1] * m[5] + up[2] * m[8];
            double wy = up[3] * m[2] + up[4] * m[5] + up[5] * m[8];
            double wz = up[6] * m[2] + up[7] * m[5] + up[8] * m[8];
            centre[i][0] = (Math.atan2(wx, wz) / halfW + 1) / 2 * pw;
            centre[i][1] = ((wy / Math.hypot(wx, wz) - middle) / halfH + 1) / 2 * ph;
        }
        int[] label = joins(on, seen, aims, centre, pw, ph);
        float[][] near = weights(label, seen, pw, ph, Math.max(1, pw / 320));
        float[][] wide = weights(label, seen, pw, ph, Math.max(4, pw / 24));
        // The broad light and colour come from a wide blend, the detail from a narrow one.
        float[][] correct = correction(on, near, wide, pw, ph);
        percent.accept(65);

        sink.size(outW, outH);
        render(shots, model, up, middle, gain, near, correct, pw, ph, halfW, halfH, outW, outH, sink, percent);
        Result result = new Result();
        result.width = outW;
        result.height = outH;
        result.moved = moved;
        result.unsure = unsure;
        return result;
    }

    // ----------------------------------------------------------------------------------------- alignment

    /** The direction, in the model's frame, of a place on the cylinder. */
    static void direction(double[] up, double angle, double height, double[] out) {
        double x = Math.sin(angle);
        double z = Math.cos(angle);
        out[0] = up[0] * x + up[3] * height + up[6] * z;
        out[1] = up[1] * x + up[4] * height + up[7] * z;
        out[2] = up[2] * x + up[5] * height + up[8] * z;
    }

    private static final class Match {
        int a;
        int b;
        double ax;
        double ay;
        double bx;
        double by;
    }

    /** @return true when some overlap could not be matched, so the joins there want a look */
    private static boolean align(Model model, Aim[] aims, byte[][] grey, int w, int h, boolean forgiving,
            IntConsumer percent) throws Mismatch {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < aims.length; i++) {
            for (int j = 0; j < aims.length; j++) {
                if (aims[j].column == aims[i].column + 1 && aims[j].row == aims[i].row
                        || aims[j].row == aims[i].row + 1 && aims[j].column == aims[i].column) {
                    pairs.add(new int[] {i, j});
                }
            }
        }
        // Fine detail only: slow changes of light across a wall would otherwise decide where shots "fit".
        byte[][] coarse = new byte[grey.length][];
        byte[][] middle = new byte[grey.length][];
        for (int i = 0; i < grey.length; i++) {
            byte[] halved = half(grey[i], w, h);
            middle[i] = detail(halved, w / 2, h / 2, 6);
            coarse[i] = detail(half(halved, w / 2, h / 2), w / 4, h / 4, 4);
        }
        // A first, coarse shift for each pair takes up the gimbal's error before patches are compared closely.
        double[][] shift = new double[pairs.size()][];
        for (int pass = 0; pass < 2; pass++) {
            for (int p = 0; p < pairs.size(); p++) {
                shift[p] = coarseShift(model, pairs.get(p)[0], pairs.get(p)[1], coarse, w / 4, h / 4);
            }
            // The gimbal turns as told, so shots lying further apart or closer than expected mean a longer or
            // shorter lens than the guess. What the camera writes in a photo can be a tenth out.
            double scale = lensScale(model, pairs, shift, w, h);
            if (pass > 0 || Math.abs(scale - 1) < 0.01) {
                break;
            }
            model.f *= scale;
        }
        Model first = new Model(model);
        List<Match> all = new ArrayList<>();
        for (int round = 0; round < 3; round++) {
            all.clear();
            int search = round == 0 ? w / 48 : round == 1 ? 8 : 4;
            for (int p = 0; p < pairs.size(); p++) {
                double[] s = round == 0 ? shift[p] : new double[2];
                List<Match> found = matches(model, pairs.get(p)[0], pairs.get(p)[1], grey, w, h, s, search);
                if (round == 0) {
                    agreeing(model, found, w, h);
                }
                all.addAll(found);
            }
            solve(model, first, all, w, h, round == 0 ? 64 : 2);
            percent.accept(25 + 8 * (round + 1));
        }
        // Overlaps that disagree: a blank or washed-out wall, something close to the lens, something that moved.
        List<int[]> good = new ArrayList<>();
        for (int[] pair : pairs) {
            if (agreement(model, pair[0], pair[1], middle, w / 2, h / 2) >= AGREE) {
                good.add(pair);
            }
        }
        // One bad overlap does not matter while the good ones still tie every shot to the others.
        boolean tied = good.size() < pairs.size() && connected(aims.length, good);
        boolean failed = false;
        if (!tied) {
            try {
                check(model, first, aims, pairs, all, middle, w / 2, h / 2);
                return false;
            } catch (Mismatch e) {
                if (!forgiving) {
                    throw e;
                }
                failed = true; // joined anyway, and reported as unchecked
            }
        }
        if (!failed && good.size() == pairs.size()) {
            return false;
        }
        for (int i = 0; i < model.r.length; i++) {
            model.r[i] = first.r[i].clone();
        }
        model.f = first.f;
        model.k = first.k;
        for (int round = 0; round < 2; round++) {
            all.clear();
            for (int[] pair : good) {
                List<Match> found = matches(model, pair[0], pair[1], grey, w, h, new double[2], round == 0 ? 8 : 4);
                all.addAll(found);
            }
            if (!all.isEmpty()) {
                solve(model, first, all, w, h, 2);
            }
        }
        return true;
    }

    /** Whether the pairs lead from every shot to every other. */
    private static boolean connected(int shots, List<int[]> pairs) {
        boolean[] reached = new boolean[shots];
        reached[0] = true;
        for (boolean grew = true; grew; ) {
            grew = false;
            for (int[] pair : pairs) {
                if (reached[pair[0]] != reached[pair[1]]) {
                    reached[pair[0]] = reached[pair[1]] = true;
                    grew = true;
                }
            }
        }
        for (boolean one : reached) {
            if (!one) {
                return false;
            }
        }
        return true;
    }

    /** How much longer the lens is than the model has it, from how far apart the pairs really lie. */
    private static double lensScale(Model model, List<int[]> pairs, double[][] shift, int w, int h) {
        List<Double> ratios = new ArrayList<>();
        double[] ray = new double[3];
        double[] at = new double[2];
        for (int p = 0; p < pairs.size(); p++) {
            if (shift[p][0] == 0 && shift[p][1] == 0) {
                continue; // nothing was found to judge by
            }
            model.ray(pairs.get(p)[0], (w - 1) / 2.0, (h - 1) / 2.0, w, h, ray);
            if (!model.pixel(pairs.get(p)[1], ray[0], ray[1], ray[2], w, h, at)) {
                continue;
            }
            double x = at[0] - (w - 1) / 2.0;
            double y = at[1] - (h - 1) / 2.0;
            ratios.add(1 + (shift[p][0] * x + shift[p][1] * y) / (x * x + y * y));
        }
        if (ratios.isEmpty()) {
            return 1;
        }
        Collections.sort(ratios);
        double middle = ratios.get(ratios.size() / 2);
        return middle > 0.8 && middle < 1.25 ? middle : 1;
    }

    /** The shift, in match pixels, that best lays shot b over what the model says it should show. */
    private static double[] coarseShift(Model model, int a, int b, byte[][] small, int w, int h) {
        double[] ray = new double[3];
        double[] at = new double[2];
        List<int[]> points = new ArrayList<>();
        for (int y = 2; y < h; y += 3) {
            for (int x = 2; x < w; x += 3) {
                model.ray(a, x, y, w, h, ray);
                if (model.pixel(b, ray[0], ray[1], ray[2], w, h, at) && at[0] >= 0 && at[1] >= 0
                        && at[0] < w && at[1] < h) {
                    points.add(new int[] {small[a][y * w + x] & 255, (int) Math.round(at[0]),
                            (int) Math.round(at[1])});
                }
            }
        }
        int reach = w / 10;
        double best = -2;
        double[] shift = new double[2];
        for (int dy = -reach; dy <= reach; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                double sa = 0;
                double sb = 0;
                double aa = 0;
                double bb = 0;
                double ab = 0;
                int count = 0;
                for (int[] p : points) {
                    int x = p[1] + dx;
                    int y = p[2] + dy;
                    if (x < 0 || y < 0 || x >= w || y >= h) {
                        continue;
                    }
                    int va = p[0];
                    int vb = small[b][y * w + x] & 255;
                    sa += va;
                    sb += vb;
                    aa += va * va;
                    bb += vb * vb;
                    ab += va * vb;
                    count++;
                }
                if (count < points.size() / 3 || count < 50) {
                    continue;
                }
                double va = aa - sa * sa / count;
                double vb = bb - sb * sb / count;
                if (va < 2.0 * count || vb < 2.0 * count) {
                    continue;
                }
                double score = (ab - sa * sb / count) / Math.sqrt(va * vb);
                if (score > best) {
                    best = score;
                    shift[0] = dx * 4;
                    shift[1] = dy * 4;
                }
            }
        }
        return best > 0.2 ? shift : new double[2];
    }

    private static final int PATCH = 12;

    private static List<Match> matches(Model model, int a, int b, byte[][] grey, int w, int h, double[] shift,
            int search) {
        List<int[]> at = new ArrayList<>();
        int step = w / 40;
        for (int y = PATCH + 2; y < h - PATCH - 2; y += step) {
            for (int x = PATCH + 2; x < w - PATCH - 2; x += step) {
                at.add(new int[] {x, y});
            }
        }
        Match[] found = new Match[at.size()];
        IntStream.range(0, at.size()).parallel().forEach(n -> {
            int x = at.get(n)[0];
            int y = at.get(n)[1];
            double[] ray = new double[3];
            double[] to = new double[2];
            model.ray(a, x, y, w, h, ray);
            if (!model.pixel(b, ray[0], ray[1], ray[2], w, h, to)) {
                return;
            }
            double cx = to[0] + shift[0];
            double cy = to[1] + shift[1];
            int margin = PATCH + search + 2;
            if (cx < margin || cy < margin || cx >= w - margin || cy >= h - margin) {
                return;
            }
            // Shot a's patch, and where each of its pixels falls in shot b before any shift.
            int size = 2 * PATCH + 1;
            double[] left = new double[size * size];
            double[] px = new double[size * size];
            double[] py = new double[size * size];
            double mean = 0;
            for (int j = 0; j < size; j++) {
                for (int i = 0; i < size; i++) {
                    int k = j * size + i;
                    left[k] = grey[a][(y + j - PATCH) * w + x + i - PATCH] & 255;
                    mean += left[k];
                    model.ray(a, x + i - PATCH, y + j - PATCH, w, h, ray);
                    model.pixel(b, ray[0], ray[1], ray[2], w, h, to);
                    px[k] = to[0] + shift[0];
                    py[k] = to[1] + shift[1];
                }
            }
            mean /= left.length;
            double var = 0;
            for (int k = 0; k < left.length; k++) {
                left[k] -= mean;
                var += left[k] * left[k];
            }
            if (var < 16.0 * left.length) {
                return; // plain wall or sky: nothing to line up by
            }
            int across = 2 * search + 1;
            double[] score = new double[across * across];
            int best = -1;
            double[] right = new double[left.length];
            for (int dy = -search; dy <= search; dy++) {
                for (int dx = -search; dx <= search; dx++) {
                    double sum = 0;
                    boolean inside = true;
                    for (int k = 0; k < right.length && inside; k++) {
                        double u = px[k] + dx;
                        double v = py[k] + dy;
                        inside = u >= 0 && v >= 0 && u < w - 1 && v < h - 1;
                        if (inside) {
                            right[k] = sample(grey[b], w, u, v);
                            sum += right[k];
                        }
                    }
                    int s = (dy + search) * across + dx + search;
                    score[s] = -2;
                    if (!inside) {
                        continue;
                    }
                    sum /= right.length;
                    double dot = 0;
                    double other = 0;
                    for (int k = 0; k < right.length; k++) {
                        double d = right[k] - sum;
                        dot += left[k] * d;
                        other += d * d;
                    }
                    if (other > 4.0 * right.length) {
                        score[s] = dot / Math.sqrt(var * other);
                        if (best < 0 || score[s] > score[best]) {
                            best = s;
                        }
                    }
                }
            }
            if (best < 0 || score[best] < 0.75) {
                return;
            }
            int bx = best % across;
            int by = best / across;
            if (bx == 0 || by == 0 || bx == across - 1 || by == across - 1) {
                return; // the true place may lie outside what was searched
            }
            Match m = new Match();
            m.a = a;
            m.b = b;
            m.ax = x;
            m.ay = y;
            int centre = PATCH * size + PATCH;
            m.bx = px[centre] + bx - search + peak(score[best - 1], score[best], score[best + 1]);
            m.by = py[centre] + by - search + peak(score[best - across], score[best], score[best + across]);
            found[n] = m;
        });
        List<Match> out = new ArrayList<>();
        for (Match m : found) {
            if (m != null) {
                out.add(m);
            }
        }
        return out;
    }

    /** Keeps the matches of one pair that are off the model by about the same amount; the rest are mistakes. */
    private static void agreeing(Model model, List<Match> matches, int w, int h) {
        if (matches.size() < 3) {
            return;
        }
        double[][] off = new double[matches.size()][2];
        double[] across = new double[off.length];
        double[] down = new double[off.length];
        for (int i = 0; i < off.length; i++) {
            residual(model, matches.get(i), w, h, off[i]);
            across[i] = off[i][0];
            down[i] = off[i][1];
        }
        Arrays.sort(across);
        Arrays.sort(down);
        double mx = across[across.length / 2];
        double my = down[down.length / 2];
        for (int i = off.length - 1; i >= 0; i--) {
            if (Math.hypot(off[i][0] - mx, off[i][1] - my) > w / 80.0) {
                matches.remove(i);
            }
        }
    }

    private static double peak(double before, double at, double after) {
        double bend = before - 2 * at + after;
        return bend < -1e-9 ? Math.max(-0.5, Math.min(0.5, 0.5 * (before - after) / bend)) : 0;
    }

    /** Levenberg-Marquardt over every shot's rotation, the focal length and the distortion. */
    private static void solve(Model model, Model first, List<Match> matches, int w, int h, double huber) {
        int shots = model.r.length;
        int n = shots * 3 + 2;
        double lambda = 1e-3;
        double cost = cost(model, first, matches, w, h, huber);
        for (int iteration = 0; iteration < 25; iteration++) {
            double[][] a = new double[n][n];
            double[] g = new double[n];
            double[] base = new double[2];
            double[] moved = new double[2];
            int[] which = new int[8];
            double[][] jac = new double[2][8];
            Model[] nudged = new Model[n];
            for (int p = 0; p < n; p++) {
                nudged[p] = new Model(model);
                nudge(nudged[p], p, 1e-6);
            }
            for (Match m : matches) {
                residual(model, m, w, h, base);
                double size = Math.hypot(base[0], base[1]);
                double weight = size <= huber ? 1 : huber / size;
                if (size > huber * 8) {
                    continue;
                }
                for (int p = 0; p < 8; p++) {
                    which[p] = p < 3 ? m.a * 3 + p : p < 6 ? m.b * 3 + p - 3 : shots * 3 + p - 6;
                    residual(nudged[which[p]], m, w, h, moved);
                    jac[0][p] = (moved[0] - base[0]) / 1e-6;
                    jac[1][p] = (moved[1] - base[1]) / 1e-6;
                }
                for (int p = 0; p < 8; p++) {
                    g[which[p]] += weight * (jac[0][p] * base[0] + jac[1][p] * base[1]);
                    for (int q = 0; q < 8; q++) {
                        a[which[p]][which[q]] += weight * (jac[0][p] * jac[0][q] + jac[1][p] * jac[1][q]);
                    }
                }
            }
            // Held loosely to what the gimbal was asked for, which also settles which way is forward.
            double[] prior = prior(model, first);
            for (int p = 0; p < n; p++) {
                double stiff = stiffness(p, shots);
                a[p][p] += stiff;
                g[p] += stiff * prior[p];
            }
            for (int p = 0; p < n; p++) {
                a[p][p] += lambda * a[p][p] + 1e-9;
                g[p] = -g[p];
            }
            double[] delta = linear(a, g);
            Model next = new Model(model);
            for (int p = 0; p < n; p++) {
                nudge(next, p, delta[p]);
            }
            double after = cost(next, first, matches, w, h, huber);
            if (after < cost) {
                System.arraycopy(next.r, 0, model.r, 0, shots);
                model.f = next.f;
                model.k = next.k;
                boolean done = cost - after < 1e-5 * cost;
                cost = after;
                lambda /= 4;
                if (done) {
                    break;
                }
            } else {
                lambda *= 8;
            }
        }
    }

    private static double stiffness(int parameter, int shots) {
        // Rotations to about 2 degrees, focal length to about 10 %, distortion to about 0.03.
        return parameter < shots * 3 ? 800 : parameter == shots * 3 ? 100 : 1100;
    }

    private static double[] prior(Model model, Model first) {
        int shots = model.r.length;
        double[] p = new double[shots * 3 + 2];
        for (int i = 0; i < shots; i++) {
            double[] m = model.r[i];
            double[] o = first.r[i];
            double[] d = new double[9];
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) {
                    d[r * 3 + c] = m[r * 3] * o[c * 3] + m[r * 3 + 1] * o[c * 3 + 1] + m[r * 3 + 2] * o[c * 3 + 2];
                }
            }
            p[i * 3] = (d[7] - d[5]) / 2;
            p[i * 3 + 1] = (d[2] - d[6]) / 2;
            p[i * 3 + 2] = (d[3] - d[1]) / 2;
        }
        p[shots * 3] = Math.log(model.f / first.f);
        p[shots * 3 + 1] = model.k;
        return p;
    }

    private static double cost(Model model, Model first, List<Match> matches, int w, int h, double huber) {
        double sum = 0;
        double[] e = new double[2];
        for (Match m : matches) {
            residual(model, m, w, h, e);
            double size = Math.min(huber * 8, Math.hypot(e[0], e[1]));
            sum += size <= huber ? size * size : huber * (2 * size - huber);
        }
        double[] prior = prior(model, first);
        for (int p = 0; p < prior.length; p++) {
            sum += stiffness(p, model.r.length) * prior[p] * prior[p];
        }
        return sum;
    }

    private static void residual(Model model, Match m, int w, int h, double[] out) {
        double[] ray = new double[3];
        model.ray(m.a, m.ax, m.ay, w, h, ray);
        if (!model.pixel(m.b, ray[0], ray[1], ray[2], w, h, out)) {
            out[0] = out[1] = 1e4;
            return;
        }
        out[0] -= m.bx;
        out[1] -= m.by;
    }

    private static void nudge(Model model, int parameter, double by) {
        int shots = model.r.length;
        if (parameter == shots * 3) {
            model.f *= Math.exp(by);
        } else if (parameter == shots * 3 + 1) {
            model.k += by;
        } else {
            int shot = parameter / 3;
            int axis = parameter % 3;
            double c = Math.cos(by);
            double s = Math.sin(by);
            int u = (axis + 1) % 3;
            int v = (axis + 2) % 3;
            double[] m = model.r[shot].clone();
            for (int col = 0; col < 3; col++) {
                double p = m[u * 3 + col];
                double q = m[v * 3 + col];
                m[u * 3 + col] = c * p - s * q;
                m[v * 3 + col] = s * p + c * q;
            }
            model.r[shot] = m;
        }
    }

    private static double[] linear(double[][] a, double[] b) {
        int n = b.length;
        for (int col = 0; col < n; col++) {
            int pivot = col;
            for (int row = col + 1; row < n; row++) {
                if (Math.abs(a[row][col]) > Math.abs(a[pivot][col])) {
                    pivot = row;
                }
            }
            double[] swap = a[col];
            a[col] = a[pivot];
            a[pivot] = swap;
            double value = b[col];
            b[col] = b[pivot];
            b[pivot] = value;
            if (Math.abs(a[col][col]) < 1e-12) {
                continue;
            }
            for (int row = col + 1; row < n; row++) {
                double factor = a[row][col] / a[col][col];
                for (int c = col; c < n; c++) {
                    a[row][c] -= factor * a[col][c];
                }
                b[row] -= factor * b[col];
            }
        }
        double[] x = new double[n];
        for (int row = n - 1; row >= 0; row--) {
            double sum = b[row];
            for (int c = row + 1; c < n; c++) {
                sum -= a[row][c] * x[c];
            }
            x[row] = Math.abs(a[row][row]) < 1e-12 ? 0 : sum / a[row][row];
        }
        return x;
    }

    /**
     * Refuses a set whose neighbouring shots, though they show detail where they overlap, do not agree there once
     * laid over each other.
     *
     * @param detail the shots' fine detail, w by h
     */
    private static void check(Model model, Model first, Aim[] aims, List<int[]> pairs, List<Match> matches,
            byte[][] detail, int w, int h) throws Mismatch {
        for (int i = 0; i < aims.length; i++) {
            double trace = 0;
            for (int k = 0; k < 9; k++) {
                trace += model.r[i][k] * first.r[i][k];
            }
            if (Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (trace - 1) / 2)))) > 6) {
                throw new Mismatch("shot " + (i + 1) + " is not where the gimbal was sent");
            }
        }
        if (matches.size() < 4 * (aims.length - 1)) {
            throw new Mismatch("there is not enough detail in the scene to line the shots up");
        }
        for (int[] pair : pairs) {
            double agreement = agreement(model, pair[0], pair[1], detail, w, h);
            if (agreement < AGREE) {
                throw new Mismatch("shots " + (pair[0] + 1) + " and " + (pair[1] + 1) + " do not line up");
            }
        }
    }

    private static final double AGREE = 0.5;

    /**
     * How alike two shots' detail is where they overlap, -1 to 1: the middle value over the blocks that have
     * something to compare. 1 when no block has.
     */
    private static double agreement(Model model, int a, int b, byte[][] detail, int w, int h) {
        double[] ray = new double[3];
        double[] at = new double[2];
        List<Double> scores = new ArrayList<>();
        int size = 24;
        for (int top = 0; top + size <= h; top += size) {
            for (int left = 0; left + size <= w; left += size) {
                double sa = 0;
                double sb = 0;
                double aa = 0;
                double bb = 0;
                double ab = 0;
                int count = 0;
                for (int y = top; y < top + size; y++) {
                    for (int x = left; x < left + size; x++) {
                        model.ray(a, x, y, w, h, ray);
                        if (!model.pixel(b, ray[0], ray[1], ray[2], w, h, at) || at[0] < 0 || at[1] < 0
                                || at[0] >= w - 1 || at[1] >= h - 1) {
                            continue;
                        }
                        double va = (detail[a][y * w + x] & 255) - 128;
                        double vb = sample(detail[b], w, at[0], at[1]) - 128;
                        sa += va;
                        sb += vb;
                        aa += va * va;
                        bb += vb * vb;
                        ab += va * vb;
                        count++;
                    }
                }
                if (count < size * size * 3 / 4) {
                    continue;
                }
                double va = aa - sa * sa / count;
                double vb = bb - sb * sb / count;
                // Only blocks with clear detail in one shot at least; grain alone says nothing.
                if (Math.max(va, vb) < 100.0 * count) {
                    continue;
                }
                scores.add((ab - sa * sb / count) / Math.sqrt(Math.max(1, va) * Math.max(1, vb)));
            }
        }
        if (scores.size() < 3) {
            return 1;
        }
        Collections.sort(scores);
        return scores.get(scores.size() / 2);
    }

    /** Each pixel less the average around it, centred on 128. */
    private static byte[] detail(byte[] grey, int w, int h, int radius) {
        float[] values = new float[grey.length];
        for (int i = 0; i < grey.length; i++) {
            values[i] = grey[i] & 255;
        }
        float[] smooth = blur(values, w, h, radius);
        byte[] out = new byte[grey.length];
        for (int i = 0; i < grey.length; i++) {
            out[i] = (byte) clamp(128 + values[i] - smooth[i]);
        }
        return out;
    }

    // ------------------------------------------------------------------------------- exposure and joins

    private static boolean covered(Model model, double[] up, double middle, double halfW, double halfH, int w,
            int h) {
        double[] at = new double[2];
        double[] ray = new double[3];
        int steps = 96;
        for (int j = 0; j <= steps; j++) {
            for (int i = 0; i <= steps; i++) {
                // The edge finely, the inside coarsely: a hole inside would need the shots not to overlap.
                if (i > 0 && i < steps && j > 0 && j < steps && (i % 4 != 0 || j % 4 != 0)) {
                    continue;
                }
                direction(up, (i * 2.0 / steps - 1) * halfW, middle + (j * 2.0 / steps - 1) * halfH, ray);
                boolean seen = false;
                for (int s = 0; s < model.r.length && !seen; s++) {
                    seen = model.pixel(s, ray[0], ray[1], ray[2], w, h, at) && at[0] >= 1 && at[1] >= 1
                            && at[0] <= w - 2 && at[1] <= h - 2;
                }
                if (!seen) {
                    return false;
                }
            }
        }
        return true;
    }

    /** One gain per shot and colour, so that shared ground has the same level in each. */
    private static float[][] gains(int[][] on, boolean[][] seen) {
        int n = on.length;
        float[][] gain = new float[n][3];
        for (int c = 0; c < 3; c++) {
            int shift = 16 - 8 * c;
            double[][] a = new double[n][n];
            double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    double si = 0;
                    double sj = 0;
                    int count = 0;
                    for (int p = 0; p < on[i].length; p++) {
                        if (!seen[i][p] || !seen[j][p]) {
                            continue;
                        }
                        int vi = on[i][p] >> shift & 255;
                        int vj = on[j][p] >> shift & 255;
                        if (vi < 8 || vj < 8 || vi > 247 || vj > 247) {
                            continue;
                        }
                        si += vi;
                        sj += vj;
                        count++;
                    }
                    if (count < 100) {
                        continue;
                    }
                    double d = Math.log(sj / si); // log gain of i minus log gain of j
                    a[i][i] += 1;
                    a[j][j] += 1;
                    a[i][j] -= 1;
                    a[j][i] -= 1;
                    b[i] += d;
                    b[j] -= d;
                }
            }
            for (int i = 0; i < n; i++) {
                a[i][i] += 0.05;
            }
            double[] x = linear(a, b);
            for (int i = 0; i < n; i++) {
                gain[i][c] = (float) Math.max(0.8, Math.min(1.25, Math.exp(x[i])));
            }
        }
        return gain;
    }

    private static float moved(int[][] on, boolean[][] seen, int w, int h) {
        int shared = 0;
        int different = 0;
        for (int y = 4; y < h - 4; y += 8) {
            for (int x = 4; x < w - 4; x += 8) {
                for (int i = 0; i < on.length; i++) {
                    for (int j = i + 1; j < on.length; j++) {
                        double d = 0;
                        boolean whole = true;
                        for (int v = -3; v <= 3 && whole; v++) {
                            for (int u = -3; u <= 3 && whole; u++) {
                                int p = (y + v) * w + x + u;
                                whole = seen[i][p] && seen[j][p];
                                if (whole) {
                                    d += luma(on[i][p]) - luma(on[j][p]);
                                }
                            }
                        }
                        if (whole) {
                            shared++;
                            if (Math.abs(d / 49) > 14) {
                                different++;
                            }
                        }
                    }
                }
            }
        }
        return shared == 0 ? 0 : different / (float) shared;
    }

    /**
     * Which shot each place of the small canvas is taken from. Each join between two columns, or two rows, is
     * the path across their shared ground along which the two differ least, so it goes round things that moved
     * instead of through them.
     */
    private static int[] joins(int[][] on, boolean[][] seen, Aim[] aims, double[][] centre, int w, int h) {
        int columns = 0;
        int rows = 0;
        for (Aim aim : aims) {
            columns = Math.max(columns, aim.column + 1);
            rows = Math.max(rows, aim.row + 1);
        }
        int[][] at = new int[rows][columns];
        double[] middleX = new double[columns];
        double[] middleY = new double[rows];
        for (int i = 0; i < aims.length; i++) {
            at[aims[i].row][aims[i].column] = i;
            middleX[aims[i].column] += centre[i][0] / rows;
            middleY[aims[i].row] += centre[i][1] / columns;
        }
        int[][] down = new int[columns - 1][];
        for (int c = 0; c < columns - 1; c++) {
            float[] cost = new float[w * h];
            double between = (middleX[c] + middleX[c + 1]) / 2;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float worst = -1;
                    for (int row = 0; row < rows; row++) {
                        worst = Math.max(worst, differ(on, seen, at[row][c], at[row][c + 1], y * w + x));
                    }
                    float off = (float) (Math.abs(x - between) / w);
                    cost[y * w + x] = worst < 0 ? 1000 + 1000 * off : worst + 4 * off;
                }
            }
            down[c] = path(cost, w, h, false);
        }
        int[][] across = new int[rows - 1][];
        for (int r = 0; r < rows - 1; r++) {
            float[] cost = new float[w * h];
            double between = (middleY[r] + middleY[r + 1]) / 2;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    float worst = -1;
                    for (int column = 0; column < columns; column++) {
                        worst = Math.max(worst, differ(on, seen, at[r][column], at[r + 1][column], y * w + x));
                    }
                    float off = (float) (Math.abs(y - between) / h);
                    cost[y * w + x] = worst < 0 ? 1000 + 1000 * off : worst + 4 * off;
                }
            }
            across[r] = path(cost, w, h, true);
        }
        int[] label = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int column = 0;
                while (column < columns - 1 && x >= down[column][y]) {
                    column++;
                }
                int row = 0;
                while (row < rows - 1 && y >= across[row][x]) {
                    row++;
                }
                int choice = at[row][column];
                if (!seen[choice][y * w + x]) {
                    for (int i = 0; i < aims.length; i++) {
                        if (seen[i][y * w + x]) {
                            choice = i;
                            break;
                        }
                    }
                }
                label[y * w + x] = choice;
            }
        }
        return label;
    }

    private static float differ(int[][] on, boolean[][] seen, int i, int j, int p) {
        if (!seen[i][p] || !seen[j][p]) {
            return -1;
        }
        int a = on[i][p];
        int b = on[j][p];
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
                + Math.abs((a & 255) - (b & 255));
    }

    /** The cheapest path from one side to the other: per row its column, or per column its row. */
    private static int[] path(float[] cost, int w, int h, boolean sideways) {
        int length = sideways ? w : h;
        int across = sideways ? h : w;
        float[] total = new float[length * across];
        for (int l = 0; l < length; l++) {
            for (int a = 0; a < across; a++) {
                float own = sideways ? cost[a * w + l] : cost[l * w + a];
                float best = 0;
                if (l > 0) {
                    best = total[(l - 1) * across + a];
                    if (a > 0) {
                        best = Math.min(best, total[(l - 1) * across + a - 1]);
                    }
                    if (a < across - 1) {
                        best = Math.min(best, total[(l - 1) * across + a + 1]);
                    }
                }
                total[l * across + a] = own + best;
            }
        }
        int[] out = new int[length];
        int at = 0;
        for (int a = 1; a < across; a++) {
            if (total[(length - 1) * across + a] < total[(length - 1) * across + at]) {
                at = a;
            }
        }
        out[length - 1] = at;
        for (int l = length - 2; l >= 0; l--) {
            int next = at;
            if (at > 0 && total[l * across + at - 1] < total[l * across + next]) {
                next = at - 1;
            }
            if (at < across - 1 && total[l * across + at + 1] < total[l * across + next]) {
                next = at + 1;
            }
            out[l] = at = next;
        }
        return out;
    }

    /** Each shot's share of each place: the choice of shot, softened over {@code radius}. */
    private static float[][] weights(int[] label, boolean[][] seen, int w, int h, int radius) {
        int n = seen.length;
        float[][] out = new float[n][];
        for (int i = 0; i < n; i++) {
            float[] mask = new float[w * h];
            for (int p = 0; p < mask.length; p++) {
                mask[p] = label[p] == i ? 1 : 0;
            }
            out[i] = blur(blur(mask, w, h, radius), w, h, radius);
        }
        for (int p = 0; p < w * h; p++) {
            float sum = 0;
            for (int i = 0; i < n; i++) {
                if (!seen[i][p]) {
                    out[i][p] = 0;
                }
                sum += out[i][p];
            }
            for (int i = 0; i < n; i++) {
                out[i][p] = sum > 1e-6f ? out[i][p] / sum : label[p] == i ? 1 : 0;
            }
        }
        return out;
    }

    private static float[] blur(float[] from, int w, int h, int radius) {
        float[] across = new float[w * h];
        for (int y = 0; y < h; y++) {
            float sum = 0;
            for (int x = -radius; x <= radius; x++) {
                sum += from[y * w + Math.max(0, Math.min(w - 1, x))];
            }
            for (int x = 0; x < w; x++) {
                across[y * w + x] = sum / (2 * radius + 1);
                sum += from[y * w + Math.min(w - 1, x + radius + 1)] - from[y * w + Math.max(0, x - radius)];
            }
        }
        float[] out = new float[w * h];
        for (int x = 0; x < w; x++) {
            float sum = 0;
            for (int y = -radius; y <= radius; y++) {
                sum += across[Math.max(0, Math.min(h - 1, y)) * w + x];
            }
            for (int y = 0; y < h; y++) {
                out[y * w + x] = sum / (2 * radius + 1);
                sum += across[Math.min(h - 1, y + radius + 1) * w + x] - across[Math.max(0, y - radius) * w + x];
            }
        }
        return out;
    }

    /** What to add to the narrow blend so its broad levels become those of the wide blend. */
    private static float[][] correction(int[][] on, float[][] near, float[][] wide, int w, int h) {
        float[][] out = new float[3][];
        for (int c = 0; c < 3; c++) {
            int shift = 16 - 8 * c;
            float[] difference = new float[w * h];
            for (int p = 0; p < w * h; p++) {
                float d = 0;
                for (int i = 0; i < on.length; i++) {
                    d += (wide[i][p] - near[i][p]) * (on[i][p] >> shift & 255);
                }
                difference[p] = d;
            }
            int radius = Math.max(4, w / 48);
            out[c] = blur(blur(difference, w, h, radius), w, h, radius);
        }
        return out;
    }

    // --------------------------------------------------------------------------------------- the picture

    private static void render(Shots shots, Model model, double[] up, double middle, float[][] gain, float[][] weight, float[][] correct,
            int pw, int ph, double halfW, double halfH, int outW, int outH, Sink sink, IntConsumer percent)
            throws IOException {
        int n = model.r.length;
        int fw = shots.width();
        int fh = shots.height();
        float[] sofar = new float[pw * ph];
        int[] rows = new int[outW * STRIP];
        for (int i = 0; i < n; i++) {
            int[] source = shots.read(i, fw, fh);
            // This shot's share of everything laid down so far, itself included.
            float[] alpha = new float[pw * ph];
            for (int p = 0; p < alpha.length; p++) {
                sofar[p] += weight[i][p];
                alpha[p] = sofar[p] > 1e-6f ? weight[i][p] / sofar[p] : 0;
            }
            int shot = i;
            for (int top = 0; top < outH; top += STRIP) {
                int count = Math.min(STRIP, outH - top);
                // Most strips of a large picture are untouched by any one shot: leave those alone.
                if (i > 0 && i < n - 1 && !any(alpha, pw, ph, top / (double) outH,
                        (top + count) / (double) outH)) {
                    continue;
                }
                if (i > 0) {
                    sink.read(rows, top, count);
                } else {
                    Arrays.fill(rows, 0xFF000000);
                }
                int from = top;
                IntStream.range(0, count).parallel().forEach(j -> {
                    int y = from + j;
                    double dy = middle + ((y + 0.5) / outH * 2 - 1) * halfH;
                    float py = (y + 0.5f) / outH * ph - 0.5f;
                    double[] at = new double[2];
                    double[] ray = new double[3];
                    float[] rgb = new float[3];
                    for (int x = 0; x < outW; x++) {
                        float px = (x + 0.5f) / outW * pw - 0.5f;
                        float a = field(alpha, pw, ph, px, py);
                        if (a <= 0.001f) {
                            continue;
                        }
                        direction(up, ((x + 0.5) / outW * 2 - 1) * halfW, dy, ray);
                        if (!model.pixel(shot, ray[0], ray[1], ray[2], fw, fh, at)) {
                            continue;
                        }
                        cubic(source, fw, fh, at[0], at[1], rgb);
                        int old = rows[j * outW + x];
                        // A shot laid where nothing is yet takes the place whole.
                        boolean empty = shot == 0 || (old >>> 24) != 0xFF;
                        float mix = empty ? 1 : a;
                        int out = 0xFF000000;
                        for (int c = 0; c < 3; c++) {
                            int bits = 16 - 8 * c;
                            float before = old >> bits & 255;
                            float value = before + (rgb[c] * gain[shot][c] - before) * mix;
                            out |= clamp(value) << bits;
                        }
                        rows[j * outW + x] = out;
                    }
                });
                if (shot == n - 1) {
                    IntStream.range(0, count).parallel().forEach(j -> {
                        float py = (from + j + 0.5f) / outH * ph - 0.5f;
                        for (int x = 0; x < outW; x++) {
                            float px = (x + 0.5f) / outW * pw - 0.5f;
                            int old = rows[j * outW + x];
                            int out = 0xFF000000;
                            for (int c = 0; c < 3; c++) {
                                int bits = 16 - 8 * c;
                                out |= clamp((old >> bits & 255) + field(correct[c], pw, ph, px, py)) << bits;
                            }
                            rows[j * outW + x] = out;
                        }
                    });
                }
                sink.rows(rows, top, count);
                percent.accept(66 + (int) (34L * (i * (long) outH + top + count) / (n * (long) outH)));
            }
        }
    }

    private static boolean any(float[] alpha, int pw, int ph, double from, double to) {
        int last = Math.min(ph - 1, (int) (to * ph) + 1);
        for (int p = Math.max(0, (int) (from * ph) - 1) * pw; p < (last + 1) * pw; p++) {
            if (alpha[p] > 0.001f) {
                return true;
            }
        }
        return false;
    }

    private static float field(float[] f, int w, int h, float x, float y) {
        x = Math.max(0, Math.min(w - 1.001f, x));
        y = Math.max(0, Math.min(h - 1.001f, y));
        int i = (int) x;
        int j = (int) y;
        float u = x - i;
        float v = y - j;
        int p = j * w + i;
        float top = f[p] + (f[p + 1] - f[p]) * u;
        float bottom = f[p + w] + (f[p + w + 1] - f[p + w]) * u;
        return top + (bottom - top) * v;
    }

    private static int clamp(float v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5f);
    }

    /** Catmull-Rom, which keeps fine detail that a straight average of four pixels would soften. */
    private static void cubic(int[] from, int w, int h, double x, double y, float[] rgb) {
        int i = (int) Math.floor(x);
        int j = (int) Math.floor(y);
        float u = (float) (x - i);
        float v = (float) (y - j);
        float r = 0;
        float g = 0;
        float b = 0;
        for (int m = -1; m <= 2; m++) {
            float wy = spline(m, v);
            int row = Math.max(0, Math.min(h - 1, j + m)) * w;
            for (int n = -1; n <= 2; n++) {
                float k = wy * spline(n, u);
                int c = from[row + Math.max(0, Math.min(w - 1, i + n))];
                r += k * (c >> 16 & 255);
                g += k * (c >> 8 & 255);
                b += k * (c & 255);
            }
        }
        rgb[0] = r;
        rgb[1] = g;
        rgb[2] = b;
    }

    private static float spline(int offset, float t) {
        switch (offset) {
            case -1: return ((-0.5f * t + 1) * t - 0.5f) * t;
            case 0: return (1.5f * t - 2.5f) * t * t + 1;
            case 1: return ((-1.5f * t + 2) * t + 0.5f) * t;
            default: return (0.5f * t - 0.5f) * t * t;
        }
    }

    private static int bilinear(int[] from, int w, int h, double x, double y) {
        int i = Math.min(w - 2, (int) x);
        int j = Math.min(h - 2, (int) y);
        double u = x - i;
        double v = y - j;
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            double top = (from[j * w + i] >> shift & 255) * (1 - u) + (from[j * w + i + 1] >> shift & 255) * u;
            double bottom = (from[(j + 1) * w + i] >> shift & 255) * (1 - u)
                    + (from[(j + 1) * w + i + 1] >> shift & 255) * u;
            out |= (int) (top * (1 - v) + bottom * v + 0.5) << shift;
        }
        return out;
    }

    private static double sample(byte[] grey, int w, double x, double y) {
        int i = (int) x;
        int j = (int) y;
        double u = x - i;
        double v = y - j;
        int p = j * w + i;
        double top = (grey[p] & 255) * (1 - u) + (grey[p + 1] & 255) * u;
        double bottom = (grey[p + w] & 255) * (1 - u) + (grey[p + w + 1] & 255) * u;
        return top * (1 - v) + bottom * v;
    }

    private static int scaled(int c, float[] gain) {
        return 0xFF000000 | clamp((c >> 16 & 255) * gain[0]) << 16 | clamp((c >> 8 & 255) * gain[1]) << 8
                | clamp((c & 255) * gain[2]);
    }

    private static int luma(int c) {
        return ((c >> 16 & 255) * 77 + (c >> 8 & 255) * 150 + (c & 255) * 29) >> 8;
    }

    private static byte[] grey(int[] argb) {
        byte[] out = new byte[argb.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) luma(argb[i]);
        }
        return out;
    }

    private static byte[] half(byte[] from, int w, int h) {
        int hw = w / 2;
        int hh = h / 2;
        byte[] out = new byte[hw * hh];
        for (int y = 0; y < hh; y++) {
            for (int x = 0; x < hw; x++) {
                int p = 2 * y * w + 2 * x;
                out[y * hw + x] = (byte) (((from[p] & 255) + (from[p + 1] & 255) + (from[p + w] & 255)
                        + (from[p + w + 1] & 255) + 2) / 4);
            }
        }
        return out;
    }
}
