package com.prosumerchat.app.media.image;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ImageCompressorLogicTest {

    @Test
    public void calculateInSampleSizeForMaxPixels_caps48MpAnd200MpBelow24MpAndPreserves16Mp() {
        // 16 MP (4608 x 3456 = 15.9 MP) -> giữ nguyên inSampleSize = 1
        assertEquals(1, ImageCompressor.calculateInSampleSizeForMaxPixels(4608, 3456, ImageCompressor.MAX_HD_DECODE_PIXELS));

        // 48 MP (8000 x 6000) -> sample >= 2 (~12 MP <= 24 MP)
        int s48 = ImageCompressor.calculateInSampleSizeForMaxPixels(8000, 6000, ImageCompressor.MAX_HD_DECODE_PIXELS);
        assertTrue(s48 >= 2);
        assertTrue((8000L / s48) * (6000L / s48) <= ImageCompressor.MAX_HD_DECODE_PIXELS);

        // 200 MP (16320 x 12240) -> sample >= 4 (<= 24 MP)
        int s200 = ImageCompressor.calculateInSampleSizeForMaxPixels(16320, 12240, ImageCompressor.MAX_HD_DECODE_PIXELS);
        assertTrue(s200 >= 4);
        assertTrue((16320L / s200) * (12240L / s200) <= ImageCompressor.MAX_HD_DECODE_PIXELS);
    }
}
