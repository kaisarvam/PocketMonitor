package com.pocketmonitor.app.protocol;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import org.junit.Test;

public class MediaHandlesTest {
    private static String path(int sequence) {
        return "DCIM/DJI_001/DJI_20261222000000_000" + sequence + "_D";
    }

    /** One record: the file number, its marker, then the path field. */
    private static void record(ByteArrayOutputStream out, int sequence, long handle) {
        byte[] head = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt((int) handle)
                .putInt(0).put((byte) 3).put((byte) 0xFF).put((byte) 0x19).put((byte) 6).array();
        out.write(head, 0, head.length);
        String path = path(sequence);
        byte[] field = {0x1A, (byte) (path.length() + 6), 0, 0, 0, 1};
        out.write(field, 0, field.length);
        out.write(path.getBytes(), 0, path.length());
    }

    @Test public void keepsNumbersThatFitTheSequence() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 1; i <= 4; i++) {
            record(out, i, 1000 + i * 16);
        }
        Map<String, Long> handles = MediaHandles.decode(out.toByteArray());
        assertEquals(Long.valueOf(1048), handles.get(path(3)));
    }

    @Test public void dropsANumberThatDisagreesWithTheOthers() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        record(out, 1, 1016);
        record(out, 2, 1032);
        record(out, 3, 1048);
        record(out, 4, 1048);
        Map<String, Long> handles = MediaHandles.decode(out.toByteArray());
        assertEquals(Long.valueOf(0), handles.get(path(4)));
    }

    @Test public void oneFileAloneCannotBeChecked() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        record(out, 1, 1016);
        assertEquals(Long.valueOf(0), MediaHandles.decode(out.toByteArray()).get(path(1)));
    }

    @Test public void deleteRequestCarriesTheNumberAndACounter() {
        DumlFrame frame = Media.delete(0x01020304L, 7);
        assertEquals(0x0028, frame.key());
        assertEquals(18, frame.payload.length);
        assertEquals(4, frame.payload[1]);
        assertEquals(1, frame.payload[4]);
        assertEquals(7, frame.payload[5]);
    }
}
