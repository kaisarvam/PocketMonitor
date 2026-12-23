package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SuperMeterTest {
    private static int[] flat(int bin, int white) {
        int[] bins = new int[64];
        bins[bin] = 1000 - white;
        bins[63] += white;
        return bins;
    }

    @Test public void balancedPictureIsLeftAlone() {
        assertEquals(0, SuperMeter.correction(flat(25, 0)));
    }

    @Test public void brightDarkensAndDarkBrightens() {
        assertTrue(SuperMeter.correction(flat(45, 0)) < 0);
        assertTrue(SuperMeter.correction(flat(8, 0)) > 0);
    }

    @Test public void highlightsAreHeldBackButNotAtTheCostOfTheWholePicture() {
        assertTrue(SuperMeter.correction(flat(25, 150)) < 0);
        assertTrue(SuperMeter.correction(flat(8, 200)) <= 0);
    }
}
