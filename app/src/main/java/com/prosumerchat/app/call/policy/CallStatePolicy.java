package com.prosumerchat.app.call.policy;

import androidx.annotation.Nullable;

import com.prosumerchat.app.call.model.CallStatus;

/**
 * CallStatePolicy — Luật chuyển trạng thái và kiểm tra điều kiện cuộc gọi 1-1 (thuần Java).
 * Đồng bộ 1-1 với firestore.rules cho /calls/{callId}.
 */
public final class CallStatePolicy {

    public static final long RING_TIMEOUT_MS = 30_000L;
    public static final long RECONNECT_TIMEOUT_MS = 15_000L;
    public static final long INCOMING_FRESHNESS_WINDOW_MS = 35_000L;

    private CallStatePolicy() {
    }

    /**
     * Chỉ cho phép gọi 1-1 khi loại chat là DIRECT, 2 bên khác nhau và đang là bạn bè (không bị chặn).
     */
    public static boolean canInitiateCall(@Nullable String chatType,
                                          @Nullable String friendshipStatus,
                                          @Nullable String myUid,
                                          @Nullable String peerUid) {
        if (!"DIRECT".equals(chatType)) {
            return false;
        }
        if (isBlank(myUid) || isBlank(peerUid) || myUid.equals(peerUid)) {
            return false;
        }
        return "ACCEPTED".equals(friendshipStatus) || "FRIEND".equals(friendshipStatus);
    }

    /**
     * Kiểm tra chuyển trạng thái hợp lệ theo vai trò và thời gian đổ chuông.
     */
    public static boolean canTransition(@Nullable String currentStatus,
                                        @Nullable String targetStatus,
                                        @Nullable String actorUid,
                                        @Nullable String callerId,
                                        @Nullable String calleeId,
                                        long elapsedRingMs) {
        if (!CallStatus.isValid(currentStatus) || !CallStatus.isValid(targetStatus)) {
            return false;
        }
        if (CallStatus.isTerminal(currentStatus)) {
            return false;
        }
        if (isBlank(actorUid) || isBlank(callerId) || isBlank(calleeId)) {
            return false;
        }
        boolean isCaller = actorUid.equals(callerId);
        boolean isCallee = actorUid.equals(calleeId);
        if (!isCaller && !isCallee) {
            return false;
        }

        if (CallStatus.RINGING.equals(currentStatus)) {
            if (isCallee) {
                if (CallStatus.ACCEPTED.equals(targetStatus)
                        || CallStatus.DECLINED.equals(targetStatus)
                        || CallStatus.BUSY.equals(targetStatus)) {
                    return true;
                }
                // Ngoại lệ chống kẹt RINGING khi máy gọi mất mạng/chết: người nhận chỉ chuyển MISSED sau 30s
                return CallStatus.MISSED.equals(targetStatus) && elapsedRingMs >= RING_TIMEOUT_MS;
            }
            // isCaller
            return CallStatus.MISSED.equals(targetStatus)
                    || CallStatus.ENDED.equals(targetStatus)
                    || CallStatus.FAILED.equals(targetStatus);
        }

        if (CallStatus.ACCEPTED.equals(currentStatus)) {
            return CallStatus.ENDED.equals(targetStatus)
                    || CallStatus.FAILED.equals(targetStatus);
        }

        return false;
    }

    /**
     * Xử lý Glare (2 máy bấm gọi nhau cùng lúc): bên có UID lớn hơn theo thứ tự từ điển tự nhường.
     */
    public static boolean shouldYieldOnGlare(@Nullable String myUid, @Nullable String peerUid) {
        if (isBlank(myUid) || isBlank(peerUid)) {
            return false;
        }
        return myUid.compareTo(peerUid) > 0;
    }

    public static boolean isRingTimedOut(long createdAtMs, long nowMs) {
        return createdAtMs > 0L && (nowMs - createdAtMs) >= RING_TIMEOUT_MS;
    }

    public static boolean isIncomingCallFresh(long createdAtMs, long nowMs) {
        if (createdAtMs <= 0L) {
            return true;
        }
        long ageMs = nowMs - createdAtMs;
        return ageMs >= -5_000L && ageMs <= INCOMING_FRESHNESS_WINDOW_MS;
    }

    public static long computeDurationSeconds(long answeredAtMs, long endedAtMs) {
        if (answeredAtMs <= 0L || endedAtMs <= answeredAtMs) {
            return 0L;
        }
        return (endedAtMs - answeredAtMs) / 1000L;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
