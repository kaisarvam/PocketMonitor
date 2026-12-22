package com.pocketmonitor.app.protocol;

import java.util.Map;

/**
 * Model id from DJI advertisement data (company id already stripped). Ported from OpenCine's
 * BleAdvert.swift. Newer cameras leave the classic id at zero and carry a product type instead.
 */
public final class BleAdvert {
    public static final int UNKNOWN = -1;

    private static final Map<Integer, Integer> MODEL_BY_PRODUCT_TYPE = Map.ofEntries(
            Map.entry(40, 0x06), Map.entry(143, 0x10), Map.entry(231, 0x12),
            Map.entry(203, 0x14), Map.entry(235, 0x15), Map.entry(224, 0x17),
            Map.entry(223, 0x18), Map.entry(222, 0x19), Map.entry(145, 0x20),
            Map.entry(219, 0x21), Map.entry(218, 0x22), Map.entry(229, 0x87));

    private BleAdvert() {}

    public static int modelId(byte[] p) {
        int legacy = p.length >= 2 ? u16(p, 0) : 0;
        if (p.length >= 12 && (p[5] & 0x04) != 0) {
            Integer mapped = MODEL_BY_PRODUCT_TYPE.get(u16(p, 10));
            if (mapped != null) {
                return mapped;
            }
        }
        return legacy == 0 ? UNKNOWN : legacy;
    }

    private static int u16(byte[] p, int at) {
        return (p[at] & 0xFF) | (p[at + 1] & 0xFF) << 8;
    }
}
