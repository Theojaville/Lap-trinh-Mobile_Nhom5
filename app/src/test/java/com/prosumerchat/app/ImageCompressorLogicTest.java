package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;

import android.graphics.Bitmap;
import android.os.Build;

import com.prosumerchat.app.media.image.ImageCompressor;

import org.junit.Test;

public class ImageCompressorLogicTest {

    @Test
    public void calculateTargetDimensions_landscapeOver1600_scalesProportionally() {
        ImageCompressor.Dimensions d = ImageCompressor.calculateTargetDimensions(3200, 1600, 1600);
        assertEquals(1600, d.width);
        assertEquals(800, d.height);
    }

    @Test
    public void calculateTargetDimensions_portraitOver1600_scalesProportionally() {
        ImageCompressor.Dimensions d = ImageCompressor.calculateTargetDimensions(1800, 3600, 1600);
        assertEquals(800, d.width);
        assertEquals(1600, d.height);
    }

    @Test
    public void calculateTargetDimensions_smallerThanLimit_keepsOriginal() {
        ImageCompressor.Dimensions d = ImageCompressor.calculateTargetDimensions(1024, 768, 1600);
        assertEquals(1024, d.width);
        assertEquals(768, d.height);
    }

    @Test
    @SuppressWarnings("deprecation")
    public void selectWebpFormat_respectsMinSdk25ToSdk37() {
        assertEquals(Bitmap.CompressFormat.WEBP, ImageCompressor.selectWebpFormat(Build.VERSION_CODES.N_MR1));
        assertEquals(Bitmap.CompressFormat.WEBP, ImageCompressor.selectWebpFormat(Build.VERSION_CODES.Q));
        assertEquals(Bitmap.CompressFormat.WEBP_LOSSY, ImageCompressor.selectWebpFormat(Build.VERSION_CODES.R));
        assertEquals(Bitmap.CompressFormat.WEBP_LOSSY, ImageCompressor.selectWebpFormat(37));
    }
}
