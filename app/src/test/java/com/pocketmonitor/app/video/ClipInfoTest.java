package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import org.junit.Test;

public class ClipInfoTest {
    @Test public void readsDlog2FromRealMetadata() throws Exception {
        File f = File.createTempFile("clip", ".mp4");
        try (InputStream in = getClass().getResourceAsStream("/clip_meta_tail.bin");
                FileOutputStream out = new FileOutputStream(f)) {
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
            }
        }
        assertEquals("D-Log2", ClipInfo.gamma(f));
        assertEquals(ClipInfo.DLOG2, ClipInfo.source(f));
        f.delete();
    }
}
