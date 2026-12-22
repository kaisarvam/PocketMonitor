package com.pocketmonitor.app.protocol;

import java.util.ArrayList;
import java.util.List;

/** Rebuilds frames from one Bluetooth characteristic: notifications do not follow frame edges. */
public final class DumlAssembler {
    private static final int LIMIT = 4096;
    private final byte[] pending = new byte[LIMIT];
    private int size;

    public void reset() {
        size = 0;
    }

    public List<DumlFrame> append(byte[] bytes) {
        List<DumlFrame> out = new ArrayList<>();
        if (bytes.length > LIMIT) {
            size = 0;
            return out;
        }
        if (size + bytes.length > LIMIT) {
            size = 0;
        }
        System.arraycopy(bytes, 0, pending, size, bytes.length);
        size += bytes.length;

        int at = 0;
        while (size - at >= 4) {
            if (pending[at] != 0x55 || (pending[at + 2] & 0xFF) >> 2 != 1
                    || Duml.crc8(pending, at, 3) != (pending[at + 3] & 0xFF)) {
                at++;
                continue;
            }
            int length = (pending[at + 1] & 0xFF) | (pending[at + 2] & 0x03) << 8;
            if (length < Duml.OVERHEAD) {
                at++;
                continue;
            }
            if (size - at < length) {
                break;
            }
            DumlFrame frame = Duml.decode(pending, at, length);
            if (frame != null) {
                out.add(frame);
                at += length;
            } else {
                at++;
            }
        }
        System.arraycopy(pending, at, pending, 0, size - at);
        size -= at;
        return out;
    }
}
