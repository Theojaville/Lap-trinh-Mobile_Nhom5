package com.prosumerchat.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Chuẩn hóa đầu vào chống SQL Injection cho truy vấn LIKE trên Room DB (SRS mục 5.2).
 * Escape các ký tự đặc biệt '\', '%', '_' trước khi bind vào LIKE :query ESCAPE '\'.
 */
public final class InputSanitizer {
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
}
