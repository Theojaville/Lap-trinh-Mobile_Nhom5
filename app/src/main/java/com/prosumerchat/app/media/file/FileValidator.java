package com.prosumerchat.app.media.file;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;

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

    public static final long MAX_SOURCE_IMAGE_BYTES = 100L * 1024L * 1024L; // 100 MB
    public static final int MAX_IMAGE_EDGE_PX = 20_000;
    public static final long MAX_IMAGE_MEGAPIXELS = 210_000_000L; // 210 MP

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
    public static ValidationResult validateImageSource(@NonNull Context context, @NonNull Uri sourceUri) {
        byte[] header = new byte[32];
        int headerLen = 0;
        long totalBytes = 0L;

        try (InputStream is = context.getContentResolver().openInputStream(sourceUri)) {
            if (is == null) {
                return ValidationResult.invalid("Không thể mở tệp ảnh");
            }
            byte[] buf = new byte[8192];
            int read;
            while ((read = is.read(buf)) != -1) {
                if (headerLen < header.length) {
                    int copy = Math.min(read, header.length - headerLen);
                    System.arraycopy(buf, 0, header, headerLen, copy);
                    headerLen += copy;
                }
                totalBytes += read;
                if (totalBytes > MAX_SOURCE_IMAGE_BYTES) {
                    return ValidationResult.invalid("Ảnh gốc vượt quá giới hạn tối đa 100 MB");
                }
            }
        } catch (IOException e) {
            return ValidationResult.invalid("Không thể đọc tệp ảnh: " + e.getMessage());
        }

        if (totalBytes <= 0L) {
            return ValidationResult.invalid("Tệp ảnh rỗng (0 bytes)");
        }

        byte[] actualHeader = Arrays.copyOf(header, headerLen);
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream is = context.getContentResolver().openInputStream(sourceUri)) {
            if (is == null) {
                return ValidationResult.invalid("Không thể đọc kích thước ảnh");
            }
            BitmapFactory.decodeStream(is, null, bounds);
        } catch (IOException e) {
            return ValidationResult.invalid("Không thể đọc kích thước ảnh");
        }

        return validateImageMetadata(
                totalBytes,
                actualHeader,
                bounds.outWidth,
                bounds.outHeight,
                Build.VERSION.SDK_INT
        );
    }

    @NonNull
    public static ValidationResult validateImageMetadata(long fileSizeBytes,
                                                         @Nullable byte[] headerBytes,
                                                         int width,
                                                         int height,
                                                         int sdkInt) {
        if (fileSizeBytes <= 0L) {
            return ValidationResult.invalid("Tệp ảnh rỗng (0 bytes)");
        }
        if (fileSizeBytes > MAX_SOURCE_IMAGE_BYTES) {
            return ValidationResult.invalid("Ảnh gốc vượt quá giới hạn tối đa 100 MB");
        }
        String format = detectImageFormat(headerBytes);
        if (format == null) {
            return ValidationResult.invalid("Định dạng ảnh không hợp lệ hoặc bị chặn vì lý do bảo mật");
        }
        if ("heic".equals(format) && sdkInt < Build.VERSION_CODES.P) {
            return ValidationResult.invalid("Máy không hỗ trợ định dạng ảnh HEIC/HEIF (cần Android 9+)");
        }
        if ("avif".equals(format) && sdkInt < Build.VERSION_CODES.S) {
            return ValidationResult.invalid("Máy không hỗ trợ định dạng ảnh AVIF (cần Android 12+)");
        }
        if (width <= 0 || height <= 0) {
            return ValidationResult.invalid("Không thể xác định kích thước ảnh hợp lệ");
        }
        if (width > MAX_IMAGE_EDGE_PX || height > MAX_IMAGE_EDGE_PX) {
            return ValidationResult.invalid("Kích thước ảnh vượt quá giới hạn 20.000 px");
        }
        long pixels = (long) width * (long) height;
        if (pixels > MAX_IMAGE_MEGAPIXELS) {
            return ValidationResult.invalid("Độ phân giải ảnh vượt quá giới hạn 210 MP");
        }
        return ValidationResult.valid(format);
    }

    @Nullable
    public static String detectImageFormat(@Nullable byte[] h) {
        if (h == null || h.length < 3) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
            return "jpg";
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (h.length >= 8
                && (h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                && h[4] == 0x0D && h[5] == 0x0A && h[6] == 0x1A && h[7] == 0x0A) {
            return "png";
        }
        // WEBP: RIFF....WEBP
        if (h.length >= 12
                && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') {
            return "webp";
        }
        // GIF: GIF87a / GIF89a
        if (h.length >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8'
                && (h[4] == '7' || h[4] == '9') && h[5] == 'a') {
            return "gif";
        }
        // BMP: 42 4D
        if (h[0] == 'B' && h[1] == 'M') {
            return "bmp";
        }
        // ISO BMFF (HEIC/HEIF/AVIF): ....ftyp<brand>
        if (h.length >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            String brand = new String(h, 8, 4, StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);
            if ("avif".equals(brand) || "avis".equals(brand)) {
                return "avif";
            }
            if ("heic".equals(brand) || "heix".equals(brand)
                    || "hevc".equals(brand) || "hevx".equals(brand)
                    || "mif1".equals(brand) || "msf1".equals(brand)) {
                return "heic";
            }
        }
        return null;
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
