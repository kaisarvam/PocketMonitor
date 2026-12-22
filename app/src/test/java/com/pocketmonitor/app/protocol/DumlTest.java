package com.pocketmonitor.app.protocol;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

/** Expected bytes come from OpenCine's own tests of real camera captures. */
public class DumlTest {
    static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (byte) values[i];
        }
        return out;
    }

    private static final byte[] ENTER_PLAYBACK = bytes(0x55, 0x11, 0x04, 0x92, 0x02, 0x01, 0x00,
            0xA0, 0x40, 0x02, 0x0C, 0x01, 0x01, 0x00, 0x01, 0xB6, 0x3B);

    @Test public void encodesCapturedFrame() {
        DumlFrame frame = new DumlFrame(0x02, 0x01, 0xA000, 0x40, 0x02, 0x0C, bytes(1, 1, 0, 1));
        assertArrayEquals(ENTER_PLAYBACK, Duml.encode(frame));
    }

    @Test public void encodesPairingFrame() {
        byte[] b = Duml.encode(Commands.setPairingPin("284ae5b8d76b3375a04a6417ad71bea3", "osmo"));
        assertEquals(51, b.length);
        assertArrayEquals(bytes(0x55, 0x33, 0x04, 0xC2, 0x02, 0x07, 0x92, 0x80, 0x40, 0x07, 0x45),
                Arrays.copyOf(b, 11));
        assertArrayEquals(bytes(0xA0, 0xB4), Arrays.copyOfRange(b, 49, 51));
    }

    @Test public void assemblesSplitAndNoisyStream() {
        DumlAssembler assembler = new DumlAssembler();
        assertEquals(0, assembler.append(bytes(0x00, 0x55, 0x99)).size());
        assertEquals(0, assembler.append(Arrays.copyOf(ENTER_PLAYBACK, 7)).size());
        byte[] rest = Arrays.copyOfRange(ENTER_PLAYBACK, 7, ENTER_PLAYBACK.length);
        List<DumlFrame> frames = assembler.append(rest);
        assertEquals(1, frames.size());
        assertEquals(0xA000, frames.get(0).seq);
        assertEquals(0x020C, frames.get(0).key());
        assertEquals(1, assembler.append(ENTER_PLAYBACK).size());
    }

    @Test public void dropsCorruptFrameThenRecovers() {
        DumlAssembler assembler = new DumlAssembler();
        byte[] bad = ENTER_PLAYBACK.clone();
        bad[12] ^= 1;
        assertEquals(0, assembler.append(bad).size());
        assertEquals(1, assembler.append(ENTER_PLAYBACK).size());
    }

    @Test public void unpacksStatusStrings() {
        assertEquals("ab", Duml.unpackStatusString(bytes(0, 2, 'a', 'b')));
        assertEquals("", Duml.unpackStatusString(bytes(0xE0)));
        assertEquals("", Duml.unpackStatusString(bytes(0, 0)));
    }

    @Test public void readsBothAdvertFormats() {
        assertEquals(0x21, BleAdvert.modelId(bytes(0x21, 0, 0, 0x58, 0xB8, 0, 1, 2, 3, 4)));
        assertEquals(0x22, BleAdvert.modelId(bytes(0, 0, 0, 0, 0, 0x04, 0, 0, 0, 0, 218, 0)));
        assertEquals(BleAdvert.UNKNOWN, BleAdvert.modelId(bytes(0, 0)));
    }
}
