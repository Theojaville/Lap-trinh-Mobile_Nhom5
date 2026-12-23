package com.prosumerchat.app.ui.profile;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * QrPayloadPolicy — Tạo và kiểm tra payload mã QR tài khoản (Đợt 11).
 * Định dạng chuẩn: {@code otter://user/{uid}}.
 */
public final class QrPayloadPolicy {

    public static final String PREFIX = "otter://user/";

    public enum Status {
        VALID,
        SELF,
        INVALID
    }

    public static final class ParseResult {
        @NonNull
        public final Status status;
        @Nullable
        public final String uid;

        public ParseResult(@NonNull Status status, @Nullable String uid) {
            this.status = status;
            this.uid = uid;
        }
    }

    private QrPayloadPolicy() {
    }

    @NonNull
    public static String buildPayload(@NonNull String uid) {
        return PREFIX + uid.trim();
    }

    @NonNull
    public static ParseResult parseUid(@Nullable String rawPayload, @Nullable String currentUid) {
        if (rawPayload == null) {
            return new ParseResult(Status.INVALID, null);
        }
        String trimmed = rawPayload.trim();
        if (!trimmed.startsWith(PREFIX)) {
            return new ParseResult(Status.INVALID, null);
        }
        String extracted = trimmed.substring(PREFIX.length()).trim();
        if (extracted.isEmpty() || extracted.contains("/") || extracted.contains(" ")
                || extracted.contains("\n") || extracted.contains("?")) {
            return new ParseResult(Status.INVALID, null);
        }
        if (currentUid != null && extracted.equals(currentUid.trim())) {
            return new ParseResult(Status.SELF, extracted);
        }
        return new ParseResult(Status.VALID, extracted);
    }
}
