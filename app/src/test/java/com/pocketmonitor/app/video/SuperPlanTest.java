package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class SuperPlanTest {
    private static SuperPlan plan(double width, double height, double zoom) throws SuperPlan.Refused {
        return SuperPlan.plan(new double[] {-width / 2, height / 2}, new double[] {width / 2, -height / 2}, zoom,
                false);
    }

    @Test public void theShotsReachPastTheMarkedCorners() throws SuperPlan.Refused {
        SuperPlan p = plan(80, 30, 3);
        double across = 2 * Math.toDegrees(Math.atan(0.5 / p.focal));
        assertTrue((p.columns - 1) * p.panStep + across >= 80);
        assertTrue("shots overlap", p.panStep <= across * 0.73);
        assertEquals(Math.toRadians(40), p.halfW, 1e-9);
    }

    @Test public void moreZoomTakesMorePhotos() throws SuperPlan.Refused {
        assertTrue(plan(90, 55, 3).shots() > plan(90, 55, 1).shots());
    }

    @Test public void anAreaCanBeWiderThanTheViewAtOneTimes() throws SuperPlan.Refused {
        SuperPlan p = plan(150, 40, 1);
        assertTrue(p.columns >= 2);
        assertTrue(Math.toDegrees(2 * p.halfW) > 2 * Math.toDegrees(Math.atan(0.5 / p.focal)));
    }

    @Test public void areasThatCannotBeTakenSayWhy() {
        double[][] bad = {{2, 1, 3}, {15, 8, 3}, {200, 90, 6}};
        for (double[] b : bad) {
            try {
                plan(b[0], b[1], b[2]);
                fail("accepted " + b[0] + "x" + b[1]);
            } catch (SuperPlan.Refused expected) {
                assertTrue(expected.getMessage().length() > 0);
            }
        }
    }

    @Test public void aPlanSurvivesSaving() throws SuperPlan.Refused {
        SuperPlan p = plan(80, 30, 3);
        SuperPlan q = SuperPlan.load(p.save());
        assertEquals(p.columns, q.columns);
        assertEquals(p.panStep, q.panStep, 1e-12);
        assertEquals(p.halfH, q.halfH, 1e-12);
        assertNull(SuperPlan.load("x"));
    }

    @Test public void sixAndNinePhotosReachFurtherThanFour() {
        SuperPlan six = SuperPlan.around(90, 0, 1, false, 3, 2);
        SuperPlan nine = SuperPlan.around(90, 0, 1, false, 3, 3);
        assertEquals(6, six.shots());
        assertEquals(9, nine.shots());
        assertEquals(six.halfW, nine.halfW, 1e-9);
        assertTrue(nine.halfH > six.halfH);
    }

    @Test public void fourPhotosAroundTheViewMakeAWiderPicture() {
        SuperPlan plan = SuperPlan.around(20, 0, 3, false, 2, 2);
        assertEquals(4, plan.shots());
        double view = Math.atan(0.5 / plan.focal);
        assertEquals(1.77, plan.halfW / view, 0.03);
        assertEquals(1.6 * Math.toDegrees(view), plan.panStep, 0.01);
    }

    @Test public void onlyGridsTheGimbalCanSweepAtThatZoomAreOffered() {
        assertTrue(SuperPlan.fits(3, 3, 1, false));
        assertFalse(SuperPlan.fits(4, 4, 1, false));
        assertFalse(SuperPlan.fits(6, 6, 1, false));
        assertTrue(SuperPlan.fits(6, 6, 3, false));
        assertTrue(SuperPlan.fits(4, 3, 1, false));
        assertFalse(SuperPlan.fits(5, 3, 1, false));
    }

    @Test public void aGridAimedNearTheEndOfTravelMovesInsideIt() {
        for (int side : new int[] {2, 3, 5, 6}) {
            for (double zoom = 1; zoom <= 6; zoom += 0.1) {
                if (!SuperPlan.fits(side, side, zoom, false)) {
                    continue;
                }
                for (double tilt : new double[] {-36, 0, 62}) {
                    for (double pan : new double[] {-38, 90, 215}) {
                        SuperPlan plan = SuperPlan.around(pan, tilt, zoom, false, side, side);
                        for (com.pocketmonitor.app.video.SuperStitch.Aim aim : plan.aims()) {
                            assertTrue(plan.pan + aim.pan >= -38.001 && plan.pan + aim.pan <= 215.001);
                            assertTrue(plan.tilt + aim.tilt >= -36.001 && plan.tilt + aim.tilt <= 62.001);
                        }
                    }
                }
            }
        }
    }
}
