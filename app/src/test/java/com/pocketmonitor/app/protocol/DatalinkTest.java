package com.pocketmonitor.app.protocol;

import static com.pocketmonitor.app.protocol.DumlTest.bytes;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class DatalinkTest {
    @Test public void headerCarriesLengthAndXor() {
        byte[] p = Datalink.packet(Datalink.HANDSHAKE, 0x1234, 0, Datalink.handshakePayload(0xABC8));
        assertEquals(48, p.length);
        assertArrayEquals(bytes(0x30, 0x80, 0x34, 0x12, 0, 0, 0), Arrays.copyOf(p, 7));
        assertEquals((byte) (0x30 ^ 0x80 ^ 0x34 ^ 0x12), p[7]);
        assertArrayEquals(bytes(0xC8, 0xAB), Arrays.copyOfRange(p, 8, 10));
    }

    @Test public void routingHeaderPointsBackOnePacket() {
        byte[] c = Datalink.command(0x0004, 7, bytes(0x55));
        assertArrayEquals(bytes(0xFC, 0xFF, 0x04, 0, 0, 0, 0, 0, 7, 1, 0, 0, 0x55), c);
    }

    @Test public void ackRepeatsEachCursor() {
        byte[] a = Datalink.ackPayload(0x0102, 0x0304, 0x0506);
        assertEquals(26, a.length);
        assertArrayEquals(bytes(2, 1, 2, 1, 0, 0, 0, 0, 4, 3), Arrays.copyOf(a, 10));
    }

    @Test public void subscriptionSizesMatchCaptures() {
        assertEquals(29, Datalink.subscriptionPayload("camcap_fov", 0x69DF).length);
        assertEquals(38, Datalink.subscriptionPayload("camcap_video_format", 0x69DF).length);
        assertEquals(20, Datalink.registration().size());
    }

    @Test public void findsFramesInsideADatagram() {
        byte[] frame = Duml.encode(Datalink.appPresence());
        byte[] datagram = Datalink.packet(Datalink.COMMAND, 1, 8, Datalink.command(8, 1, frame));
        List<DumlFrame> found = Datalink.scanFrames(datagram, datagram.length);
        assertEquals(1, found.size());
        assertEquals(0x0088, found.get(0).key());
    }

    @Test public void sequenceComparisonWraps() {
        assertTrue(Datalink.isForward(8, 0xFFF8));
        assertFalse(Datalink.isForward(0xFFF8, 8));
    }
}
