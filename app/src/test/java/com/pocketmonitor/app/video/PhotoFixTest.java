package com.pocketmonitor.app.video;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PhotoFixTest {
    @Test public void savedChangesComeBack() {
        PhotoFix fix = PhotoFix.decode("3,1,-7,2,40,20,-50");
        assertEquals("3,1,-7,2,40,20,-50", fix.encode());
        assertTrue(PhotoFix.decode("junk").isNeutral());
        assertTrue(PhotoFix.decode(null).isNeutral());
    }

    @Test public void straighteningNeverKeepsMoreThanThePicture() {
        assertEquals(1f, PhotoFix.inside(1920, 1080, 0), 1e-4f);
        assertTrue(PhotoFix.inside(1920, 1080, 10) < 0.8f);
        assertEquals(PhotoFix.inside(1920, 1080, 10), PhotoFix.inside(1080, 1920, -10), 1e-4f);
    }

    @Test public void aFlatPictureIsNotChangedByDetail() {
        PhotoFix fix = PhotoFix.decode("0,0,0,0,100,100,0");
        int[] row = {0xFF808080, 0xFF808080, 0xFF808080};
        int[] out = new int[3];
        fix.row(row, row, row, out, 1, 3);
        assertArrayEquals(row, out);
    }
}
