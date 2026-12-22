package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.StringReader;
import org.junit.Test;

public class CubeLutTest {
    private static final String SMALL = "# test\nTITLE \"Invert\"\nLUT_3D_SIZE 2\n"
            + "1 1 1\n0 1 1\n1 0 1\n0 0 1\n1 1 0\n0 1 0\n1 0 0\n0 0 0\n";

    @Test public void parsesAndLooksUpCorners() throws IOException {
        CubeLut lut = CubeLut.parse(new StringReader(SMALL));
        assertEquals("Invert", lut.title);
        assertEquals(2, lut.size);
        float[] black = {0, 0, 0};
        lut.apply(black);
        assertEquals(1f, black[0], 1e-6);
        float[] red = {1, 0, 0};
        lut.apply(red);
        assertEquals(0f, red[0], 1e-6);
        assertEquals(1f, red[1], 1e-6);
    }

    @Test public void blendsBetweenGridPoints() throws IOException {
        CubeLut lut = CubeLut.parse(new StringReader(SMALL));
        float[] grey = {0.5f, 0.5f, 0.5f};
        lut.apply(grey);
        assertEquals(0.5f, grey[0], 1e-5);
    }

    @Test public void identityLeavesColoursAlone() {
        CubeLut id = CubeLut.identity(17);
        float[] c = {0.2f, 0.55f, 0.9f};
        id.apply(c);
        assertEquals(0.2f, c[0], 1e-4);
        assertEquals(0.55f, c[1], 1e-4);
        assertEquals(0.9f, c[2], 1e-4);
    }

    @Test public void strengthZeroIsOriginalAndOneIsFull() throws IOException {
        CubeLut lut = CubeLut.parse(new StringReader(SMALL));
        float[] zero = {0, 0, 0};
        lut.mix(0f).apply(zero);
        assertEquals(0f, zero[0], 1e-6);
        float[] one = {0, 0, 0};
        lut.mix(1f).apply(one);
        assertEquals(1f, one[0], 1e-6);
        float[] half = {0, 0, 0};
        lut.mix(0.5f).apply(half);
        assertEquals(0.5f, half[0], 1e-6);
    }

    @Test public void domainIsNormalised() throws IOException {
        String text = "LUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 2 2 2\n"
                + "0 0 0\n2 0 0\n0 2 0\n2 2 0\n0 0 2\n2 0 2\n0 2 2\n2 2 2\n";
        CubeLut lut = CubeLut.parse(new StringReader(text));
        float[] c = {1, 0, 0};
        lut.apply(c);
        assertEquals(1f, c[0], 1e-6);
    }

    @Test public void refusesBadFiles() {
        String[] bad = {"LUT_1D_SIZE 4\n0 0 0\n", "LUT_3D_SIZE 2\n0 0 0\n", "0 0 0\n",
            "LUT_3D_SIZE 2\n1 2\n", "LUT_3D_SIZE 99\n"};
        for (String text : bad) {
            try {
                CubeLut.parse(new StringReader(text));
                fail("should refuse: " + text);
            } catch (IOException expected) {
                assertTrue(expected.getMessage().length() > 5);
            }
        }
    }

    @Test public void textureAndColourCubeAreTheRightShape() {
        CubeLut lut = CubeLut.identity(5);
        assertEquals(5 * 5 * 5 * 3, lut.toRgb8().length);
        int[][][] cube = lut.toColorCube();
        assertEquals(0xFFFFFFFF, cube[4][4][4]);
        assertEquals(0xFF000000, cube[0][0][0]);
        assertEquals(0xFFFF0000, cube[4][0][0]);
    }

    @Test public void looksStayInRangeAndBlackAndWhiteIsGrey() {
        for (Looks.Look look : Looks.all()) {
            CubeLut lut = look.build();
            assertEquals(33, lut.size);
            for (float v : lut.data) {
                assertTrue(v >= 0f && v <= 1f);
            }
        }
        CubeLut bw = Looks.find("Black and white").build();
        float[] c = {0.8f, 0.3f, 0.2f};
        bw.apply(c);
        assertEquals(c[0], c[1], 0.02f);
        assertEquals(c[1], c[2], 0.02f);
    }

    @Test public void looksKeepOrderOfBrightness() {
        for (Looks.Look look : Looks.all()) {
            CubeLut lut = look.build();
            float[] dark = {0.2f, 0.2f, 0.2f};
            float[] bright = {0.8f, 0.8f, 0.8f};
            lut.apply(dark);
            lut.apply(bright);
            assertTrue(look.name, (bright[0] + bright[1] + bright[2]) > (dark[0] + dark[1] + dark[2]));
        }
    }
}
