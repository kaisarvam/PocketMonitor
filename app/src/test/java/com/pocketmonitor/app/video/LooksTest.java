package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LooksTest {
    @Test public void everyLookBuildsAValidTable() {
        assertTrue(Looks.all().size() >= 14);
        for (Looks.Look look : Looks.all()) {
            CubeLut lut = look.build();
            assertEquals(33, lut.size);
            for (float v : lut.data) {
                assertTrue(look.name, v >= 0f && v <= 1f && !Float.isNaN(v));
            }
        }
    }

    @Test public void dlogVariantIsMonotonicAndBrightensFlatFootage() {
        float last = -1f;
        for (int i = 0; i <= 100; i++) {
            float[] rgb = {i / 100f, i / 100f, i / 100f};
            Looks.dlogToRec709(rgb);
            assertTrue(rgb[0] >= last - 1e-4f);
            last = rgb[0];
        }
        float[] mid = {0.40f, 0.40f, 0.40f}; // about 18% grey in D-Log
        Looks.dlogToRec709(mid);
        assertTrue("mid grey " + mid[0], mid[0] > 0.35f && mid[0] < 0.65f);
        float[] black = {0.0929f, 0.0929f, 0.0929f};
        Looks.dlogToRec709(black);
        assertTrue(black[0] < 0.05f);
    }

    @Test public void lookOnTopOfConversionKeepsSize() {
        CubeLut lut = Looks.all().get(0).build("D-Log", Looks::dlogToRec709, 65);
        assertEquals(65, lut.size);
    }

    @Test public void blendEndsMatch() {
        CubeLut a = CubeLut.identity(5);
        CubeLut b = CubeLut.generate("b", 5, rgb -> rgb[0] = 1f);
        assertEquals(a.data[0], CubeLut.blend(a, b, 0f).data[0], 1e-6f);
        assertEquals(b.data[3], CubeLut.blend(a, b, 1f).data[3], 1e-6f);
    }
}
