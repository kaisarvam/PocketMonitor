package com.pocketmonitor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SoftStickTest {
    @Test public void startsAndStopsGently() {
        SoftStick stick = new SoftStick();
        stick.push(1, 0);
        assertTrue(stick.step(0.04, 0, 0));
        assertTrue(stick.x > 0 && stick.x < 0.25);
        for (int i = 0; i < 100; i++) {
            stick.step(0.04, 0, 0);
        }
        assertEquals(SoftStick.REACH, stick.x, 0.01);
        stick.push(0, 0);
        assertTrue(stick.step(0.04, 0, 0));
        assertTrue(stick.x > 0.3);
        int steps = 1;
        while (stick.step(0.04, 0, 0)) {
            steps++;
        }
        assertEquals(0, stick.x, 0);
        assertTrue(steps * 0.04 < 1.7); // a soft stop, not a long coast
    }

    @Test public void neverPushesPastAnEndOfTheTravel() {
        SoftStick stick = new SoftStick();
        stick.push(1, 1);
        for (int i = 0; i < 100; i++) {
            stick.step(0.04, 215, 62);
        }
        assertEquals(0, stick.x, 0);
        assertEquals(0, stick.y, 0);
        stick.push(-1, -1);
        for (int i = 0; i < 100; i++) {
            stick.step(0.04, 215, 62);
        }
        assertTrue(stick.x < -0.35 && stick.y < -0.35);
    }

    @Test public void speedStepsStopAtBothEnds() {
        org.junit.Assert.assertEquals(30, SoftStick.next(SoftStick.USUAL, 1));
        org.junit.Assert.assertEquals(SoftStick.LEAST, SoftStick.next(SoftStick.LEAST, -1));
        org.junit.Assert.assertEquals(SoftStick.MOST, SoftStick.next(SoftStick.MOST, 1));
    }
}
