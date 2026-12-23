package com.pocketmonitor.app.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HdrMergeTest {
    private static final int W = 96;
    private static final int H = 72;
    /** The main shot and three darker ones: normal, medium, low, very low. */
    private static final float[] TIMES = {1f, 0.16f, 0.025f, 0.004f};

    /** What the camera would record: the curve is near enough to a 2.2 power for these pictures. */
    private static int record(double light) {
        return (int) Math.round(255 * Math.pow(Math.min(1, light), 1 / 2.2));
    }

    /** A room on the left, and on the right a view far brighter than white with stripes across it. */
    private static double scene(int x, int y) {
        int stripe = (y / 6) % 2;
        return x < W / 2 ? 0.12 + 0.06 * stripe : 8 + 14 * stripe;
    }

    private static int[] shot(float time) {
        int[] pixels = new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int v = record(scene(x, y) * time);
                pixels[y * W + x] = 0xFF000000 | v << 16 | v << 8 | v;
            }
        }
        return pixels;
    }

    private static int[] merged(int[][] shots, float[] exposure) {
        HdrMerge.Plan plan = HdrMerge.plan(shots, exposure, W, H);
        int[] out = new int[W * H];
        int[] pixel = new int[plan.others.length + 1];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                pixel[0] = shots[plan.main][y * W + x];
                for (int i = 0; i < plan.others.length; i++) {
                    pixel[i + 1] = shots[plan.others[i]][y * W + x];
                }
                out[y * W + x] = HdrMerge.pixel(plan, pixel, x, y);
            }
        }
        return out;
    }

    private static int[][] four() {
        return new int[][] {shot(TIMES[0]), shot(TIMES[1]), shot(TIMES[2]), shot(TIMES[3])};
    }

    private static int stripes(int[] picture, int x) {
        return (picture[9 * W + x] & 255) - (picture[3 * W + x] & 255);
    }

    @Test public void theViewThatIsBurntOutInTheMainShotKeepsItsStripes() {
        int[][] shots = four();
        assertEquals(0, stripes(shots[0], W - 12));
        int[] out = merged(shots, TIMES);
        assertTrue("view " + stripes(out, W - 12), stripes(out, W - 12) > 12);
        assertTrue("room " + stripes(out, 12), stripes(out, 12) > 12);
    }

    @Test public void theMainShotIsChosenAndTheOthersFollowFromLightToDark() {
        HdrMerge.Plan plan = HdrMerge.plan(four(), TIMES, W, H);
        assertEquals(0, plan.main);
        assertArrayEquals(new int[] {1, 2, 3}, plan.others);
        assertEquals(250f, plan.ratio[2], 0.1f);
    }

    @Test public void oneMaterialGetsOneColourAcrossThePicture() {
        int[][] shots = new int[4][W * H];
        for (int i = 0; i < 4; i++) {
            java.util.Arrays.fill(shots[i], 0xFF000000 | record(0.3 * TIMES[i]) * 0x10101);
        }
        int[] out = merged(shots, TIMES);
        for (int p : out) {
            assertEquals(out[0] & 255, p & 255, 1);
        }
    }

    /** No patches: within an area of one material the tone never jumps from one pixel to the next. */
    @Test public void anEvenAreaStaysEven() {
        int[] out = merged(four(), TIMES);
        for (int y = 0; y < H; y++) {
            for (int x = 1; x < W; x++) {
                if (x != W / 2) {
                    assertEquals(out[y * W + x - 1] & 255, out[y * W + x] & 255, 10);
                }
            }
        }
    }

    @Test public void aDimSceneIsOpenedAndABrightViewIsHeld() {
        int[][] shots = new int[4][W * H];
        for (int i = 0; i < 4; i++) {
            java.util.Arrays.fill(shots[i], 0xFF000000 | record(0.03 * TIMES[i]) * 0x10101);
        }
        int dim = merged(shots, TIMES)[0] & 255;
        assertTrue("dim " + dim, dim > record(0.03) + 10);
        int view = merged(four(), TIMES)[9 * W + W - 12] & 255;
        assertTrue("view " + view, view < 250);
    }

    /** Specks of noise in the darker shots do not show as bright dots in the shadows. */
    @Test public void noiseInTheDarkerShotsNeverShowsInTheShadows() {
        int[][] shots = new int[4][W * H];
        java.util.Random random = new java.util.Random(2);
        for (int i = 0; i < 4; i++) {
            for (int k = 0; k < W * H; k++) {
                int v = i == 0 ? 4 : random.nextInt(5);
                shots[i][k] = 0xFF000000 | v * 0x10101;
            }
        }
        int[] out = merged(shots, TIMES);
        for (int p : out) {
            assertEquals("speck", out[0] & 255, p & 255, 2);
        }
    }

    /** Something that moved between shots does not show through where the main shot holds the picture. */
    @Test public void whatMovedDoesNotShowTwice() {
        int[] here = {0xFF000000 | record(0.1) * 0x10101, 0xFF000000 | record(0.5 * TIMES[1]) * 0x10101,
                0xFF000000 | record(0.5 * TIMES[2]) * 0x10101, 0xFF000000 | record(0.5 * TIMES[3]) * 0x10101};
        int[] still = {here[0], 0xFF000000 | record(0.1 * TIMES[1]) * 0x10101,
                0xFF000000 | record(0.1 * TIMES[2]) * 0x10101, 0xFF000000 | record(0.1 * TIMES[3]) * 0x10101};
        HdrMerge.Plan plan = HdrMerge.plan(four(), TIMES, W, H);
        assertEquals(HdrMerge.pixel(plan, still, 12, 3), HdrMerge.pixel(plan, here, 12, 3));
    }

    /** A patchwork of blocks, seen {@code dx}, {@code dy} further on, with {@code time} of the light. */
    private static int[][] patchwork(int side, int dx, int dy, double time) {
        int[][] tiles = new int[1][side * side];
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int block = ((y - dy + 640) / 9 * 1000 + (x - dx + 640) / 9) * 0x9E3779B9;
                block = (block ^ block >>> 15) * 0x2C1B3C6D;
                int v = record((0.05 + 0.5 * ((block >>> 8) & 1023) / 1023.0) * time);
                tiles[0][y * side + x] = 0xFF000000 | v * 0x10101;
            }
        }
        return tiles;
    }

    @Test public void aDriftedShotIsFoundEvenWhenDarker() {
        assertArrayEquals(new int[] {7, -5},
                HdrMerge.match(patchwork(128, 0, 0, 1), patchwork(128, 7, -5, 0.4), 128));
    }

    @Test public void aNearlyBlackShotStaysWhereItIs() {
        assertArrayEquals(new int[] {0, 0},
                HdrMerge.match(patchwork(128, 0, 0, 1), patchwork(128, 7, -5, 0.001), 128));
    }

    @Test public void detailIsRaisedWithoutGoingPastTheNeighbours() {
        int[] pixels = new int[W * H];
        for (int k = 0; k < W * H; k++) {
            pixels[k] = 0xFF000000 | (k % W < W / 2 ? 60 : 180) * 0x10101;
        }
        int[] before = pixels.clone();
        HdrMerge.detail(pixels, W, H);
        assertArrayEquals(before, pixels);
    }

    @Test public void grainIsSmoothedAndEdgesStay() {
        int[] pixels = new int[W * H];
        java.util.Random random = new java.util.Random(1);
        for (int k = 0; k < W * H; k++) {
            int v = (k % W < W / 2 ? 60 : 180) + random.nextInt(21) - 10;
            pixels[k] = 0xFF000000 | v * 0x10101;
        }
        float grain = HdrMerge.noise(pixels, W, H);
        assertTrue("grain " + grain, grain > 0.015f && grain < 0.035f);
        HdrMerge.clean(pixels, W, H, grain, 2);
        int least = 255;
        int most = 0;
        for (int y = 10; y < H - 10; y++) {
            for (int x = 10; x < W / 2 - 10; x++) {
                least = Math.min(least, pixels[y * W + x] & 255);
                most = Math.max(most, pixels[y * W + x] & 255);
            }
        }
        assertTrue("flat " + least + " to " + most, most - least <= 11);
        int edge = (pixels[36 * W + W / 2 + 1] & 255) - (pixels[36 * W + W / 2 - 2] & 255);
        assertTrue("edge " + edge, edge > 90);
    }
}
