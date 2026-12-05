package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.media.file.FileValidator;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class FileValidatorTest {

    @Test
    public void validPdfUnder10Mb_isAccepted() {
        byte[] pdfHeader = "%PDF-1.7\n...".getBytes(StandardCharsets.US_ASCII);
        FileValidator.ValidationResult res = FileValidator.validateDocumentMetadata(
                "HopDong_2026.pdf",
                "application/pdf",
                2 * 1024 * 1024L,
                pdfHeader
        );
        assertTrue(res.isValid);
        assertEquals("pdf", res.normalizedExtension);
    }

    @Test
    public void validDocxAndZipUnder10Mb_areAccepted() {
        byte[] zipHeader = new byte[]{'P', 'K', 0x03, 0x04, 0x14, 0x00};
        FileValidator.ValidationResult docx = FileValidator.validateDocumentMetadata(
                "BaoCao.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                512_000L,
                zipHeader
        );
        assertTrue(docx.isValid);
    }

    @Test
    public void executableApkExeBatSh_areStrictlyBlocked() {
        assertFalse(FileValidator.validateDocumentMetadata("app.apk", "application/vnd.android.package-archive", 1024, null).isValid);
        assertFalse(FileValidator.validateDocumentMetadata("payload.exe", "application/x-msdownload", 1024, null).isValid);
        assertFalse(FileValidator.validateDocumentMetadata("run.bat", "application/x-bat", 1024, null).isValid);
        assertFalse(FileValidator.validateDocumentMetadata("deploy.sh", "application/x-sh", 1024, null).isValid);
    }

    @Test
    public void disguisedExeRenamedToPdf_isBlockedByMagicBytes() {
        byte[] mzHeader = new byte[]{0x4D, 0x5A, (byte) 0x90, 0x00}; // 'M''Z' PE Executable
        FileValidator.ValidationResult res = FileValidator.validateDocumentMetadata(
                "fake_invoice.pdf",
                "application/pdf",
                4096L,
                mzHeader
        );
        assertFalse(res.isValid);
    }

    @Test
    public void fileOver10MbFreeTierLimit_isRejected() {
        byte[] pdfHeader = "%PDF-1.5".getBytes(StandardCharsets.US_ASCII);
        FileValidator.ValidationResult res = FileValidator.validateDocumentMetadata(
                "huge.pdf",
                "application/pdf",
                CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES + 1L,
                pdfHeader
        );
        assertFalse(res.isValid);
    }
}
