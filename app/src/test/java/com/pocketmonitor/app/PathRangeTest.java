package com.pocketmonitor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PathRangeTest {
    @Test public void drawnPointsStayInsideTheSafeArea() {
        for (float v = -0.5f; v <= 1.5f; v += 0.05f) {
            assertTrue(PathFollower.clampX(v) >= PathFollower.safeX0() - 1e-6);
            assertTrue(PathFollower.clampX(v) <= PathFollower.safeX1() + 1e-6);
            assertTrue(PathFollower.clampY(v) >= PathFollower.safeY0() - 1e-6);
            assertTrue(PathFollower.clampY(v) <= PathFollower.safeY1() + 1e-6);
        }
        assertEquals(0.5f, PathFollower.clampX(0.5f), 1e-6);
    }

    @Test public void safeAreaIsInsideTheMechanicalRange() {
        float panLow = PathFollower.PAN_MIN + PathFollower.safeX0() * (PathFollower.PAN_MAX - PathFollower.PAN_MIN);
        float panHigh = PathFollower.PAN_MIN + PathFollower.safeX1() * (PathFollower.PAN_MAX - PathFollower.PAN_MIN);
        assertEquals(PathFollower.PAN_MIN + PathFollower.PAN_MARGIN, panLow, 1e-3);
        assertEquals(PathFollower.PAN_MAX - PathFollower.PAN_MARGIN, panHigh, 1e-3);
    }
}
