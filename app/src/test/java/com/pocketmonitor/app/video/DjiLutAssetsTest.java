package com.pocketmonitor.app.video;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import org.junit.Test;

public class DjiLutAssetsTest {
    @Test public void bundledDjiLutsParseAndBrightenFlatFootage() throws IOException {
        File[] files = new File("src/main/assets/luts/dji").listFiles((d, n) -> n.endsWith(".cube"));
        // A fresh clone does not have DJI's files (they are not ours to publish), so skip there.
        org.junit.Assume.assumeTrue(files != null && files.length > 0);
        assertTrue(files.length == 2);
        for (File file : files) {
            try (FileReader in = new FileReader(file)) {
                CubeLut lut = CubeLut.parse(in);
                assertEquals(file.getName(), 33, lut.size);
                // D-Log2 is flat: a mid-grey sits low, and the conversion lifts contrast in the highlights.
                float[] shadow = {0.2f, 0.2f, 0.2f};
                float[] high = {0.7f, 0.7f, 0.7f};
                lut.apply(shadow);
                lut.apply(high);
                assertTrue(file.getName(), high[0] - shadow[0] > 0.4f);
                assertTrue(file.getName(), shadow[0] < 0.2f);
                System.out.println(file.getName() + " 0.2->" + shadow[0] + " 0.7->" + high[0]);
            }
        }
    }
}
