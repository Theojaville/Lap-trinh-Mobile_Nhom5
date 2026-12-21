package com.prosumerchat.app.media.file;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class FileValidatorImageTest {

    @Test
    public void validateImageMetadata_blocksOversizedAndMaliciousHeaders() {
        byte[] jpegHeader = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        byte[] pngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
        byte[] apkZipHeader = new byte[]{'P', 'K', 0x03, 0x04};
        byte[] exeHeader = new byte[]{'M', 'Z', 0x00, 0x00};
        byte[] svgHeader = "<svg><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8);

        assertTrue(FileValidator.validateImageMetadata(1024L, jpegHeader, 1920, 1080, 34).isValid);
        assertTrue(FileValidator.validateImageMetadata(FileValidator.MAX_SOURCE_IMAGE_BYTES, pngHeader, 16320, 12240, 34).isValid);

        // > 100 MB
        assertFalse(FileValidator.validateImageMetadata(FileValidator.MAX_SOURCE_IMAGE_BYTES + 1L, jpegHeader, 1920, 1080, 34).isValid);
        // > 210 MP
        assertFalse(FileValidator.validateImageMetadata(5_000_000L, jpegHeader, 15000, 15000, 34).isValid);

        // Disguised APK / EXE / SVG
        assertFalse(FileValidator.validateImageMetadata(1024L, apkZipHeader, 100, 100, 34).isValid);
        assertFalse(FileValidator.validateImageMetadata(1024L, exeHeader, 100, 100, 34).isValid);
        assertFalse(FileValidator.validateImageMetadata(1024L, svgHeader, 100, 100, 34).isValid);
    }

    @Test
    public void validateImageMetadata_checksHeicAndAvifApiLevels() {
        byte[] heicHeader = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'h', 'e', 'i', 'c'};
        byte[] avifHeader = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'a', 'v', 'i', 'f'};

        assertFalse(FileValidator.validateImageMetadata(1024L, heicHeader, 1000, 1000, 27).isValid);
        assertTrue(FileValidator.validateImageMetadata(1024L, heicHeader, 1000, 1000, 28).isValid);

        assertFalse(FileValidator.validateImageMetadata(1024L, avifHeader, 1000, 1000, 30).isValid);
        assertTrue(FileValidator.validateImageMetadata(1024L, avifHeader, 1000, 1000, 31).isValid);
    }
}
