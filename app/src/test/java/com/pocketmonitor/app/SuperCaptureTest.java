package com.pocketmonitor.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.pocketmonitor.app.video.SuperPlan;

import org.junit.Test;

import java.util.Arrays;

public class SuperCaptureTest {
    @Test public void onlyTheShotsJustTakenAreUsed() {
        assertEquals(Arrays.asList("DJI_20261223100100_0011_D.JPG", "DJI_20261223100109_0012_D.JPG"),
                SuperCapture.ours(Arrays.asList("DJI_20261223090000_0010_D.JPG", "DJI_20261223100100_0011_D.JPG",
                        "DJI_20261223100109_0012_D.JPG"), 4));
    }

    @Test public void aGridTheGimbalCannotReachIsRefused() throws SuperPlan.Refused {
        assertNull(SuperCapture.outOfReach(SuperPlan.preset(4, false, 0)));
        assertNotNull(SuperCapture.outOfReach(SuperPlan.preset(9, false, 60)));
    }
}
