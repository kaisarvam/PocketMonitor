package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.util.Random;

public class SuperStitchTest {
    private static final int W = 960;
    private static final int H = 540;
    private static final double FOCAL = 60 / 37.7;
    private static final double HALF_W = Math.toRadians(28);
    private static final double HALF_H = 0.27;

    /** A wall of random grey squares at two sizes, seen from the direction of (x, y) on a plane at depth 1. */
    private static int wall(double x, double y) {
        int big = square((int) Math.floor(x * 40), (int) Math.floor(y * 40), 1);
        int small = square((int) Math.floor(x * 160), (int) Math.floor(y * 160), 2);
        int v = (big + small) / 2;
        return 0xFF000000 | v << 16 | v << 8 | v;
    }

    private static int square(int x, int y, int salt) {
        return 30 + new Random(x * 7919L + y * 104729L + salt).nextInt(196);
    }

    /** Shots of the wall, each aimed up to half a degree away from where it was asked to be. */
    private static SuperStitch.Shots shots(SuperStitch.Aim[] aims, boolean scrambled) {
        int[][] made = new int[aims.length][W * H];
        Random error = new Random(3);
        for (int i = 0; i < aims.length; i++) {
            double[] r = SuperStitch.rotation(Math.toRadians(aims[i].pan + error.nextGaussian() * 0.5),
                    Math.toRadians(aims[i].tilt + error.nextGaussian() * 0.5));
            double turned = scrambled && i == 1 ? 0.7 : 0;
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    double a = (x - (W - 1) / 2.0) / (FOCAL * W);
                    double b = (y - (H - 1) / 2.0) / (FOCAL * W);
                    double z = r[6] * a + r[7] * b + r[8];
                    made[i][y * W + x] = wall((r[0] * a + r[1] * b + r[2]) / z + turned,
                            (r[3] * a + r[4] * b + r[5]) / z);
                }
            }
        }
        return new SuperStitch.Shots() {
            @Override public int width() {
                return W;
            }

            @Override public int height() {
                return H;
            }

            @Override public int[] read(int index, int width, int height) {
                int[] out = new int[width * height];
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        out[y * width + x] = made[index][y * H / height * W + x * W / width];
                    }
                }
                return out;
            }
        };
    }

    private static final class Canvas implements SuperStitch.Sink {
        int width;
        int[] pixels;

        @Override public void size(int w, int h) {
            width = w;
            pixels = new int[w * h];
        }

        @Override public void rows(int[] argb, int top, int count) {
            System.arraycopy(argb, 0, pixels, top * width, count * width);
        }

        @Override public void read(int[] argb, int top, int count) {
            System.arraycopy(pixels, top * width, argb, 0, count * width);
        }
    }

    @Test public void shotsAreTakenInASnake() {
        SuperStitch.Aim[] aims = SuperStitch.grid(2, 24, 14);
        assertEquals(-12, aims[0].pan, 1e-9);
        assertEquals(7, aims[0].tilt, 1e-9);
        assertEquals(12, aims[1].pan, 1e-9);
        assertEquals(12, aims[2].pan, 1e-9);
        assertEquals(-7, aims[2].tilt, 1e-9);
        assertEquals(-12, aims[3].pan, 1e-9);
    }

    @Test public void fourShotsBecomeOneLargerPicture() throws IOException {
        SuperStitch.Aim[] aims = SuperStitch.grid(2, 24.2, 13.8);
        Canvas canvas = new Canvas();
        SuperStitch.Result result = SuperStitch.stitch(shots(aims, false), aims, FOCAL, 0, HALF_W, HALF_H, canvas,
                percent -> { });
        assertTrue("wider than one shot: " + result.width, result.width > W * 3 / 2);
        assertEquals(HALF_W / HALF_H, result.width / (double) result.height, 0.02);
        // Nothing left unfilled.
        for (int pixel : canvas.pixels) {
            assertEquals(0xFF, pixel >>> 24);
        }
    }

    @Test public void aWrongLensGuessIsCorrected() throws IOException {
        SuperStitch.Aim[] aims = SuperStitch.grid(2, 24.2, 13.8);
        SuperStitch.Result result = SuperStitch.stitch(shots(aims, false), aims, FOCAL * 0.91, 0, HALF_W, HALF_H,
                new Canvas(), percent -> { });
        assertEquals(2 * HALF_W * FOCAL * W, result.width, 2 * HALF_W * FOCAL * W * 0.03);
    }

    @Test public void threeColumnsAndTwoRowsAreJoined() throws IOException {
        SuperStitch.Aim[] aims = SuperStitch.grid(3, 2, 24.2, 13.8);
        SuperStitch.Result result = SuperStitch.stitch(shots(aims, false), aims, FOCAL, 0, Math.toRadians(39),
                HALF_H, new Canvas(), percent -> { });
        assertTrue("wider than two shots: " + result.width, result.width > W * 2);
    }

    @Test public void shotsThatDoNotBelongTogetherAreRefused() throws IOException {
        SuperStitch.Aim[] aims = SuperStitch.grid(2, 24.2, 13.8);
        try {
            SuperStitch.stitch(shots(aims, true), aims, FOCAL, 0, HALF_W, HALF_H, new Canvas(), percent -> { });
            fail("joined a shot of something else");
        } catch (SuperStitch.Mismatch expected) {
            assertTrue(expected.getMessage().length() > 0);
        }
    }

    @Test public void aForgivingJoinTakesShotsThatDoNotMatch() throws IOException {
        SuperStitch.Aim[] aims = SuperStitch.grid(2, 24.2, 13.8);
        Canvas canvas = new Canvas();
        SuperStitch.stitch(shots(aims, true), aims, FOCAL, 0, HALF_W, HALF_H, true, canvas, percent -> { });
        for (int pixel : canvas.pixels) {
            assertEquals(0xFF, pixel >>> 24);
        }
    }
}
