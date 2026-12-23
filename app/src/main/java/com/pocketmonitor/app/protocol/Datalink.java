package com.pocketmonitor.app.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * UDP datalink layout: 8-byte transport header, 12-byte routing header, handshake, ACK and the
 * registration commands. Ported from OpenCine's DumlTransport.swift and Commands.swift.
 */
public final class Datalink {
    public static final int HANDSHAKE = 0x00;
    public static final int TELEMETRY = 0x01;
    public static final int VIDEO = 0x02;
    public static final int ACKED_DATA = 0x03;
    public static final int ACK = 0x04;
    public static final int COMMAND = 0x05;

    private static final int APP = 0x02;
    private static final int TO_DEVICE_INFO = 0x48; // type 8, id 2
    private static final int TO_SESSION = 0x28; // type 8, id 1
    private static final int TO_GIMBAL = 0x03;
    private static final int TO_CAMERA = 0x01;
    private static final int TO_LIVE_VIEW = 0x08;

    private static final String[] SUBSCRIPTIONS = {
        "camcap_mode_profile", "camcap_video_format", "camcap_fov", "camcap_iso",
        "camcap_shutter", "camcap_photo_storage_format", "camcap_color_mode", "cam_storage",
        "cam_status", "timecode_info", "cam_expo_param", "cam_video_param_v2",
        "cam_record_time", "cam_image_effect", "cam_lens_state", "cam_fov",
        "cam_audio_status_v2", "cam_photo_param", "camcap_photo_size",
    };
    private static final int FIRST_SUBSCRIPTION_ID = 0x69DF;

    private Datalink() {}

    public static byte[] packet(int type, int sessionId, int seq, byte[] payload) {
        int total = 8 + payload.length;
        byte[] b = new byte[total];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) (0x8000 | total & 0x3FFF))
                .putShort((short) sessionId)
                .putShort((short) seq)
                .put((byte) type);
        for (int i = 0; i < 7; i++) {
            b[7] ^= b[i];
        }
        System.arraycopy(payload, 0, b, 8, payload.length);
        return b;
    }

    /** A command packet's payload: routing header, then the DUML frame. */
    public static byte[] command(int seq, int counter, byte[] frame) {
        return ByteBuffer.allocate(12 + frame.length).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) (seq - 8))
                .putShort((short) seq)
                .putInt(0)
                .put((byte) counter)
                .put((byte) 1)
                .putShort((short) 0)
                .put(frame)
                .array();
    }

    public static byte[] handshakePayload(int baseSeq) {
        int[] template = {
            0, 0, 0x64, 0, 0x64, 0, 0xC0, 0x05, 0x14, 0, 0, 0x64, 0, 0, 0x01, 0x90,
            0x01, 0xC0, 0x05, 0x14, 0, 0, 0x64, 0, 0x14, 0, 0x64, 0, 0xC0, 0x05, 0x14, 0,
            0, 0x64, 0, 0x01, 0x01, 0x04, 0x01, 0x02,
        };
        byte[] p = new byte[template.length];
        for (int i = 0; i < p.length; i++) {
            p[i] = (byte) template[i];
        }
        p[0] = (byte) baseSeq;
        p[1] = (byte) (baseSeq >> 8);
        return p;
    }

    /** Three window cursors: video, reliable data, and a third channel. */
    public static byte[] ackPayload(int video, int ackedData, int extra) {
        ByteBuffer b = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN);
        for (int cursor : new int[] {video, ackedData, extra}) {
            b.putShort((short) cursor).putShort((short) cursor).putInt(0);
        }
        return b.array();
    }

    public static int type(byte[] datagram, int length) {
        return length >= 8 ? datagram[6] & 0xFF : -1;
    }

    public static int u16(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8;
    }

    /** Sequence numbers wrap; only the forward half of the ring is newer. */
    public static boolean isForward(int candidate, int current) {
        int delta = candidate - current & 0xFFFF;
        return delta != 0 && delta < 0x8000;
    }

    /** Every checksum-valid DUML frame inside a datagram. */
    public static List<DumlFrame> scanFrames(byte[] datagram, int length) {
        List<DumlFrame> out = new ArrayList<>();
        for (int i = 0; i + Duml.OVERHEAD <= length; i++) {
            DumlFrame frame = Duml.decode(datagram, i, length - i);
            if (frame != null) {
                out.add(frame);
            }
        }
        return out;
    }

    /** Identifies the app. The camera stops video unless it is repeated within about 10 s. */
    public static DumlFrame deviceInfo() {
        byte[] info = new byte[62];
        info[1] = 'A';
        info[2] = 'P';
        info[3] = 'P';
        info[41] = 2;
        info[50] = 2;
        info[51] = 8;
        return frame(TO_DEVICE_INFO, 0x80, 0x00, 0x81, info);
    }

    /** The commands that register this app with the camera, in order. */
    public static List<DumlFrame> registration() {
        List<DumlFrame> out = new ArrayList<>();
        out.add(deviceInfo());
        out.add(appPresence());
        out.add(frame(TO_GIMBAL, Commands.FLAG_REQUEST, 0x03, 0xDA,
                new byte[] {5, -1, -1, -1, -1}));
        for (int i = 0; i < SUBSCRIPTIONS.length; i++) {
            out.add(frame(TO_SESSION, Commands.FLAG_REQUEST, 0x00, 0x99,
                    subscriptionPayload(SUBSCRIPTIONS[i], FIRST_SUBSCRIPTION_ID + i)));
        }
        return out;
    }

    /** Re-sent every second; the camera drops the session without it. */
    public static DumlFrame appPresence() {
        return frame(TO_SESSION, Commands.FLAG_REQUEST, 0x00, 0x88, new byte[] {
            0x17, 0x00, 0x46, 0x23, 0x7C, 'A', 'P', 'P', 0, 0, 0, 0, 0, 0x02});
    }

    /** Sent just before {@link #liveViewEnable()}. */
    public static DumlFrame liveViewPrepare() {
        return frame(TO_CAMERA, Commands.FLAG_REQUEST, 0x02, 0x68, new byte[] {8});
    }

    /** Asks for live view; the camera answers with a keyframe. */
    public static DumlFrame liveViewEnable() {
        return frame(TO_LIVE_VIEW, Commands.FLAG_REQUEST, 0x09, 0xA8,
                new byte[] {0, 4, 2, 0, 0, 0, 0, 0, 0, 0});
    }

    public static DumlFrame record(boolean start) {
        return frame(TO_CAMERA, Commands.FLAG_REQUEST, 0x02, 0x02,
                new byte[] {(byte) (start ? 1 : 0)});
    }

    static byte[] subscriptionPayload(String name, int id) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(19 + n.length).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x0202)
                .putInt(id)
                .put(new byte[3])
                .putShort((short) (n.length + 6))
                .putShort((short) n.length)
                .put(n)
                .putInt(0)
                .array();
    }

    /** The datalink assigns the sequence number when the frame is sent. */
    private static DumlFrame frame(int receiver, int flags, int set, int id, byte[] payload) {
        return new DumlFrame(APP, receiver, 0, flags, set, id, payload);
    }
}
