package com.pocketmonitor.app.protocol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.List;
import org.junit.Test;

public class MediaTest {
    private static void text(ByteArrayOutputStream out, String text) {
        out.write(0x1A);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0);
        out.write(0x40);
        out.write(text.getBytes(), 0, text.length());
        out.write(0);
    }

    @Test public void readsFilesFromTheCamerasListing() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(new byte[] {0x4A, 1, 0, 0, 2, 0, 0, 0, 0, 0}, 0, 10);
        for (String id : new String[] {"20261221033550_0002", "20261221033818_0003"}) {
            text(body, "DJI_" + id + "_D.JPG");
            text(body, "DCIM/DJI_001/DJI_" + id + "_D");
            text(body, "MISC/THM/DJI_001/DJI_" + id + "_D");
        }
        Media.Assembler assembler = new Media.Assembler();
        assertTrue(assembler.add(new DumlFrame(1, 2, 0, 0, 0x00, 0x27, body.toByteArray())));
        List<Media.Item> items = assembler.items();
        assertEquals(2, items.size());
        assertEquals("DJI_20261221033818_0003_D.JPG", items.get(0).name());
        assertEquals("DCIM/DJI_001/DJI_20261221033818_0003_D.JPG", items.get(0).path);
        assertEquals("MISC/THM/DJI_001/DJI_20261221033818_0003_D", items.get(0).thumb);
        assertEquals(41, Media.list(2, true).payload.length);
    }
}
