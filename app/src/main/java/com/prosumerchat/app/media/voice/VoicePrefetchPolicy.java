package com.prosumerchat.app.media.voice;

import androidx.annotation.Nullable;

/** Quyết định tin thoại nào được tải sẵn về máy khi bong bóng hiện lên. */
public final class VoicePrefetchPolicy {
    /** Khoảng 10 phút thoại ở 64 kbps; tệp lớn hơn chỉ tải khi người dùng bấm phát. */
    public static final long MAX_PREFETCH_BYTES = 5L * 1024L * 1024L;
    /** Tải lỗi (mất mạng) thì chờ rồi mới thử lại, tránh thử liên tục khi cuộn danh sách. */
    public static final long RETRY_DELAY_MS = 15_000L;

    private VoicePrefetchPolicy() {
    }

    public static boolean shouldPrefetch(@Nullable String type,
                                         boolean recalled,
                                         @Nullable String mediaUrl,
                                         long fileSize) {
        return "VOICE".equals(type)
                && !recalled
                && mediaUrl != null
                && mediaUrl.startsWith("https://")
                && fileSize <= MAX_PREFETCH_BYTES;
    }

    /** @param lastFailureAt mốc lỗi gần nhất; null = chưa từng lỗi */
    public static boolean canRetry(@Nullable Long lastFailureAt, long now) {
        return lastFailureAt == null || now - lastFailureAt >= RETRY_DELAY_MS;
    }
}
