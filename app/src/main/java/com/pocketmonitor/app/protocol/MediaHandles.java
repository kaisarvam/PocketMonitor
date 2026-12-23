package com.pocketmonitor.app.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the camera's file numbers out of the listing. Deleting by the wrong number would erase
 * another file, so a number is kept only when what the record says agrees with the number that
 * the file's sequence predicts from the other records of the same storage. Record layout as
 * decoded by OpenCine's MediaManifest+DJIWire.swift.
 */
final class MediaHandles {
    private static final class Record {
        String path;
        int position;
        int end;
        int sequence;
        long marked;
        long candidate;
    }

    /** How many records must agree before the rule alone is trusted. */
    private static final int SETTLED = 8;

    private MediaHandles() {}

    /** {@code stores} holds the listing bytes of each storage on its own. */
    static void assign(List<Media.Item> items, List<byte[]> stores) {
        Map<String, Long> byPath = new HashMap<>();
        for (byte[] store : stores) {
            for (Map.Entry<String, Long> found : decode(store).entrySet()) {
                // The same path on both storages cannot be told apart.
                byPath.put(found.getKey(), byPath.containsKey(found.getKey()) ? 0L : found.getValue());
            }
        }
        Map<Long, Integer> uses = new HashMap<>();
        for (long handle : byPath.values()) {
            uses.merge(handle, 1, Integer::sum);
        }
        for (Media.Item item : items) {
            Long handle = byPath.get(item.path.substring(0, item.path.lastIndexOf('.')));
            item.handle = handle != null && uses.get(handle) == 1 ? handle : 0;
        }
    }

    /** Path without extension to file number; 0 where the two sources do not agree. */
    static Map<String, Long> decode(byte[] b) {
        List<Record> records = new ArrayList<>();
        for (int i = 0; i + 6 <= b.length; i++) {
            int length = (b[i + 1] & 0xFF) - 6;
            if (b[i] != 0x1A || b[i + 2] != 0 || b[i + 3] != 0 || b[i + 4] != 0 || b[i + 5] != 1
                    || length < 5 || i + 6 + length > b.length) {
                continue;
            }
            String path = new String(b, i + 6, length, StandardCharsets.ISO_8859_1);
            if (!path.startsWith("DCIM/")) {
                continue;
            }
            Record record = new Record();
            record.path = path;
            record.position = i;
            record.end = i + 6 + length;
            record.sequence = sequence(path);
            records.add(record);
            i = record.end - 1;
        }
        for (int k = 0; k < records.size(); k++) {
            Record r = records.get(k);
            int from = k > 0 ? records.get(k - 1).end : 0;
            int to = k + 1 < records.size() ? records.get(k + 1).position : b.length;
            for (int m = Math.max(from, 8); m + 4 <= to; m++) {
                if ((b[m] == 0x03 || b[m] == 0x00) && (b[m + 1] == (byte) 0xFF || b[m + 1] == (byte) 0xFE)
                        && b[m + 2] == 0x19 && b[m + 3] == 0x06) {
                    r.marked = u32(b, m - 8);
                    break;
                }
            }
            if (r.position >= 17 && b[r.position - 7] == 0x19 && b[r.position - 6] == 0x06) {
                r.candidate = u32(b, r.position - 17);
            }
        }

        // Numbers grow by a fixed step with the file's sequence number. Find the step and base
        // that most records agree on.
        List<Record> known = new ArrayList<>();
        for (Record r : records) {
            if (r.marked != 0 && r.sequence > 0) {
                known.add(r);
            }
        }
        known.sort((x, y) -> Integer.compare(x.sequence, y.sequence));
        Map<Long, Integer> steps = new HashMap<>();
        for (int i = 1; i < known.size(); i++) {
            long apart = known.get(i).sequence - known.get(i - 1).sequence;
            long gap = known.get(i).marked - known.get(i - 1).marked;
            if (apart > 0 && gap / apart > 0) {
                steps.merge(gap / apart, 1, Integer::sum);
            }
        }
        long step = mostCommon(steps, 1);
        Map<Long, Integer> bases = new HashMap<>();
        for (Record r : known) {
            bases.merge(r.marked - r.sequence * step, 1, Integer::sum);
        }
        long base = step == 0 ? 0 : mostCommon(bases, 2);

        // A few records carry no number of their own, or their neighbour's. Where many others agree on the
        // rule, and none reads a number that breaks it, the rule gives the number of those few.
        int agreeing = 0;
        boolean broken = false;
        java.util.Set<Long> numbers = new java.util.HashSet<>();
        for (Record r : records) {
            numbers.add(base + r.sequence * step);
        }
        for (Record r : known) {
            if (r.marked == base + r.sequence * step) {
                agreeing++;
            } else if (step != 0 && (r.marked - base) % step != 0) {
                broken = true;
            }
        }
        boolean settled = agreeing >= SETTLED && !broken;

        Map<String, Long> out = new HashMap<>();
        for (Record r : records) {
            long expected = base + r.sequence * step;
            boolean sure = step != 0 && base != 0 && r.sequence > 0
                    && (r.marked == expected || (r.marked == 0 && r.candidate == expected)
                    || settled && (r.marked == 0 || numbers.contains(r.marked))
                    && (r.candidate == 0 || r.candidate == expected));
            out.put(r.path, sure ? expected : 0L);
        }
        return out;
    }

    private static long mostCommon(Map<Long, Integer> counts, int atLeast) {
        long best = 0;
        int most = atLeast - 1;
        for (Map.Entry<Long, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > most) {
                most = entry.getValue();
                best = entry.getKey();
            }
        }
        return best;
    }

    /** The 0034 in DCIM/DJI_001/DJI_20260814125250_0034_D. */
    private static int sequence(String path) {
        String[] parts = path.substring(path.lastIndexOf('/') + 1).split("_");
        try {
            return parts.length < 4 ? 0 : Integer.parseInt(parts[parts.length - 2]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long u32(byte[] b, int at) {
        return ByteBuffer.wrap(b, at, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL;
    }
}
