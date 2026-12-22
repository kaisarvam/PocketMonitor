package com.pocketmonitor.app.protocol;

import static com.pocketmonitor.app.protocol.DumlTest.bytes;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class TrackingTest {
    // 0.5f is 00 00 00 3F, 0.25f is 00 00 80 3E.
    @Test public void encodesTapAndBox() {
        DumlFrame[] tap = Tracking.tapFocus(0.5f, 0.25f);
        assertEquals(21, tap[1].payload.length);
        assertArrayEquals(bytes(0, 0, 0, 0x3F, 0, 0, 0x80, 0x3E),
                Arrays.copyOf(tap[1].payload, 8));
        assertEquals(20, tap[3].payload.length);
        assertArrayEquals(bytes(0, 2, 1, 0, 0, 0, 0, 0x3F),
                Arrays.copyOf(tap[3].payload, 8));
        assertArrayEquals(bytes(1, 0, 0, 7, 0, 0, 0, 0, 0x3F, 0, 0, 0, 0x3F,
                0, 0, 0x80, 0x3E, 0, 0, 0x80, 0x3E),
                Tracking.start(7, 0.5f, 0.5f, 0.25f, 0.25f).payload);
    }

    @Test public void readsTheSubjectPushAndPollReply() {
        byte[] push = bytes(0, 0, 0, 0, 0, 0xA0, 0x41, 0, 0, 0, 0x3F, 0, 0, 0, 0x3F,
                0, 0, 0x80, 0x3E, 0, 0, 0x80, 0x3E);
        Tracking.Report report = Tracking.parse(new DumlFrame(1, 2, 0, 0, 2, 0x89, push));
        assertTrue(report.locked);
        assertEquals(0.25f, report.box[3], 0);
        assertTrue(Tracking.parse(new DumlFrame(1, 2, 0, 0xC0, 2, 0xA5, bytes(0, 1, 0, 0))).locked);
        assertFalse(Tracking.parse(new DumlFrame(1, 2, 0, 0xC0, 2, 0xA5, bytes(0, 0, 0, 0))).locked);
        assertNull(Tracking.parse(Tracking.poll()));
    }
}
