package com.pocketmonitor.app.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class BrushTest {
    @Test public void strokesAreKeptWithTheOtherChanges() {
        String text = "0,0,0,0,0,0,0;8,0,60,50,80,100:200/300:400/";
        PhotoFix fix = PhotoFix.decode(text);
        assertEquals(1, fix.strokes.size());
        assertEquals(text, fix.encode());
    }

    @Test public void healingRemovesASpotFromAPlainArea() {
        int w = 60;
        int[] pixels = new int[w * w];
        float[] cover = new float[w * w];
        java.util.Arrays.fill(pixels, 0xFF808080);
        for (int y = 28; y < 33; y++) {
            for (int x = 28; x < 33; x++) {
                pixels[y * w + x] = 0xFF000000;
                cover[y * w + x] = 1f;
            }
        }
        assertEquals(true, Brush.patch(pixels, cover, w, w, 8));
        assertEquals(0xFF808080, pixels[30 * w + 30]);
    }

    @Test public void curvesAreStraightUntilMovedAndSurviveStorage() {
        int[] straight = PhotoFix.curveTable(new int[5]);
        for (int v = 0; v < 256; v++) {
            assertEquals(v, straight[v]);
        }
        PhotoFix fix = new PhotoFix();
        fix.curves[2][3] = 40;
        fix.keyVertical = -12;
        assertEquals(fix.encode(), PhotoFix.decode(fix.encode()).encode());
        assertEquals(-12, PhotoFix.decode(fix.encode()).keyVertical);
    }

    @Test public void noStrengthChangesNothingAndBlurKeepsFlatColour() {
        assertEquals(0xFF336699, Brush.pixel(0, 0xFF336699, 0xFF336699, 0f));
        int[] flat = {0xFF808080, 0xFF808080, 0xFF808080, 0xFF808080};
        assertArrayEquals(flat, Brush.blur(flat, 2, 2, 1));
    }
}
