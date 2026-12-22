package com.pocketmonitor.app.protocol;

/**
 * Tap focus and drag-to-track. All coordinates are 0..1 across the picture. Ported from OpenCine's
 * Commands.swift and TrackingBox+DJIWire.swift.
 */
public final class Tracking {
    /** What the camera said about its subject. */
    public static final class Report {
        public final boolean locked;
        /** Centre x, centre y, width, height; null when the camera gave no rectangle. */
        public final float[] box;

        Report(boolean locked, float[] box) {
            this.locked = locked;
            this.box = box;
        }
    }

    private Tracking() {}

    /** The four commands of a tap, in order. */
    public static DumlFrame[] tapFocus(float x, float y) {
        byte[] point = new byte[21];
        putFloat(point, 0, x);
        putFloat(point, 4, y);
        byte[] meter = new byte[20];
        meter[1] = 2;
        meter[2] = 1;
        putFloat(meter, 4, x);
        putFloat(meter, 8, y);
        return new DumlFrame[] {
            camera(0x22, new byte[] {2}), camera(0x30, point), camera(0x68, new byte[] {8}),
            camera(0x32, meter)};
    }

    /** Asks the camera to follow what is inside the box, given by its centre and size. */
    public static DumlFrame start(int id, float x, float y, float width, float height) {
        byte[] p = new byte[21];
        p[0] = 1;
        p[3] = (byte) id;
        p[4] = (byte) (id >> 8);
        putFloat(p, 5, x);
        putFloat(p, 9, y);
        putFloat(p, 13, width);
        putFloat(p, 17, height);
        return camera(0xA6, p);
    }

    public static DumlFrame stop() {
        return camera(0xA6, new byte[21]);
    }

    public static DumlFrame poll() {
        return camera(0xA5, new byte[] {0});
    }

    /** Reads the live push 02/89 or the poll reply 02/A5; null for anything else. */
    public static Report parse(DumlFrame frame) {
        byte[] p = frame.payload;
        if (frame.key() == 0x0289 && p.length >= 23 && allZero(p, 0, 5)) {
            float[] box = box(p, 7);
            return box == null ? null : new Report(true, box);
        }
        if (frame.key() == 0x02A5 && frame.flags != Commands.FLAG_REQUEST && p.length >= 4
                && p[0] == 0 && (p[1] == 0 || p[1] == 1) && allZero(p, 2, 4)) {
            return new Report(p[1] == 1, p[1] == 1 && p.length >= 20 ? box(p, 4) : null);
        }
        return null;
    }

    private static float[] box(byte[] p, int at) {
        float[] out = new float[4];
        for (int i = 0; i < 4; i++) {
            int bits = Datalink.u16(p, at + i * 4) | Datalink.u16(p, at + i * 4 + 2) << 16;
            out[i] = Float.intBitsToFloat(bits);
            if (!(out[i] >= 0 && out[i] <= 1)) {
                return null;
            }
        }
        return out[2] >= 0.02f && out[3] >= 0.02f ? out : null;
    }

    private static boolean allZero(byte[] p, int from, int to) {
        for (int i = from; i < to; i++) {
            if (p[i] != 0) {
                return false;
            }
        }
        return true;
    }

    private static void putFloat(byte[] p, int at, float value) {
        int bits = Float.floatToIntBits(value);
        for (int i = 0; i < 4; i++) {
            p[at + i] = (byte) (bits >> 8 * i);
        }
    }

    private static DumlFrame camera(int command, byte[] payload) {
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, 0x02, command, payload);
    }
}
