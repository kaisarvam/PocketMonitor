package com.pocketmonitor.app.protocol;

/**
 * Pairs over an already-armed Bluetooth link and reads the camera's Wi-Fi credentials.
 * Has no Android types so it runs in a plain unit test. Call everything on one thread.
 */
public final class PairingSession {
    public enum Step { PAIRING, AWAITING_APPROVAL, WAKING_WIFI, READING_SSID, READING_PASSWORD }

    public interface Link {
        void send(byte[] frame);

        /** Replaces any earlier timer. */
        void startTimer(long millis, Runnable onExpiry);

        void cancelTimer();
    }

    public interface Listener {
        void onStep(Step step);

        void onCredentials(String ssid, String password);

        void onFailure(String reason);
    }

    static final long APPROVAL_TIMEOUT_MS = 90_000;
    static final long WAKE_TIMEOUT_MS = 2_000;
    static final long SETTLE_MS = 600;
    static final long REPLY_TIMEOUT_MS = 6_000;
    static final long RETRY_DELAY_MS = 400;
    static final int ATTEMPTS = 5;

    private static final int PIN_REPLY = 0x0745;
    private static final int APPROVAL = 0x0746;
    private static final int WAKE_REPLY = 0x5310;
    private static final int SSID_REPLY = 0x0707;
    private static final int PASSWORD_REPLY = 0x070E;

    private final Link link;
    private final Listener listener;
    private final String identifier;
    private Step step;
    private boolean settling;
    private String ssid;
    private int attempt;

    public PairingSession(String identifier, Link link, Listener listener) {
        this.identifier = identifier;
        this.link = link;
        this.listener = listener;
    }

    public void start() {
        enter(Step.PAIRING);
        send(Commands.sessionWake());
        send(Commands.setPairingPin(identifier, "osmo"));
        link.startTimer(APPROVAL_TIMEOUT_MS, this::approvalTimedOut);
    }

    public void stop() {
        step = null;
        link.cancelTimer();
    }

    public void onFrame(DumlFrame frame) {
        if (step == null) {
            return;
        }
        // The camera repeats its approval request until it is answered, whatever step we are on.
        if (frame.key() == APPROVAL && frame.flags == Commands.FLAG_REQUEST) {
            send(Commands.pairApprovalAck(frame.seq));
        }
        if ((step == Step.PAIRING || step == Step.AWAITING_APPROVAL)
                && (frame.key() == PIN_REPLY || frame.key() == APPROVAL)) {
            boolean mustApprove = frame.key() == PIN_REPLY && frame.payload.length >= 2
                    && frame.payload[1] == 0x02;
            if (mustApprove) {
                enter(Step.AWAITING_APPROVAL);
                link.startTimer(APPROVAL_TIMEOUT_MS, this::approvalTimedOut);
            } else {
                wake();
            }
        } else if (step == Step.WAKING_WIFI && !settling && frame.key() == WAKE_REPLY) {
            settle();
        } else if (step == Step.READING_SSID && frame.key() == SSID_REPLY) {
            String value = Duml.unpackStatusString(frame.payload);
            if (value.isEmpty()) {
                retry();
            } else {
                ssid = value;
                read(Step.READING_PASSWORD);
            }
        } else if (step == Step.READING_PASSWORD && frame.key() == PASSWORD_REPLY) {
            String value = Duml.unpackStatusString(frame.payload);
            if (value.isEmpty()) {
                retry();
            } else {
                stop();
                listener.onCredentials(ssid, value);
            }
        }
    }

    private void approvalTimedOut() {
        fail("Pairing timed out. Tap Approve on the camera if it asks.");
    }

    private void wake() {
        settling = false;
        enter(Step.WAKING_WIFI);
        send(Commands.wakeAccessPoint());
        link.startTimer(WAKE_TIMEOUT_MS, this::settle); // the reply is optional
    }

    private void settle() {
        settling = true;
        link.startTimer(SETTLE_MS, () -> read(Step.READING_SSID));
    }

    private void read(Step what) {
        attempt = 0;
        enter(what);
        request();
    }

    private void request() {
        attempt++;
        send(step == Step.READING_SSID ? Commands.getWifiSsid() : Commands.getWifiPassword());
        link.startTimer(REPLY_TIMEOUT_MS, this::retry);
    }

    private void retry() {
        if (attempt >= ATTEMPTS) {
            fail("The camera did not send its Wi-Fi details. Try again.");
            return;
        }
        link.startTimer(RETRY_DELAY_MS, this::request);
    }

    private void fail(String reason) {
        stop();
        listener.onFailure(reason);
    }

    private void enter(Step next) {
        step = next;
        listener.onStep(next);
    }

    private void send(DumlFrame frame) {
        link.send(Duml.encode(frame));
    }
}
