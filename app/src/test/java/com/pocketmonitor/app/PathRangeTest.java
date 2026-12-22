package com.pocketmonitor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PathRangeTest {
    @Test public void nothingOnOrOffThePadAsksForMoreThanTheGimbalCanDo() {
        for (float v = -0.5f; v <= 1.5f; v += 0.05f) {
            float pan = PathFollower.panOf(v);
            float tilt = PathFollower.tiltOf(v);
            assertTrue(pan >= PathFollower.PAN_MIN + PathFollower.PAN_MARGIN - 1e-3);
            assertTrue(pan <= PathFollower.PAN_MAX - PathFollower.PAN_MARGIN + 1e-3);
            assertTrue(tilt >= PathFollower.TILT_MIN + PathFollower.TILT_MARGIN - 1e-3);
            assertTrue(tilt <= PathFollower.TILT_MAX - PathFollower.TILT_MARGIN + 1e-3);
        }
    }

    @Test public void thePadRunsFromOneEndOfTheRangeToTheOther() {
        assertEquals(PathFollower.PAN_LOW, PathFollower.panOf(0), 1e-3);
        assertEquals(PathFollower.PAN_HIGH, PathFollower.panOf(1), 1e-3);
        assertEquals(0.5f, PathFollower.xOf(PathFollower.panOf(0.5f)), 1e-3);
        assertEquals(1f, PathFollower.xOf(PathFollower.PAN_MAX), 1e-6);
    }
}
