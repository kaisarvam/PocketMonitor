package com.pocketmonitor.app.protocol;

import static com.pocketmonitor.app.protocol.DumlTest.bytes;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

public class CameraSettingsTest {
    private static DumlFrame push(String name, byte[] value) {
        ByteBuffer b = ByteBuffer.allocate(23 + name.length() + value.length)
                .order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 2).put((byte) 6).position(13);
        b.putShort((short) name.length()).put(name.getBytes()).position(15 + name.length() + 6);
        b.putShort((short) value.length).put(value);
        return new DumlFrame(1, 2, 0, 0, 0x00, 0x99, b.array());
    }

    @Test public void encodesSettingPayloads() {
        assertArrayEquals(bytes(1, 0x32, 0x80, 0, 0, 0, 0x40), CameraSettings.shutter(50).payload);
        assertArrayEquals(bytes(6, 56, 0, 0xF6, 0xFF),
                CameraSettings.whiteBalance(CameraSettings.WB_CUSTOM, 5600, -10).payload);
        assertArrayEquals(bytes(0x0D), CameraSettings.exposureCompensation(-3).payload);
        assertArrayEquals(bytes(0x10, 2, 0, 0, 0), CameraSettings.videoFormat(0x1002, 1).payload);
        assertArrayEquals(bytes(0x0A, 7, 0, 4, 0),
                CameraSettings.videoFormat(0x0A07, CameraSettings.MODE_SLOW_MOTION).payload);
        assertArrayEquals(bytes(0x17),
                CameraSettings.shootingMode(CameraSettings.MODE_PHOTO).payload);
    }

    @Test public void readsExposureFormatAndWhiteBalancePushes() {
        CameraStatus s = new CameraStatus();
        byte[] expo = new byte[23];
        expo[2] = 0x32;
        expo[3] = (byte) 0x80;
        expo[5] = 5;
        expo[6] = 0x13;
        expo[7] = 4;
        expo[16] = (byte) 0x90;
        expo[17] = 1;
        assertTrue(s.apply(push("cam_expo_param", expo)));
        assertEquals(50, s.shutter);
        assertEquals("400", CameraSettings.isoLabel(s.isoIndex));
        assertEquals("+1.0", CameraSettings.evLabel(s.evThirds));
        assertEquals(400, s.iso);
        s.apply(push("cam_video_param_v2", bytes(0x10, 2)));
        assertEquals("4K · 25 fps",
                CameraSettings.formatLabel(s.resolution << 8 | s.frameRate));
        s.apply(push("cam_image_effect", bytes(0, 0, 0, 0, 6, 56, 0, 0xF6, 0xFF)));
        assertEquals(5600, s.kelvin);
        assertEquals(-10, s.tint);
    }

    @Test public void readsTheCameraProSwitch() {
        CameraStatus s = new CameraStatus();
        s.apply(push("cam_status", bytes(0, 0, 0x7D, 1, 1, 0, 1, 0, 0)));
        assertEquals(0, s.proMode);
        s.apply(push("cam_status", bytes(0, 4, 0x7D, 1, 1, 0, 1, 0, 0)));
        assertEquals(1, s.proMode);
    }

    @Test public void encodesZoomAndGimbalStick() {
        assertArrayEquals(bytes(0x0A, 0x4E, 0x8B, 0x02), CameraSettings.zoom(3).payload);
        assertArrayEquals(bytes(0x0A, 0x4E, 0x42, 0x0F), CameraSettings.zoom(99).payload);
        assertArrayEquals(bytes(0, 4, 0, 0, 0, 4, 0, 0x80, 0x22, 0),
                CameraSettings.gimbalStick(0, 0).payload);
        // Full right is pan 1574, full down is tilt 474.
        assertArrayEquals(bytes(0xDA, 1, 0, 0, 0x26, 6, 0, 0x80, 0x22, 0),
                CameraSettings.gimbalStick(1, -1).payload);
    }

    @Test public void readsAndSwitchesGlamour() {
        byte[] reply = new byte[68];
        reply[2] = 1;
        reply[3] = 0x39;
        reply[5] = 62;
        reply[6 + 8] = 40; // some strength
        CameraStatus s = new CameraStatus();
        assertTrue(s.apply(new DumlFrame(1, 2, 0, 0xC0, 2, 0x8E, reply)));
        DumlFrame on = CameraSettings.glamour(s.glamour, true);
        assertEquals(67, on.payload.length);
        assertEquals(1, on.payload[5 + 5]);
        assertEquals(40, on.payload[5 + 8]);
    }

    @Test public void changesOnlyTheAudioByteTheOriginalDoes() {
        byte[] dsp = new byte[26];
        java.util.Arrays.fill(dsp, (byte) 7);
        DumlFrame wind = CameraSettings.audioAction(3, dsp);
        assertEquals(0x9F, wind.cmdId);
        assertEquals(0x1A, wind.payload[2]);
        assertEquals(7, wind.payload[3]);
        assertEquals((byte) 0xBA, CameraSettings.audioAction(7, dsp).payload[2]);
        assertEquals(null, CameraSettings.audioAction(4, new byte[0]));
        assertEquals(1, CameraSettings.audioAction(8, dsp).payload[5]);
        assertEquals(2, CameraSettings.subjectPriority(2).payload[6]);
    }

    @Test public void readsCapabilityLists() {
        CameraStatus s = new CameraStatus();
        s.apply(push("camcap_iso", bytes(1, 5, 0, 0, 3, 0, 3, 4)));
        assertArrayEquals(new int[] {0, 3, 4}, s.isoChoices);
        s.apply(push("camcap_video_format", bytes(1, 7, 0, 2, 0x10, 2, 0, 0x0A, 3, 0)));
        assertArrayEquals(new int[] {0x1002, 0x0A03}, s.formatChoices);
        s.apply(push("camcap_shutter",
                bytes(1, 16, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0x32, 0x80, 0, 0x64, 0x80, 0)));
        assertArrayEquals(new int[] {50, 100}, s.shutterChoices);
    }
}
