package com.pocketmonitor.app.protocol;

import static com.pocketmonitor.app.protocol.DumlTest.bytes;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoAndStatusTest {
    private final HevcDepacketizer depacketizer = new HevcDepacketizer();

    private byte[] feed(int seq, byte[] body) {
        byte[] payload = new byte[12 + body.length];
        System.arraycopy(body, 0, payload, 12, body.length);
        byte[] d = Datalink.packet(Datalink.VIDEO, 1, seq, payload);
        return depacketizer.feed(d, d.length);
    }

    private static byte[] marker(int size, int... data) {
        byte[] b = new byte[16 + data.length];
        b[2] = 1;
        b[3] = -1;
        b[4] = (byte) size;
        for (int i = 0; i < data.length; i++) {
            b[16 + i] = (byte) data[i];
        }
        return b;
    }

    @Test public void joinsFragmentsUpToTheDeclaredSize() {
        assertNull(feed(8, marker(4, 0, 0)));
        assertNull(feed(8, marker(4, 0, 0))); // duplicate
        assertArrayEquals(bytes(0, 0, 1, 0x40), feed(16, bytes(1, 0x40)));
    }

    @Test public void dropsAPictureWithAGapAndTakesTheNext() {
        assertNull(feed(8, marker(4, 0, 0)));
        assertNull(feed(24, bytes(1, 0x40)));
        assertEquals(1, depacketizer.dropped());
        assertArrayEquals(bytes(9, 9), feed(32, marker(2, 9, 9)));
    }

    @Test public void recognisesAKeyframe() {
        assertTrue(HevcDepacketizer.isKeyframe(bytes(0, 0, 0, 1, 0x40, 0x01)));
        assertTrue(!HevcDepacketizer.isKeyframe(bytes(0, 0, 0, 1, 0x02, 0x01)));
    }

    @Test public void readsRecordingState() {
        CameraStatus status = new CameraStatus();
        byte[] p = new byte[31];
        p[0] = (byte) 0x80;
        p[29] = 65;
        assertTrue(status.apply(new DumlFrame(1, 2, 0, 0, 0x02, 0x80, p)));
        assertTrue(status.recording);
        assertEquals(65, status.elapsedSeconds);
    }

    @Test public void chargingIsReadFromTheBatteryReport() {
        CameraStatus status = new CameraStatus();
        byte[] p = new byte[34];
        p[20] = 63;
        // As a charging Pocket 4P sends it: 1995 mA in.
        p[5] = (byte) 0xCB;
        p[6] = 0x07;
        p[32] = 2;
        assertTrue(status.apply(new DumlFrame(1, 2, 0, 0, 0x0D, 0x02, p)));
        assertTrue(status.charging && status.copy().charging);
        // -500 mA: running off the battery.
        p[5] = 0x0C;
        p[6] = (byte) 0xFE;
        p[7] = (byte) 0xFF;
        p[8] = (byte) 0xFF;
        assertTrue(status.apply(new DumlFrame(1, 2, 0, 0, 0x0D, 0x02, p)));
        assertTrue(!status.charging && status.battery == 63);
    }
}
