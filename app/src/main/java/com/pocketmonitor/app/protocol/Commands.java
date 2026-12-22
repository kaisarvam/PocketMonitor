package com.pocketmonitor.app.protocol;

/** The Bluetooth session commands. Ported from OpenCine's Commands.swift. */
public final class Commands {
    public static final int FLAG_REQUEST = 0x40;
    public static final int FLAG_RESPONSE = 0xC0;

    private static final int APP = 0x02;
    private static final int TO_WIFI = 0x07;
    private static final int TO_SESSION = 0xF0;
    private static final int TO_WAKE = 0x1C;

    private Commands() {}

    public static DumlFrame sessionWake() {
        return request(TO_SESSION, 0x802B, 0x00, 0x2B, new byte[] {0x04, 0x00});
    }

    public static DumlFrame sessionKeepalive() {
        return request(TO_SESSION, 0x802B, 0x00, 0x2B, new byte[] {0x01, 0x01});
    }

    /**
     * The camera remembers approval per identifier (32 hex characters): it asks on its own screen
     * only for one it has not approved before.
     */
    public static DumlFrame setPairingPin(String identifier, String pin) {
        byte[] id = Duml.packString(identifier);
        byte[] code = Duml.packString(pin);
        byte[] payload = new byte[id.length + code.length];
        System.arraycopy(id, 0, payload, 0, id.length);
        System.arraycopy(code, 0, payload, id.length, code.length);
        return request(TO_WIFI, 0x8092, 0x07, 0x45, payload);
    }

    /** Answers the camera's own 0x07/0x46 approval request. */
    public static DumlFrame pairApprovalAck(int seq) {
        return new DumlFrame(APP, TO_WIFI, seq, FLAG_RESPONSE, 0x07, 0x46, new byte[] {0});
    }

    public static DumlFrame wakeAccessPoint() {
        return request(TO_WAKE, 0x8053, 0x53, 0x10, new byte[4]);
    }

    public static DumlFrame getWifiSsid() {
        return request(TO_WIFI, 0x8007, 0x07, 0x07, new byte[0]);
    }

    public static DumlFrame getWifiPassword() {
        return request(TO_WIFI, 0x800E, 0x07, 0x0E, new byte[0]);
    }

    private static DumlFrame request(int receiver, int seq, int set, int id, byte[] payload) {
        return new DumlFrame(APP, receiver, seq, FLAG_REQUEST, set, id, payload);
    }
}
