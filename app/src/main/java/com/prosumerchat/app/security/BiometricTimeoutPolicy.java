package com.prosumerchat.app.security;

import androidx.annotation.Nullable;

import java.util.Set;

/**
 * BiometricTimeoutPolicy — Quy tắc thuần Java cho khoá ứng dụng & chat bảo mật (Thẻ 3).
 *
 * Hỗ trợ 4 mốc timeout chuẩn: 0s (Ngay lập tức), 60s (1 phút), 300s (5 phút), 900s (15 phút).
 * Không phụ thuộc Android SDK để chạy JUnit 4 trực tiếp trên JVM.
 */
public final class BiometricTimeoutPolicy {

    public static final int TIMEOUT_IMMEDIATE = 0;
    public static final int TIMEOUT_1_MIN = 60;
    public static final int TIMEOUT_5_MIN = 300;
    public static final int TIMEOUT_15_MIN = 900;
    public static final int DEFAULT_TIMEOUT_SECONDS = TIMEOUT_1_MIN;

    private BiometricTimeoutPolicy() {
    }

    public static int normalizeTimeoutSeconds(int rawSeconds) {
        if (rawSeconds == TIMEOUT_IMMEDIATE
                || rawSeconds == TIMEOUT_1_MIN
                || rawSeconds == TIMEOUT_5_MIN
                || rawSeconds == TIMEOUT_15_MIN) {
            return rawSeconds;
        }
        return DEFAULT_TIMEOUT_SECONDS;
    }

    public static boolean hasTimeoutExpired(long lastBackgroundAtMs, long nowMs, int timeoutSeconds) {
        if (lastBackgroundAtMs <= 0L) {
            return false;
        }
        if (nowMs < lastBackgroundAtMs) {
            // Chống lùi đồng hồ hệ thống để lách khoá
            return true;
        }
        int normalized = normalizeTimeoutSeconds(timeoutSeconds);
        long elapsedMs = nowMs - lastBackgroundAtMs;
        return elapsedMs >= normalized * 1000L;
    }

    public static boolean shouldLockApp(
            boolean biometricEnabled,
            boolean alreadyLocked,
            long lastBackgroundAtMs,
            long nowMs,
            int timeoutSeconds
    ) {
        if (!biometricEnabled) {
            return false;
        }
        if (alreadyLocked) {
            return true;
        }
        return hasTimeoutExpired(lastBackgroundAtMs, nowMs, timeoutSeconds);
    }

    public static boolean shouldRequireSecureChatAuth(
            boolean isChatSecure,
            @Nullable String chatId,
            @Nullable Set<String> unlockedChatIds,
            boolean deviceCanAuthenticate
    ) {
        if (!isChatSecure || !deviceCanAuthenticate || chatId == null || chatId.trim().isEmpty()) {
            return false;
        }
        return unlockedChatIds == null || !unlockedChatIds.contains(chatId);
    }
}
