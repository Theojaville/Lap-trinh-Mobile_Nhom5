package com.prosumerchat.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Chuẩn hóa đầu vào:
 * - Chống wildcard injection cho truy vấn LIKE trên Room DB (SRS mục 5.2).
 * - Lọc ký tự điều khiển ẩn & giới hạn độ dài tin nhắn 4.000 ký tự (không cắt vỡ emoji surrogate).
 */
public final class InputSanitizer {

    public static final int MAX_MESSAGE_LENGTH = 4000;

    private InputSanitizer() {
    }

    @NonNull
    public static String sanitizeLikeQuery(@Nullable String rawInput) {
        if (rawInput == null) {
            return "%";
        }
        String trimmed = rawInput.trim();
        if (trimmed.isEmpty()) {
            return "%";
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    @NonNull
    public static String stripControlChars(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\0') {
                continue;
            }
            if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') {
                continue;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    @NonNull
    public static String sanitizeChatMessage(@Nullable String raw) {
        String cleaned = stripControlChars(raw).trim();
        if (cleaned.length() <= MAX_MESSAGE_LENGTH) {
            return cleaned;
        }
        int end = MAX_MESSAGE_LENGTH;
        if (Character.isHighSurrogate(cleaned.charAt(end - 1))) {
            end--;
        }
        return cleaned.substring(0, Math.max(0, end)).trim();
    }
}
