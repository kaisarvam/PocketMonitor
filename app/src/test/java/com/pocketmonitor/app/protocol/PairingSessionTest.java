package com.pocketmonitor.app.protocol;

import static com.pocketmonitor.app.protocol.DumlTest.bytes;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PairingSessionTest implements PairingSession.Link, PairingSession.Listener {
    private final List<DumlFrame> sent = new ArrayList<>();
    private final List<PairingSession.Step> steps = new ArrayList<>();
    private final PairingSession session = new PairingSession("0123456789abcdef0123456789abcdef", this, this);
    private Runnable timer;
    private String result;
    private String failure;

    @Override public void send(byte[] frame) {
        sent.add(new DumlAssembler().append(frame).get(0));
    }

    @Override public void startTimer(long millis, Runnable onExpiry) { timer = onExpiry; }

    @Override public void cancelTimer() { timer = null; }

    @Override public void onStep(PairingSession.Step step) { steps.add(step); }

    @Override public void onCredentials(String ssid, String password) {
        result = ssid + "/" + password;
    }

    @Override public void onFailure(String reason) { failure = reason; }

    private void expire() {
        Runnable due = timer;
        timer = null;
        due.run();
    }

    private void camera(int flags, int set, int id, int seq, byte[] payload) {
        session.onFrame(new DumlFrame(0x07, 0x02, seq, flags, set, id, payload));
    }

    private int lastKey() {
        return sent.get(sent.size() - 1).key();
    }

    @Test public void firstTimePairingWaitsForApprovalThenReadsCredentials() {
        session.start();
        camera(0xC0, 0x07, 0x45, 0x8092, bytes(0, 2));
        assertEquals(PairingSession.Step.AWAITING_APPROVAL, steps.get(steps.size() - 1));

        camera(0x40, 0x07, 0x46, 0x1234, bytes(1));
        DumlFrame ack = sent.get(sent.size() - 2);
        assertEquals(0x0746, ack.key());
        assertEquals(0x1234, ack.seq);
        assertEquals(0x5310, lastKey());

        camera(0xC0, 0x53, 0x10, 0x8053, bytes(1, 0, 0, 0));
        expire(); // settle
        assertEquals(0x0707, lastKey());
        camera(0xC0, 0x07, 0x07, 0x8007, bytes(0, 4, 'O', 's', 'm', 'o'));
        assertEquals(0x070E, lastKey());
        camera(0xC0, 0x07, 0x0E, 0x800E, bytes(0, 3, 'p', 'w', '1'));

        assertEquals("Osmo/pw1", result);
        assertNull(timer);
    }

    @Test public void alreadyPairedSkipsApprovalAndToleratesMissingWakeReply() {
        session.start();
        camera(0xC0, 0x07, 0x45, 0x8092, bytes(0, 1));
        expire(); // no wake reply
        expire(); // settle
        assertEquals(0x0707, lastKey());
    }

    @Test public void emptyRepliesGiveUpAfterFiveAttempts() {
        session.start();
        camera(0xC0, 0x07, 0x45, 0x8092, bytes(0, 1));
        expire();
        expire();
        for (int i = 0; i < PairingSession.ATTEMPTS; i++) {
            camera(0xC0, 0x07, 0x07, 0x8007, bytes(0, 0));
            if (failure == null) {
                expire(); // retry delay
            }
        }
        assertEquals("The camera did not send its Wi-Fi details. Try again.", failure);
        assertNull(result);
    }

    @Test public void unansweredPairingTimesOut() {
        session.start();
        expire();
        assertEquals("Pairing timed out. Tap Approve on the camera if it asks.", failure);
    }
}
