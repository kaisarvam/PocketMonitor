package com.pocketmonitor.app.protocol;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Lists the camera's photos and videos. Commands ported from OpenCine's
 * MediaManifest+DJIWire.swift; of each record only the file paths are read.
 */
public final class Media {
    /** One photo or clip. {@code thumb} and {@code proxy} are null when the camera lists none. */
    public static final class Item {
        public final String path;
        public String thumb;
        public String proxy;
        /** The camera's number for this file, used to delete it. 0 when it could not be read surely. */
        public long handle;

        /** Set for a file already on this device: {@link #path} is then its own path. */
        public boolean saved;
        /** The device's address for a saved file, used to share and delete it. */
        public String uri;

        Item(String path) {
            this.path = path;
        }

        public static Item saved(String path, String uri) {
            Item item = new Item(path);
            item.saved = true;
            item.uri = uri;
            return item;
        }

        public String name() {
            return path.substring(path.lastIndexOf('/') + 1);
        }

        public boolean isVideo() {
            String lower = path.toLowerCase(Locale.ROOT);
            return lower.endsWith(".mp4") || lower.endsWith(".mov");
        }
    }

    /** Collects the listing, which arrives in pieces as 00/27 frames. */
    public static final class Assembler {
        private final TreeMap<Integer, ByteArrayOutputStream> streams = new TreeMap<>();

        /** True if the frame added to the listing. */
        public boolean add(DumlFrame frame) {
            byte[] p = frame.payload;
            if (frame.key() != 0x0027 || p.length <= 10 || p[0] != 0x4A || p[1] != 0x01) {
                return false;
            }
            streams.computeIfAbsent(p[4] & 0xFF, k -> new ByteArrayOutputStream())
                    .write(p, 10, p.length - 10);
            return true;
        }

        public void clear() {
            streams.clear();
        }

        /** Newest first. */
        public List<Item> items() {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            for (ByteArrayOutputStream stream : streams.values()) {
                all.write(stream.toByteArray(), 0, stream.size());
            }
            List<Item> items = parse(all.toByteArray());
            List<byte[]> stores = new ArrayList<>();
            for (ByteArrayOutputStream stream : streams.values()) {
                stores.add(stream.toByteArray());
            }
            MediaHandles.assign(items, stores);
            return items;
        }
    }

    private Media() {}

    public static DumlFrame playback(boolean enter) {
        return camera(0x02, 0x0C, new byte[] {1, 1, 0, (byte) (enter ? 1 : 0)});
    }

    /** Erases one file for good. {@code counter} only has to differ from one request to the next. */
    public static DumlFrame delete(long handle, int counter) {
        java.nio.ByteBuffer p = java.nio.ByteBuffer.allocate(18).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        p.put((byte) 1).putInt((int) handle).putInt(counter).put((byte) 0).putInt(1)
                .put(new byte[] {1, 1, 0, 0});
        return camera(0x00, 0x28, p.array());
    }

    /** Sent before the two listing requests. */
    public static DumlFrame trigger() {
        return camera(0x00, 0x26, new byte[] {0x4A, 0x04, 0x0E, 0x10, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0});
    }

    /** The newest page of one store: the memory card, or the built-in storage. */
    public static DumlFrame list(int counter, boolean internal) {
        byte[] p = {0x4A, 0x00, 0x2A, 0x10, 1, 0, 0, 0, 0, 0, 1, 0, 0, 0, 0x2D, 0x00, 0x0D, 0x01,
            0x00, -1, -1, -1, -1, -1, -1, -1, -1, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        p = java.util.Arrays.copyOf(p, 41);
        p[4] = (byte) counter;
        p[13] = (byte) (internal ? 0x40 : 0);
        return camera(0x00, 0x26, p);
    }

    /**
     * The listing holds, per file, a name with its extension, the folder path without an
     * extension, and the thumbnail path without one. Runs of printable bytes carry them.
     */
    static List<Item> parse(byte[] b) {
        List<String> runs = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        for (byte x : b) {
            if (x >= 0x20 && x < 0x7F) {
                run.append((char) x);
            } else {
                if (run.length() >= 5) {
                    runs.add(run.toString());
                }
                run.setLength(0);
            }
        }
        java.util.regex.Pattern name = java.util.regex.Pattern.compile(
                "[A-Za-z]{3}_\\d+_\\d+_[A-Za-z]\\.[A-Za-z0-9]{3}");
        List<Item> out = new ArrayList<>();
        String ext = null;
        Item current = null;
        for (String text : runs) {
            java.util.regex.Matcher m = name.matcher(text);
            int folder = text.indexOf("DCIM/");
            int thumb = text.indexOf("MISC/THM/");
            if (m.find()) {
                ext = m.group().substring(m.group().lastIndexOf('.'));
                current = null;
            } else if (folder >= 0 && ext != null) {
                current = new Item(text.substring(folder) + ext);
                out.add(current);
            } else if (thumb >= 0 && current != null) {
                current.thumb = text.substring(thumb);
            }
        }
        out.sort((x, y) -> y.name().compareTo(x.name())); // names begin with the date and time
        return out;
    }

    private static String stem(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        int dot = name.indexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private static DumlFrame camera(int set, int command, byte[] payload) {
        return new DumlFrame(0x02, 0x01, 0, Commands.FLAG_REQUEST, set, command, payload);
    }
}
