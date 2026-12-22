package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GradeCodecTest {
    @Test public void layersSurviveARoundTrip() {
        GradeStack stack = new GradeStack();
        stack.active().set(Grade.EXPOSURE, 40);
        stack.addLayer();
        stack.active().set(Grade.SATURATION, -25);
        int pick = stack.active().addPick(new float[] {0.8f, 0.2f, 0.1f});
        stack.active().setPick(pick, Grade.P_HUE, 30);
        stack.toggle(0);

        GradeStack back = new GradeStack();
        assertTrue(GradeCodec.decode(GradeCodec.encode(stack), back));

        assertEquals(2, back.count());
        assertFalse(back.layer(0).on);
        assertEquals(40, back.layer(0).grade.get(Grade.EXPOSURE));
        assertEquals(-25, back.layer(1).grade.get(Grade.SATURATION));
        assertEquals(30, back.layer(1).grade.getPick(0, Grade.P_HUE));
        assertEquals(1, back.activeIndex());
        assertEquals(GradeCodec.encode(stack), GradeCodec.encode(back));
    }

    @Test public void damagedTextChangesNothing() {
        GradeStack stack = new GradeStack();
        stack.active().set(Grade.CONTRAST, 10);
        assertFalse(GradeCodec.decode("not base64 !!", stack));
        assertFalse(GradeCodec.decode("AQI=", stack));
        assertEquals(10, stack.active().get(Grade.CONTRAST));
    }
}
