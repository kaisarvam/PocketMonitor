package com.pocketmonitor.app.video;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Reads what the camera wrote into a clip about how it was recorded. DJI stores the colour mode as the
 * {@code com.dji.camera.ColorGammaSxS} item of the MP4's metadata ("D-Log2", "D-Log", ...).
 */
public final class ClipInfo {
    public static final int NORMAL = 0;
    public static final int DLOG2 = 1;
    public static final int DLOG = 2;
    public static final int UNKNOWN = -1;

    private ClipInfo() {
    }

    /** The colour mode text written by the camera, or null when the file does not say. */
    public static String gamma(File file) {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long length = in.length();
            int size = (int) Math.min(length, 400_000);
            byte[] tail = new byte[size];
            in.seek(length - size);
            in.readFully(tail);
            String found = find(tail);
            if (found != null || length <= size) {
                return found;
            }
            // Some files keep the metadata near the start instead.
            int head = (int) Math.min(length, 400_000);
            byte[] first = new byte[head];
            in.seek(0);
            in.readFully(first);
            return find(first);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** {@link #NORMAL}, {@link #DLOG2}, {@link #DLOG}, or {@link #UNKNOWN}. */
    public static int source(File file) {
        return of(gamma(file));
    }

    /** The same from a slice of a clip that holds its metadata, or {@link #UNKNOWN}. */
    public static int source(byte[] slice) {
        return of(find(slice));
    }

    private static int of(String gamma) {
        if (gamma == null) {
            return UNKNOWN;
        }
        String g = gamma.toLowerCase(java.util.Locale.ROOT).replace("-", "").replace("_", "").replace(" ", "");
        if (g.contains("dlog2")) {
            return DLOG2;
        }
        if (g.contains("dlog")) {
            return DLOG;
        }
        return NORMAL;
    }

    public static String label(int source) {
        return source == DLOG2 ? "D-Log2" : source == DLOG ? "D-Log" : source == NORMAL ? "Normal" : "Unknown";
    }

    static String find(byte[] data) {
        byte[] key = "mdtacom.dji.camera.ColorGammaSxS".getBytes(StandardCharsets.US_ASCII);
        int at = indexOf(data, key, 0);
        if (at < 0) {
            return null;
        }
        // The keys atom lists every key in order; the item list uses the same numbers, counted from 1.
        int keys = lastIndexOf(data, "keys".getBytes(StandardCharsets.US_ASCII), at);
        if (keys < 0) {
            return null;
        }
        int pos = keys + 4 + 4; // after the name, the version/flags and the entry count
        int count = int32(data, keys + 8);
        int wanted = -1;
        pos = keys + 12;
        for (int i = 1; i <= count && pos + 8 <= data.length; i++) {
            int entry = int32(data, pos);
            if (entry < 8) {
                return null;
            }
            if (pos + 8 + key.length - 4 <= data.length && startsWith(data, pos + 8, key, 4)) {
                wanted = i;
                break;
            }
            pos += entry;
        }
        if (wanted < 0) {
            return null;
        }
        int ilst = indexOf(data, "ilst".getBytes(StandardCharsets.US_ASCII), keys);
        if (ilst < 0) {
            return null;
        }
        pos = ilst + 4;
        while (pos + 16 <= data.length) {
            int item = int32(data, pos);
            int index = int32(data, pos + 4);
            if (item < 24 || pos + item > data.length) {
                return null;
            }
            if (index == wanted) {
                // item: size, index, then a "data" atom: size, "data", type, locale, value
                int valueStart = pos + 8 + 16;
                int valueEnd = pos + item;
                return new String(data, valueStart, Math.max(0, valueEnd - valueStart), StandardCharsets.UTF_8)
                        .trim();
            }
            pos += item;
        }
        return null;
    }

    private static boolean startsWith(byte[] data, int at, byte[] key, int skip) {
        // keys are stored as a 4-byte namespace ("mdta") followed by the name
        for (int i = skip; i < key.length; i++) {
            if (data[at + i - skip + 0 + 0] != key[i]) {
                return false;
            }
        }
        return true;
    }

    private static int int32(byte[] d, int at) {
        return (d[at] & 0xFF) << 24 | (d[at + 1] & 0xFF) << 16 | (d[at + 2] & 0xFF) << 8 | (d[at + 3] & 0xFF);
    }

    private static int indexOf(byte[] data, byte[] key, int from) {
        outer:
        for (int i = Math.max(0, from); i <= data.length - key.length; i++) {
            for (int k = 0; k < key.length; k++) {
                if (data[i + k] != key[k]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static int lastIndexOf(byte[] data, byte[] key, int before) {
        for (int i = Math.min(before, data.length - key.length); i >= 0; i--) {
            boolean same = true;
            for (int k = 0; k < key.length; k++) {
                if (data[i + k] != key[k]) {
                    same = false;
                    break;
                }
            }
            if (same) {
                return i;
            }
        }
        return -1;
    }
}
