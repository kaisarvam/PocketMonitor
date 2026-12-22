package com.pocketmonitor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PathTrackTest {
    @Test public void staysOnTheLineAndKeepsToThePace() {
        PathTrack track = new PathTrack(0, 0);
        track.add(20, 0);
        track.add(20, 20);
        double before = 0;
        for (int i = 0; i < 400 && !track.finished(); i++) {
            double[] at = track.step(0.1, 4, 0.3);
            // On one side of the corner or the other, never cutting across it.
            assertTrue(Math.abs(at[1]) < 1e-9 || Math.abs(at[0] - 20) < 1e-9);
            assertTrue(track.done() - before <= 0.4 + 1e-9);
            before = track.done();
        }
        assertTrue(track.finished());
        assertEquals(20, track.at(track.length())[1], 1e-9);
    }
}
