package com.pocketmonitor.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class HdrCaptureTest {
    private static String file(int number) {
        return "/DCIM/DJI_001/DJI_20261223010000_00" + number + "_D.JPG";
    }

    @Test public void onlyCertainlyNewShotsMayBeDeleted() {
        List<String> before = Arrays.asList(file(24), file(25));
        List<String> three = Arrays.asList(file(26), file(27), file(28));
        assertTrue(HdrCapture.certain(three, 3, before));
        // A shot missing, an unreadable card list, or an older file among them: keep everything.
        assertFalse(HdrCapture.certain(three.subList(0, 2), 3, before));
        assertFalse(HdrCapture.certain(three, 3, Arrays.asList()));
        assertFalse(HdrCapture.certain(Arrays.asList(file(23), file(26), file(27)), 3, before));
    }

    @Test public void onlyMergedPicturesAreMarkedHdr() {
        assertTrue(Gallery.isMerged("DJI_20261223010000_0026_D_HDR.jpg"));
        assertTrue(Gallery.isMerged("DJI_20261223010000_0026_D_HDR (1).jpg"));
        assertFalse(Gallery.isMerged("DJI_20261223010000_0026_D.JPG"));
    }

    @Test public void theLockedIsoStaysAndOnlyTheShutterChanges() {
        int[] shutters = {16000, 8000, 1000, 500, 400, 250, 200, 125, 120, 100, 60, 50, 30, 25, 15, 8};
        // Index 3 is ISO 100: the light of ISO 400 at 1/30 takes 1/8 there, and five stops less takes 1/250.
        assertArrayEquals(new int[] {3, 8}, HdrCapture.manual(400, 30, 0, 3, shutters, 0));
        assertArrayEquals(new int[] {3, 250}, HdrCapture.manual(400, 30, -15, 3, shutters, 0));
        assertArrayEquals(new int[] {5, 30}, HdrCapture.manual(400, 30, 0, 5, shutters, 0));
    }

    @Test public void theStepsStayApartWhenTheSlowestShutterIsNotEnough() {
        int[] shutters = {1000, 250, 120, 60, 30};
        assertArrayEquals(new int[] {3, 30}, HdrCapture.manual(1600, 30, 0, 3, shutters, 0));
        assertArrayEquals(new int[] {3, 120}, HdrCapture.manual(1600, 30, -6, 3, shutters, 0));
    }

    @Test public void shotsAreEvenlySpacedOnBothSidesOfTheNormalOne() {
        assertArrayEquals(new double[] {0, 1.5, -1.5, -3}, HdrCapture.plan(4, 1.5), 0);
        assertArrayEquals(new double[] {0, 6, 3, -3, -6}, HdrCapture.plan(5, 3), 0);
        assertArrayEquals(new double[] {0, 9, 6, 3, -3, -6, -9, -12}, HdrCapture.plan(8, 3), 0);
    }

    @Test public void theBrightestShotStaysWithinTheSlowestShutter() {
        int[] shutters = {1000, 500, 250, 120, 60, 30, 15, 8, 4, 2};
        // Normal would be 1/4; one stop brighter must still be possible, so normal moves to 1/4 and it to 1/2.
        assertArrayEquals(new int[] {3, 2}, HdrCapture.manual(400, 8, 3, 3, shutters, 3));
        assertArrayEquals(new int[] {3, 4}, HdrCapture.manual(400, 8, 0, 3, shutters, 3));
    }
}
