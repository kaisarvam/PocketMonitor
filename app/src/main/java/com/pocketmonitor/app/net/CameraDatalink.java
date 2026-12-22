package com.pocketmonitor.app.net;

import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.pocketmonitor.app.protocol.CameraSettings;
import com.pocketmonitor.app.protocol.CameraStatus;
import com.pocketmonitor.app.protocol.Commands;
import com.pocketmonitor.app.protocol.Datalink;
import com.pocketmonitor.app.protocol.Duml;
import com.pocketmonitor.app.protocol.DumlFrame;
import com.pocketmonitor.app.protocol.HevcDepacketizer;
import com.pocketmonitor.app.protocol.Tracking;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The control connection to a Pocket camera: a TCP poke, then the UDP handshake, registration,
 * window ACKs and keepalive. One thread owns both sockets. Ported from OpenCine's
 * DatalinkDriver.kt. Single use.
 */
public final class CameraDatalink {
    public interface Listener {
        void onLinkUp();

        /** A piece of the file listing. */
        void onMedia(DumlFrame frame);

        /** The camera's word on the subject it is tracking. */
        void onTracking(Tracking.Report report);

        /** The camera answered a setting command with an error. */
        void onRefused(int command, int result);

        void onStatus(CameraStatus status);

        void onLinkFailed(String reason);
    }

    /** Receives video on the datalink thread. */
    public interface Video {
        void onPicture(byte[] accessUnit);

        void onPictureLost();

        boolean needsKeyframe();
    }

    private static final String TAG = "PocketLink";
    private static final String HOST = "192.168.2.1";
    private static final int UDP_PORT = 9004;
    private static final int POKE_PORT = 7001;
    private static final int SOCKETS = 4;
    private static final int HANDSHAKES_PER_SOCKET = 20;
    private static final long HANDSHAKE_INTERVAL_MS = 350;
    private static final long ACK_INTERVAL_MS = 25;
    private static final long KEEPALIVE_MS = 1_000;
    private static final long SILENCE_MS = 5_000;
    private static final long KEYFRAME_RETRY_MS = 2_000;
    private static final long VIDEO_STALL_MS = 1_500;
    private static final long VIDEO_DEAD_MS = 7_000;

    private final Network network;
    private final Listener listener;
    private final String identifier;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Thread thread = new Thread(this::run, "datalink");
    private volatile boolean stopped;
    private volatile Video video;
    private final ConcurrentLinkedQueue<DumlFrame> outgoing = new ConcurrentLinkedQueue<>();

    // Everything below belongs to the datalink thread.
    private final byte[] buffer = new byte[2048];
    private final HevcDepacketizer depacketizer = new HevcDepacketizer();
    private final CameraStatus status = new CameraStatus();
    private int lostPictures;
    private long lastVideo;
    private String loggedValues = "";
    private String loggedGlamour = "";
    private DatagramSocket socket;
    private int sessionId;
    private int baseSeq;
    private int udpSeq;
    private int dumlSeq;
    private int counter;
    private boolean acknowledged;
    private int window = -1;
    private int videoCursor;
    private int dataCursor = -1;
    private int extraCursor = -1;
    private int datagrams;
    private int statusFrames;
    private int videoPackets;

    public CameraDatalink(Network network, String identifier, Listener listener) {
        this.identifier = identifier;
        this.network = network;
        this.listener = listener;
    }

    public void setVideo(Video video) {
        this.video = video;
    }

    /** Queues a command; the camera's status pushes show whether it took effect. */
    public void send(DumlFrame command) {
        outgoing.add(command);
    }

    private volatile boolean browsing;

    /** While the camera shows its files there is no live view to keep alive. */
    public void setBrowsing(boolean on) {
        browsing = on;
    }

    public void start() {
        thread.start();
    }

    /** No callbacks arrive after this returns, when called on the main thread. */
    public void stop() {
        stopped = true;
        thread.interrupt();
    }

    private void run() {
        try (Socket poke = poke()) {
            if (!connect()) {
                fail("The camera did not answer the handshake.");
                return;
            }
            notifyMain(listener::onLinkUp);
            serve();
        } catch (IOException e) {
            Log.w(TAG, "datalink failed", e);
            fail("Camera connection error: " + e.getMessage());
        } catch (InterruptedException expected) {
            // stop()
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
    }

    /** The camera wants the pairing PIN on TCP first; the link is tried without it if refused. */
    private Socket poke() throws InterruptedException {
        Socket tcp = new Socket();
        try {
            network.bindSocket(tcp);
            tcp.connect(new InetSocketAddress(HOST, POKE_PORT), 2_000);
            tcp.getOutputStream().write(Duml.encode(Commands.setPairingPin(identifier, "osmo")));
            tcp.getOutputStream().flush();
            Thread.sleep(400);
            Log.i(TAG, "poke ready");
        } catch (IOException e) {
            Log.w(TAG, "poke failed, trying UDP anyway", e);
        }
        return tcp;
    }

    private boolean connect() throws IOException, InterruptedException {
        for (int attempt = 0; attempt < SOCKETS && !stopped; attempt++) {
            if (socket != null) {
                socket.close();
                Thread.sleep(500);
            }
            open();
            byte[] hello = Datalink.handshakePayload(baseSeq);
            for (int send = 0; send < HANDSHAKES_PER_SOCKET && !stopped; send++) {
                send(Datalink.HANDSHAKE, udpSeq, hello);
                udpSeq = udpSeq + 8 & 0xFFFF;
                long until = SystemClock.elapsedRealtime() + HANDSHAKE_INTERVAL_MS;
                while (SystemClock.elapsedRealtime() < until && !stopped) {
                    receive();
                    // The reply acknowledges; the command window arrives in a status packet.
                    if (acknowledged && window >= 0) {
                        register();
                        return true;
                    }
                }
            }
            Log.i(TAG, "handshake miss: acknowledged=" + acknowledged + " window=" + (window >= 0)
                    + " datagrams=" + datagrams);
        }
        return false;
    }

    private void open() throws IOException {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        sessionId = random.nextInt(0x1000, 0xFFFE);
        baseSeq = random.nextInt(0x1000, 0xF000) & 0xFFF8;
        udpSeq = 0;
        dumlSeq = 0xA000;
        counter = 0;
        acknowledged = false;
        window = -1;
        videoCursor = 0;
        dataCursor = -1;
        extraCursor = -1;
        socket = new DatagramSocket();
        socket.setReceiveBufferSize(512 * 1024);
        socket.setSoTimeout((int) ACK_INTERVAL_MS);
        network.bindSocket(socket);
        socket.connect(new InetSocketAddress(HOST, UDP_PORT));
    }

    private void register() throws IOException {
        Log.i(TAG, "handshake acknowledged");
        udpSeq = window;
        ack();
        for (DumlFrame frame : Datalink.registration()) {
            command(frame);
        }
        ack();
    }

    private void serve() throws IOException, InterruptedException {
        long nextAck = 0;
        long nextKeepalive = 0;
        long nextEnable = 0;
        long lastData = SystemClock.elapsedRealtime();
        lastVideo = lastData; // the first picture gets the same grace as a later one
        while (!stopped) {
            if (receive()) {
                lastData = SystemClock.elapsedRealtime();
            }
            long now = SystemClock.elapsedRealtime();
            if (now - lastData > SILENCE_MS) {
                fail("The camera stopped responding.");
                return;
            }
            // Status can keep flowing while video never starts; only a new session fixes that.
            if (browsing) {
                lastVideo = now;
            }
            if (video != null && now - lastVideo > VIDEO_DEAD_MS) {
                Log.i(TAG, "no video, reconnecting");
                if (!connect()) {
                    fail("The camera did not answer the handshake.");
                    return;
                }
                lastData = lastVideo = SystemClock.elapsedRealtime();
                continue;
            }
            if (now >= nextAck) {
                ack();
                nextAck = now + ACK_INTERVAL_MS;
            }
            for (DumlFrame frame; (frame = outgoing.poll()) != null; ) {
                if (frame.cmdSet != 0x04 && frame.cmdId != 0xB8 && frame.cmdId != 0xA5 && frame.cmdId != 0x8E) // these repeat quickly
                Log.i(TAG, "send " + String.format(java.util.Locale.ROOT, "%02X/%02X %s",
                        frame.cmdSet, frame.cmdId, Arrays.toString(frame.payload)));
                command(frame);
            }
            Video sink = video;
            if (sink != null && (sink.needsKeyframe() || now - lastVideo > VIDEO_STALL_MS)
                    && now >= nextEnable) {
                if (!browsing) { // a camera left in gallery playback sends no live video
                    command(com.pocketmonitor.app.protocol.Media.playback(false));
                }
                command(Datalink.liveViewPrepare());
                command(Datalink.liveViewEnable());
                nextEnable = now + KEYFRAME_RETRY_MS;
            }
            if (now >= nextKeepalive) {
                command(Datalink.deviceInfo());
                command(Datalink.appPresence());
                if (now >= nextState) { // the camera does not push these
                    nextState = now + 5_000;
                    command(CameraSettings.readGlamour());
                    command(CameraSettings.readAudioDsp());
                    command(CameraSettings.readParam(0x3B));
                    command(CameraSettings.readParam(0x38));
                }
                nextKeepalive = now + KEEPALIVE_MS;
                Log.i(TAG, "traffic datagrams=" + datagrams + " frames=" + statusFrames
                        + " video=" + videoPackets + " lost=" + depacketizer.dropped());
            }
        }
    }

    /** Takes one datagram if one arrives within the socket timeout. */
    private boolean receive() throws IOException {
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        try {
            socket.receive(packet);
        } catch (SocketTimeoutException nothing) {
            return false;
        }
        int length = packet.getLength();
        datagrams++;
        if (browsing && Datalink.type(buffer, length) != Datalink.VIDEO) {
            Log.i(TAG, "browse datagram type=" + Datalink.type(buffer, length) + " len=" + length);
        }
        switch (Datalink.type(buffer, length)) {
            case Datalink.HANDSHAKE:
                acknowledged = true;
                break;
            case Datalink.TELEMETRY:
                if (length >= 34) {
                    if (window < 0 && length == 34) {
                        window = Datalink.u16(buffer, 8) + 8 & 0xFFFF;
                    }
                    advanceData(Datalink.u16(buffer, 18));
                    extraCursor = Datalink.u16(buffer, 26);
                }
                break;
            case Datalink.VIDEO:
                videoPackets++;
                videoCursor = Datalink.u16(buffer, 4);
                video(length);
                return true;
            case Datalink.ACKED_DATA:
                advanceData(Datalink.u16(buffer, 4));
                break;
            default:
                break;
        }
        boolean changed = false;
        for (DumlFrame frame : Datalink.scanFrames(buffer, length)) {
            statusFrames++;
            Tracking.Report tracked = Tracking.parse(frame);
            if (tracked != null) {
                notifyMain(() -> listener.onTracking(tracked));
            }
            if (frame.cmdSet == 0x02 && frame.flags == Commands.FLAG_RESPONSE
                    && frame.cmdId != 0xA5 && frame.cmdId != 0x8E && frame.cmdId != 0xA0
                    && frame.cmdId != 0x68 // live-view prepare, which some modes decline
                    && frame.payload.length > 0) {
                Log.i(TAG, String.format(java.util.Locale.ROOT, "reply 02/%02X result=%02X",
                        frame.cmdId, frame.payload[0]));
                if (frame.payload[0] != 0) {
                    int command = frame.cmdId;
                    int result = frame.payload[0] & 0xFF;
                    notifyMain(() -> listener.onRefused(command, result));
                }
            }
            if (frame.key() == 0x0027) {
                notifyMain(() -> listener.onMedia(frame));
            }
            if (browsing && frame.key() != 0x0099 && frame.key() != 0x0280
                    && frame.key() != 0x0D02) { // TEMPORARY: what comes back while browsing
                Log.i(TAG, String.format(java.util.Locale.ROOT, "browse %02X/%02X flags=%02X len=%d %s",
                        frame.cmdSet, frame.cmdId, frame.flags, frame.payload.length,
                        Arrays.toString(Arrays.copyOf(frame.payload, Math.min(16, frame.payload.length)))));
            }
            record(frame); // TEMPORARY: learn the modes and options
            changed |= status.apply(frame);
        }
        if (changed) {
            CameraStatus snapshot = status.copy();
            // Lets the parsed values be checked from the log, without looking at the picture.
            String values = "pro=" + snapshot.proMode + " mode=" + snapshot.exposureMode + " iso=" + snapshot.isoIndex + "/"
                    + snapshot.iso + " shutter=" + snapshot.shutter + " ev=" + snapshot.evThirds
                    + " wb=" + snapshot.whiteBalanceMode + "/" + snapshot.kelvin
                    + " format=" + snapshot.resolution + "/" + snapshot.frameRate
                    + " choices=" + snapshot.isoChoices.length + "/"
                    + snapshot.shutterChoices.length + "/" + snapshot.formatChoices.length;
            if (!values.equals(loggedValues)) {
                loggedValues = values;
                Log.i(TAG, "settings " + values);
            }
            String hex = new java.math.BigInteger(1, Arrays.copyOf(snapshot.glamour, 63)).toString(16);
            if (snapshot.glamour.length > 0 && !hex.equals(loggedGlamour)) {
                loggedGlamour = hex;
                StringBuilder text = new StringBuilder("glamour");
                for (byte b : snapshot.glamour) {
                    text.append(String.format(java.util.Locale.ROOT, " %02x", b));
                }
                Log.i(TAG, text.toString());
            }
            notifyMain(() -> listener.onStatus(snapshot));
        }
        return true;
    }

    // TEMPORARY: logs the shooting mode and every state blob when it changes.
    private long nextSweep;
    private long nextState;
    private final java.util.Map<Integer, Integer> changes = new java.util.HashMap<>();
    private final java.util.Map<String, String> recorded = new java.util.HashMap<>();

    private void record(DumlFrame frame) {
        byte[] p = frame.payload;
        if (frame.key() == 0x028E && p.length >= 6 && p[0] == 0 && p[2] == 1) {
            int pid = (p[3] & 0xFF) | ((p[4] & 0xFF) << 8);
            String text = Arrays.toString(Arrays.copyOfRange(p, 6, p.length));
            if (!text.equals(recorded.put("pid" + pid, text))) {
                Log.i("PocketProbe", "param " + pid + " " + text);
            }
            return;
        }
        int key = frame.key();
        if (key != 0x0099 && key != 0x0280 && key != 0x0405 && key != 0x0D02 && key != 0x0027
                && key != 0x028E && key != 0x0227 && p.length > 0) {
            String text = Arrays.toString(Arrays.copyOf(p, Math.min(40, p.length)));
            int count = changes.getOrDefault(key, 0);
            if (count < 30 && !text.equals(recorded.put("key" + key, text))) {
                changes.put(key, count + 1);
                Log.i("PocketProbe", String.format(java.util.Locale.ROOT, "frame %04X %s", key, text));
            }
        }
        String name;
        byte[] value;
        if (frame.key() == 0x0099 && p.length > 24 && p[0] == 2 && p[1] == 6) {
            int length = Datalink.u16(p, 13);
            if (length <= 0 || 15 + length + 8 > p.length) {
                return;
            }
            name = new String(p, 15, length, java.nio.charset.StandardCharsets.UTF_8);
            value = Arrays.copyOfRange(p, 15 + length + 8, p.length);
        } else if (frame.key() == 0x0280 && p.length > 57) {
            name = "mode";
            value = new byte[] {p[57]};
        } else {
            return;
        }
        if (name.startsWith("timecode") || name.startsWith("cam_audio") || name.equals("cam_lens_state")
                || name.equals("cam_expo_param") || name.equals("cam_image_effect")
                || name.equals("cam_record_time") || name.equals("cam_storage")) {
            return; // change all the time
        }
        String text = Arrays.toString(value);
        if (!text.equals(recorded.put(name, text))) {
            Log.i("PocketProbe", name + " " + text);
        }
    }

    private void video(int length) {
        lastVideo = SystemClock.elapsedRealtime();
        byte[] picture = depacketizer.feed(buffer, length);
        Video sink = video;
        if (sink == null) {
            return;
        }
        if (depacketizer.dropped() != lostPictures) {
            lostPictures = depacketizer.dropped();
            sink.onPictureLost();
        }
        if (picture != null) {
            sink.onPicture(picture);
        }
    }

    private void advanceData(int seq) {
        if (dataCursor < 0 || Datalink.isForward(seq, dataCursor)) {
            dataCursor = seq;
        }
    }

    private void command(DumlFrame frame) throws IOException {
        DumlFrame numbered = new DumlFrame(frame.sender, frame.receiver, dumlSeq, frame.flags,
                frame.cmdSet, frame.cmdId, frame.payload);
        counter = counter + 1 & 0xFF;
        send(Datalink.COMMAND, udpSeq,
                Datalink.command(udpSeq, counter, Duml.encode(numbered)));
        dumlSeq = dumlSeq + 1 & 0xFFFF;
        udpSeq = udpSeq + 8 & 0xFFFF;
    }

    private void ack() throws IOException {
        send(Datalink.ACK, 0, Datalink.ackPayload(videoCursor,
                dataCursor < 0 ? baseSeq : dataCursor,
                extraCursor < 0 ? baseSeq : extraCursor));
    }

    private void send(int type, int seq, byte[] payload) throws IOException {
        byte[] bytes = Datalink.packet(type, sessionId, seq, payload);
        socket.send(new DatagramPacket(bytes, bytes.length));
    }

    private void fail(String reason) {
        Log.i(TAG, reason);
        notifyMain(() -> listener.onLinkFailed(reason));
    }

    private void notifyMain(Runnable action) {
        handler.post(() -> {
            if (!stopped) {
                action.run();
            }
        });
    }
}
