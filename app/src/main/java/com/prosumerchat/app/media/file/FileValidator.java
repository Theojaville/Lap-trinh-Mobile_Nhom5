package com.prosumerchat.app.media.file;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.remote.CloudinaryConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Kiểm duyệt tệp tài liệu theo SRS FR-05.02:
 * - Cho phép: PDF, DOCX, XLSX, PPTX, ZIP (tối đa 10MB Free Tier).
 * - Cấm tuyệt đối tệp thực thi: APK, EXE, BAT, SH, CMD, MSI, JAR, DEX, SO...
 * - Kiểm tra 3 lớp: Phần mở rộng + MIME type + Magic Bytes header (chống đổi đuôi tệp).
 */
public final class FileValidator {

    public static final Set<String> ALLOWED_DOCUMENT_EXTENSIONS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("pdf", "docx", "xlsx", "pptx", "zip"))
    );

    public static final Set<String> BLOCKED_EXECUTABLE_EXTENSIONS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "apk", "aab", "exe", "bat", "sh", "cmd", "msi", "com", "vbs",
                    "vbe", "js", "jse", "jar", "dex", "so", "elf", "ps1", "py",
                    "scr", "pif", "gadget", "hta", "cpl", "msc", "wsf", "deb", "rpm"
            ))
    );

    public static final Set<String> ALLOWED_DOCUMENT_MIMES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    "application/zip",
                    "application/x-zip-compressed",
                    "application/octet-stream" // Một số máy Android trả về octet-stream cho .docx/.zip -> sẽ kiểm tra kỹ bằng Magic Bytes
            ))
    );

    public static final Set<String> BLOCKED_EXECUTABLE_MIMES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList(
                    "application/vnd.android.package-archive",
                    "application/x-msdownload",
                    "application/x-msdos-program",
                    "application/x-executable",
                    "application/x-sh",
                    "text/x-shellscript",
                    "application/x-bat",
                    "application/java-archive"
            ))
    );

    public static final class ValidationResult {
        public final boolean isValid;
        @NonNull
        public final String message;
        @NonNull
        public final String normalizedExtension;

        private ValidationResult(boolean isValid, @NonNull String message, @NonNull String normalizedExtension) {
            this.isValid = isValid;
            this.message = message;
            this.normalizedExtension = normalizedExtension;
        }

        @NonNull
        public static ValidationResult valid(@NonNull String ext) {
            return new ValidationResult(true, "Tệp hợp lệ", ext);
        }

        @NonNull
        public static ValidationResult invalid(@NonNull String reason) {
            return new ValidationResult(false, reason, "");
        }
    }

    private FileValidator() {
    }

    @NonNull
    public static ValidationResult validateDocument(@NonNull File file, @Nullable String mimeType) {
        if (!file.exists() || !file.isFile()) {
            return ValidationResult.invalid("Tệp không tồn tại");
        }
        byte[] header = readHeaderBytes(file, 512);
        return validateDocumentMetadata(file.getName(), mimeType, file.length(), header);
    }

    @NonNull
    public static ValidationResult validateDocumentMetadata(@Nullable String fileName,
                                                            @Nullable String mimeType,
                                                            long fileSizeBytes,
                                                            @Nullable byte[] headerBytes) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return ValidationResult.invalid("Tên tệp không hợp lệ");
        }

        String ext = extractExtension(fileName);
        if (ext.isEmpty()) {
            return ValidationResult.invalid("Tệp phải có phần mở rộng (PDF, DOCX, XLSX, PPTX, ZIP)");
        }

        if (BLOCKED_EXECUTABLE_EXTENSIONS.contains(ext)) {
            return ValidationResult.invalid("Bị chặn vì là tệp thực thi nguy hiểm (." + ext + ")");
        }

        if (!ALLOWED_DOCUMENT_EXTENSIONS.contains(ext)) {
            return ValidationResult.invalid("Định dạng ." + ext + " không được hỗ trợ. Chỉ cho phép PDF, DOCX, XLSX, PPTX, ZIP");
        }

        if (mimeType != null && !mimeType.trim().isEmpty()) {
            String normalizedMime = mimeType.trim().toLowerCase(Locale.ROOT);
            if (BLOCKED_EXECUTABLE_MIMES.contains(normalizedMime)) {
                return ValidationResult.invalid("MIME type bị cấm: " + normalizedMime);
            }
            if (!ALLOWED_DOCUMENT_MIMES.contains(normalizedMime)) {
                return ValidationResult.invalid("MIME type không nằm trong danh sách cho phép: " + normalizedMime);
            }
        }

        if (fileSizeBytes <= 0) {
            return ValidationResult.invalid("Tệp rỗng (0 bytes)");
        }
        if (fileSizeBytes > CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES) {
            return ValidationResult.invalid("Tệp vượt quá giới hạn 10MB của Cloudinary Free Tier");
        }

        if (headerBytes != null && headerBytes.length >= 2) {
            if (isExecutableMagicBytes(headerBytes)) {
                return ValidationResult.invalid("Phát hiện chữ ký nhị phân tệp thực thi (Magic Bytes) bị cấm");
            }
            if ("pdf".equals(ext) && !startsWithAscii(headerBytes, "%PDF-")) {
                return ValidationResult.invalid("Nội dung tệp không đúng định dạng PDF thật");
            }
            if (("zip".equals(ext) || "docx".equals(ext) || "xlsx".equals(ext) || "pptx".equals(ext))
                    && !(headerBytes[0] == 'P' && headerBytes[1] == 'K')) {
                return ValidationResult.invalid("Nội dung tệp không đúng cấu trúc ZIP/Office OpenXML");
            }
            if ("zip".equals(ext) && containsAscii(headerBytes, "AndroidManifest.xml")) {
                return ValidationResult.invalid("Phát hiện gói APK giả mạo định dạng ZIP");
            }
        }

        return ValidationResult.valid(ext);
    }

    @NonNull
    public static String extractExtension(@NonNull String fileName) {
        String clean = fileName.trim();
        int dot = clean.lastIndexOf('.');
        if (dot < 0 || dot == clean.length() - 1) {
            return "";
        }
        return clean.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static boolean isExecutableMagicBytes(@NonNull byte[] header) {
        // Windows PE (.exe / .dll / .msi / .com): 'M''Z'
        if (header.length >= 2 && header[0] == 0x4D && header[1] == 0x5A) {
            return true;
        }
        // Linux ELF (.so / ELF executable): 0x7F 'E''L''F'
        if (header.length >= 4 && header[0] == 0x7F && header[1] == 'E' && header[2] == 'L' && header[3] == 'F') {
            return true;
        }
        // Android DEX: 'd''e''x''\n'
        if (header.length >= 4 && header[0] == 'd' && header[1] == 'e' && header[2] == 'x' && header[3] == '\n') {
            return true;
        }
        // Shell script shebang: '#''!'
        if (header.length >= 2 && header[0] == '#' && header[1] == '!') {
            return true;
        }
        return false;
    }

    private static boolean startsWithAscii(@NonNull byte[] data, @NonNull String prefix) {
        byte[] prefixBytes = prefix.getBytes(StandardCharsets.US_ASCII);
        if (data.length < prefixBytes.length) {
            return false;
        }
        for (int i = 0; i < prefixBytes.length; i++) {
            if (data[i] != prefixBytes[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean containsAscii(@NonNull byte[] data, @NonNull String token) {
        String text = new String(data, StandardCharsets.ISO_8859_1);
        return text.contains(token);
    }

    @Nullable
    public static byte[] readHeaderBytes(@NonNull File file, int maxBytes) {
        byte[] buffer = new byte[maxBytes];
        try (InputStream is = new FileInputStream(file)) {
            int read = is.read(buffer);
            if (read <= 0) {
                return new byte[0];
            }
            return Arrays.copyOf(buffer, read);
        } catch (IOException e) {
            return null;
        }
    }
}
