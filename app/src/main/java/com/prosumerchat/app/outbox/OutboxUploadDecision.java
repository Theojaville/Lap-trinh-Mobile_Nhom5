package com.prosumerchat.app.outbox;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pure Java state machine quyết định hành động của Outbox 2 giai đoạn (FR-03.03):
 * - Nếu đã có mediaId && mediaUrl -> BỎ QUA Cloudinary UPLOAD (chống re-upload), thực hiện SEND.
 * - Nếu kind == UPLOAD && thiếu mediaId/mediaUrl -> thực hiện UPLOAD lên Cloudinary trước.
 * - Hỗ trợ Exponential Backoff tối đa 5 lần retry.
 */
public final class OutboxUploadDecision {
    public static final int MAX_RETRIES = 5;

    public enum Action {
        SKIP_TO_SEND,
        PERFORM_UPLOAD_THEN_SEND,
        PERFORM_SEND_ONLY,
        MARK_PERMANENT_FAILURE
    }

    private OutboxUploadDecision() {
    }

    @NonNull
    public static Action decideNextAction(@NonNull String kind,
                                          @Nullable String mediaId,
                                          @Nullable String mediaUrl,
                                          int retryCount,
                                          boolean isMediaMessage) {
        if (retryCount >= MAX_RETRIES) {
            return Action.MARK_PERMANENT_FAILURE;
        }
        boolean hasUploadedMedia = mediaId != null && !mediaId.trim().isEmpty()
                && mediaUrl != null && !mediaUrl.trim().isEmpty();

        if (!isMediaMessage) {
            return Action.PERFORM_SEND_ONLY;
        }
        if (hasUploadedMedia || "SEND".equals(kind) || "SEND_TEXT".equals(kind)) {
            return Action.SKIP_TO_SEND;
        }
        return Action.PERFORM_UPLOAD_THEN_SEND;
    }

    /**
     * Tính độ trễ Exponential Backoff (2s, 4s, 8s, 16s, 32s).
     */
    public static long computeBackoffDelayMs(int retryAttempt) {
        int clamped = Math.max(0, Math.min(retryAttempt, MAX_RETRIES));
        return (1L << clamped) * 2000L;
    }
}
