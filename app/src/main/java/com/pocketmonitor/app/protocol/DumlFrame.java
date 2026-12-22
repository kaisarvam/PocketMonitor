package com.pocketmonitor.app.protocol;

/** One DUML frame, without the header and checksums that {@link Duml} adds and verifies. */
public final class DumlFrame {
    public final int sender;
    public final int receiver;
    public final int seq;
    public final int flags;
    public final int cmdSet;
    public final int cmdId;
    public final byte[] payload;

    public DumlFrame(int sender, int receiver, int seq, int flags, int cmdSet, int cmdId,
            byte[] payload) {
        this.sender = sender;
        this.receiver = receiver;
        this.seq = seq;
        this.flags = flags;
        this.cmdSet = cmdSet;
        this.cmdId = cmdId;
        this.payload = payload;
    }

    /** {@code cmdSet << 8 | cmdId}, used to match a reply to what is being waited for. */
    public int key() {
        return cmdSet << 8 | cmdId;
    }
}
