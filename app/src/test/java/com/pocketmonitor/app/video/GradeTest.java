package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GradeTest {
    private static float[] run(Grade g, float r, float gr, float b) {
        float[] rgb = {r, gr, b};
        g.apply(rgb);
        return rgb;
    }

    @Test public void neutralChangesNothing() {
        Grade g = new Grade();
        assertTrue(g.isNeutral());
        float[] out = run(g, 0.2f, 0.5f, 0.8f);
        assertEquals(0.2f, out[0], 1e-6);
        assertEquals(0.5f, out[1], 1e-6);
        assertEquals(0.8f, out[2], 1e-6);
    }

    @Test public void exposureBrightensAndDarkens() {
        Grade g = new Grade();
        g.set(Grade.EXPOSURE, 50);
        assertTrue(run(g, 0.4f, 0.4f, 0.4f)[0] > 0.4f);
        g.set(Grade.EXPOSURE, -50);
        assertTrue(run(g, 0.4f, 0.4f, 0.4f)[0] < 0.4f);
    }

    @Test public void highlightsAffectBrightMoreThanDark() {
        Grade g = new Grade();
        g.set(Grade.HIGHLIGHTS, -80);
        float bright = 0.8f - run(g, 0.8f, 0.8f, 0.8f)[0];
        float dark = 0.15f - run(g, 0.15f, 0.15f, 0.15f)[0];
        assertTrue(bright > 0.05f);
        assertTrue(Math.abs(dark) < 0.005f);
    }

    @Test public void shadowsAffectDarkMoreThanBright() {
        Grade g = new Grade();
        g.set(Grade.SHADOWS, 80);
        float dark = run(g, 0.25f, 0.25f, 0.25f)[0] - 0.25f;
        float bright = run(g, 0.9f, 0.9f, 0.9f)[0] - 0.9f;
        assertTrue(dark > 0.05f);
        assertTrue(Math.abs(bright) < 0.005f);
    }

    @Test public void blacksAndWhitesMoveTheEnds() {
        Grade g = new Grade();
        g.set(Grade.BLACKS, 100);
        assertTrue(run(g, 0.02f, 0.02f, 0.02f)[0] > 0.08f);
        g.reset();
        g.set(Grade.WHITES, -100);
        assertTrue(run(g, 0.98f, 0.98f, 0.98f)[0] < 0.92f);
    }

    @Test public void contrastKeepsToneOrder() {
        Grade g = new Grade();
        g.set(Grade.CONTRAST, 100);
        float prev = -1;
        for (int i = 0; i <= 100; i++) {
            float v = run(g, i / 100f, i / 100f, i / 100f)[0];
            assertTrue(v >= prev - 1e-5);
            prev = v;
        }
        assertTrue(run(g, 0.7f, 0.7f, 0.7f)[0] > 0.7f);
        assertTrue(run(g, 0.3f, 0.3f, 0.3f)[0] < 0.3f);
    }

    @Test public void saturationMinusRemovesColour() {
        Grade g = new Grade();
        g.set(Grade.SATURATION, -100);
        float[] out = run(g, 0.9f, 0.4f, 0.2f);
        assertEquals(out[0], out[1], 1e-4);
        assertEquals(out[1], out[2], 1e-4);
    }

    @Test public void temperatureWarmsAndCools() {
        Grade g = new Grade();
        g.set(Grade.TEMPERATURE, 60);
        float[] warm = run(g, 0.5f, 0.5f, 0.5f);
        assertTrue(warm[0] > warm[2]);
        g.set(Grade.TEMPERATURE, -60);
        float[] cool = run(g, 0.5f, 0.5f, 0.5f);
        assertTrue(cool[2] > cool[0]);
    }

    @Test public void bakedTableIsValidAndStartsFromBase() {
        Grade g = new Grade();
        g.set(Grade.EXPOSURE, 30);
        CubeLut lut = g.bake(null);
        for (float v : lut.data) {
            assertTrue(v >= 0 && v <= 1);
        }
        CubeLut base = CubeLut.generate("inv", 17, rgb -> { rgb[0] = 1 - rgb[0]; });
        CubeLut both = new Grade().bake(base);
        float[] probe = {1f, 0.5f, 0.5f};
        both.apply(probe);
        assertEquals(0f, probe[0], 0.02f);
    }

    @Test public void mixerSaturationOnlyAffectsItsColour() {
        Grade g = new Grade();
        g.setMix(0, Grade.SAT, -100); // red
        float[] red = run(g, 0.9f, 0.1f, 0.1f);
        assertEquals(red[0], red[1], 0.02f);
        float[] blue = run(g, 0.1f, 0.1f, 0.9f);
        assertEquals(0.9f, blue[2], 0.01f);
        assertEquals(0.1f, blue[0], 0.01f);
        float[] grey = run(g, 0.5f, 0.5f, 0.5f);
        assertEquals(0.5f, grey[0], 0.005f);
    }

    @Test public void mixerHueMovesRedTowardsOrange() {
        Grade g = new Grade();
        g.setMix(0, Grade.HUE, 100);
        float[] out = run(g, 0.9f, 0.1f, 0.1f);
        assertTrue(out[1] > 0.2f);
    }

    @Test public void mixerLuminanceBrightensItsColour() {
        Grade g = new Grade();
        g.setMix(5, Grade.LUM, 100); // blue
        assertTrue(run(g, 0.1f, 0.1f, 0.6f)[2] > 0.65f);
    }

    @Test public void highlightTintAffectsBrightNotDark() {
        Grade g = new Grade();
        g.setTintHue(Grade.HIGHLIGHT_RANGE, 30);
        g.setTintSat(Grade.HIGHLIGHT_RANGE, 100);
        float[] bright = run(g, 0.85f, 0.85f, 0.85f);
        assertTrue(bright[0] > bright[2] + 0.03f);
        float[] dark = run(g, 0.08f, 0.08f, 0.08f);
        assertEquals(dark[0], dark[2], 0.005f);
    }

    @Test public void tintAndMixAreNotNeutral() {
        Grade g = new Grade();
        g.setMix(2, Grade.HUE, 10);
        assertTrue(!g.isNeutral());
        g.reset();
        g.setTintSat(0, 20);
        assertTrue(!g.isNeutral());
        g.reset();
        assertTrue(g.isNeutral());
    }

    @Test public void pickedColourMovesOnlySimilarColours() {
        Grade g = new Grade();
        int n = g.addPick(new float[] {0.8f, 0.3f, 0.2f}); // a warm red-orange
        g.setPick(n, Grade.P_SAT, -100);
        float[] same = run(g, 0.8f, 0.3f, 0.2f);
        assertEquals(same[0], same[1], 0.05f);
        float[] blue = run(g, 0.2f, 0.3f, 0.8f);
        assertEquals(0.8f, blue[2], 0.01f);
        assertEquals(0.2f, blue[0], 0.01f);
        assertTrue(!g.isNeutral());
    }

    @Test public void pickedColourBrightnessAndRange() {
        Grade g = new Grade();
        int n = g.addPick(new float[] {0.3f, 0.6f, 0.3f});
        g.setPick(n, Grade.P_LUM, 100);
        assertTrue(run(g, 0.3f, 0.6f, 0.3f)[1] > 0.75f);
        // a nearby green is moved less when the range is narrow
        g.setPick(n, Grade.P_RANGE, 0);
        float near = run(g, 0.3f, 0.6f, 0.3f)[1];
        float far = run(g, 0.25f, 0.45f, 0.4f)[1] - 0.45f;
        assertTrue(near > 0.75f);
        assertTrue(far < 0.02f);
    }

    @Test public void copyIsIndependentAndPicksReset() {
        Grade g = new Grade();
        g.addPick(new float[] {0.5f, 0.2f, 0.2f});
        g.setPick(0, Grade.P_HUE, 50);
        Grade c = g.copy();
        g.setPick(0, Grade.P_HUE, 0);
        assertEquals(50, c.getPick(0, Grade.P_HUE));
        assertTrue(g.isNeutral());
        c.reset();
        assertEquals(0, c.pickCount());
    }
}
