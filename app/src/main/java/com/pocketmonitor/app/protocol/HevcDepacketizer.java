package com.pocketmonitor.app.protocol;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Reassembles live video from datalink video packets. A DJI marker ({@code 00 00 01 FF}) starts a
 * picture and declares its size; fragments follow with transport sequence steps of 8. Ported from
 * the sized path of OpenCine's HevcDepacketizer.swift.
 */
public final class HevcDepacketizer {
    private static final int PACKET_HEADER = 20;
    private static final int MARKER_HEADER = 16;
    private static final int MAX_BYTES = 4 * 1024 * 1024;

    private final ByteArrayOutputStream picture = new ByteArrayOutputStream(512 * 1024);
    private int expected = -1;
    private int lastSeq = -1;
    private int dropped;

    /** Pictures lost to a missing or reordered fragment. */
    public int dropped() {
        return dropped;
    }

    /** Takes a whole video datagram. Returns a complete Annex B access unit, or null. */
    public byte[] feed(byte[] datagram, int length) {
        if (length <= PACKET_HEADER || datagram[6] != Datalink.VIDEO) {
            return null;
        }
        int seq = Datalink.u16(datagram, 4);
        if (seq == lastSeq) {
            return null; // duplicate
        }
        int body = length - PACKET_HEADER;
        if (body >= MARKER_HEADER && datagram[20] == 0 && datagram[21] == 0 && datagram[22] == 1
                && datagram[23] == -1) {
            if (expected >= 0) {
                dropped++;
            }
            picture.reset();
            long size = Datalink.u16(datagram, 24) | (long) Datalink.u16(datagram, 26) << 16;
            expected = size > 0 && size <= MAX_BYTES ? (int) size + MARKER_HEADER : -1;
            lastSeq = -1;
        }
        if (expected < 0) {
            return null;
        }
        if (lastSeq >= 0 && seq != (lastSeq + 8 & 0xFFFF) || body > expected - picture.size()) {
            dropped++;
            expected = -1;
            lastSeq = seq;
            return null;
        }
        lastSeq = seq;
        picture.write(datagram, PACKET_HEADER, body);
        if (picture.size() < expected) {
            return null;
        }
        expected = -1;
        byte[] all = picture.toByteArray();
        return Arrays.copyOfRange(all, MARKER_HEADER, all.length);
    }

    /** True if the access unit starts a new decodable sequence (contains a video parameter set). */
    public static boolean isKeyframe(byte[] unit) {
        for (int i = 0; i + 3 < unit.length; i++) {
            if (unit[i] == 0 && unit[i + 1] == 0 && unit[i + 2] == 1
                    && (unit[i + 3] >> 1 & 0x3F) == 32) {
                return true;
            }
        }
        return false;
    }
}
