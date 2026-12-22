package com.pocketmonitor.app.protocol;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * DUML wire format of DJI Osmo cameras. Ported from OpenCine's DumlFrame.swift.
 *
 * <pre>55 | len_lo | (ver&lt;&lt;2)|len_hi | crc8 | sender | receiver | seq:u16le |
 * flags | cmdSet | cmdId | payload | crc16:u16le</pre>
 */
public final class Duml {
    public static final int OVERHEAD = 13;

    private Duml() {}

    public static byte[] encode(DumlFrame f) {
        int total = OVERHEAD + f.payload.length;
        if (total > 0x3FF) {
            throw new IllegalArgumentException("payload too long: " + f.payload.length);
        }
        byte[] b = new byte[total];
        b[0] = 0x55;
        b[1] = (byte) total;
        b[2] = (byte) (1 << 2 | total >> 8);
        b[3] = (byte) crc8(b, 0, 3);
        b[4] = (byte) f.sender;
        b[5] = (byte) f.receiver;
        b[6] = (byte) f.seq;
        b[7] = (byte) (f.seq >> 8);
        b[8] = (byte) f.flags;
        b[9] = (byte) f.cmdSet;
        b[10] = (byte) f.cmdId;
        System.arraycopy(f.payload, 0, b, 11, f.payload.length);
        int crc = crc16(b, 0, total - 2);
        b[total - 2] = (byte) crc;
        b[total - 1] = (byte) (crc >> 8);
        return b;
    }

    /** The frame starting at {@code at}, or null if the bytes there are not one complete frame. */
    static DumlFrame decode(byte[] b, int at, int available) {
        if (available < OVERHEAD || b[at] != 0x55) {
            return null;
        }
        int total = (b[at + 1] & 0xFF) | (b[at + 2] & 0x03) << 8;
        if ((b[at + 2] & 0xFF) >> 2 != 1 || total < OVERHEAD || total > available) {
            return null;
        }
        if (crc8(b, at, 3) != (b[at + 3] & 0xFF)) {
            return null;
        }
        int end = at + total;
        int got = (b[end - 2] & 0xFF) | (b[end - 1] & 0xFF) << 8;
        if (crc16(b, at, total - 2) != got) {
            return null;
        }
        return new DumlFrame(b[at + 4] & 0xFF, b[at + 5] & 0xFF,
                (b[at + 6] & 0xFF) | (b[at + 7] & 0xFF) << 8, b[at + 8] & 0xFF,
                b[at + 9] & 0xFF, b[at + 10] & 0xFF, Arrays.copyOfRange(b, at + 11, end - 2));
    }

    static int crc8(byte[] data, int from, int length) {
        int c = 0x77;
        for (int i = from; i < from + length; i++) {
            c ^= data[i] & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                c = (c & 1) != 0 ? c >>> 1 ^ 0x8C : c >>> 1;
            }
        }
        return c;
    }

    static int crc16(byte[] data, int from, int length) {
        int c = 0x3692;
        for (int i = from; i < from + length; i++) {
            c ^= data[i] & 0xFF;
            for (int bit = 0; bit < 8; bit++) {
                c = (c & 1) != 0 ? c >>> 1 ^ 0x8408 : c >>> 1;
            }
        }
        return c;
    }

    /** {@code [len][utf8]}, how the Wi-Fi subsystem packs strings. */
    public static byte[] packString(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 255) {
            throw new IllegalArgumentException("string too long");
        }
        byte[] out = new byte[bytes.length + 1];
        out[0] = (byte) bytes.length;
        System.arraycopy(bytes, 0, out, 1, bytes.length);
        return out;
    }

    /** A Wi-Fi reply is {@code [status][len][utf8]}. Empty if truncated. */
    public static String unpackStatusString(byte[] p) {
        if (p.length < 2) {
            return "";
        }
        int end = Math.min(2 + (p[1] & 0xFF), p.length);
        return new String(p, 2, end - 2, StandardCharsets.UTF_8);
    }
}
