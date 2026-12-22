package com.prosumerchat.app.call.policy;

import androidx.annotation.Nullable;

import com.prosumerchat.app.call.model.CallStatus;

/**
 * CallStatePolicy — Luật chuyển trạng thái và kiểm tra điều kiện cuộc gọi 1-1 (thuần Java).
 * Đồng bộ 1-1 với firestore.rules cho /calls/{callId}.
 */
public final class CallStatePolicy {

    public static final long RING_TIMEOUT_MS = 30_000L;
    public static final long RECONNECT_TIMEOUT_MS = 20_000L;
    public static final long INCOMING_FRESHNESS_WINDOW_MS = 35_000L;
    public static final long ANSWER_CONNECT_TIMEOUT_MS = 20_000L;
    public static final long HEARTBEAT_INTERVAL_MS = 1_000L;
    public static final long HEARTBEAT_TIMEOUT_MS = 3_000L;
    public static final long RECONNECT_BEEP_INTERVAL_MS = 2_000L;
    public static final int MAX_TOKEN_ATTEMPTS = 3;

    public enum BusyAction {
        PROCEED,
        IGNORE_SAME_CALL,
        REJECT_OTHER_CALL
    }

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

    public static long estimateServerNowMs(long localNowMs, long serverTimeOffsetMs) {
        return localNowMs + serverTimeOffsetMs;
    }

    public static boolean isIncomingCallFresh(long createdAtMs, long serverNowMs) {
        if (createdAtMs <= 0L) {
            return true;
        }
        long ageMs = serverNowMs - createdAtMs;
        // Không loại cuộc gọi chỉ vì đồng hồ máy nhận lệch chậm (ageMs < 0)
        return ageMs <= INCOMING_FRESHNESS_WINDOW_MS;
    }

    public static long computeDurationSeconds(long answeredAtMs, long endedAtMs) {
        if (answeredAtMs <= 0L || endedAtMs <= answeredAtMs) {
            return 0L;
        }
        return (endedAtMs - answeredAtMs) / 1000L;
    }

    public static BusyAction resolveStartAction(@Nullable String activeCallId, @Nullable String incomingCallId) {
        if (isBlank(activeCallId)) {
            return BusyAction.PROCEED;
        }
        if (activeCallId.equals(incomingCallId)) {
            return BusyAction.IGNORE_SAME_CALL;
        }
        return BusyAction.REJECT_OTHER_CALL;
    }

    public static boolean shouldRetryTokenHttp(int httpCode, int attemptIndex) {
        if (attemptIndex >= MAX_TOKEN_ATTEMPTS - 1) {
            return false;
        }
        return httpCode == 408 || httpCode == 429 || (httpCode >= 500 && httpCode < 600);
    }

    public static boolean shouldRefreshFirebaseTokenOnHttp(int httpCode, boolean alreadyRefreshed) {
        return httpCode == 401 && !alreadyRefreshed;
    }

    public static long tokenRetryDelayMs(int attemptIndex) {
        return attemptIndex == 0 ? 500L : 1_500L;
    }

    public static boolean isHeartbeatTimedOut(boolean hasReceivedHeartbeat,
                                              boolean localNetworkDown,
                                              long lastHeartbeatRxMs,
                                              long nowMs) {
        if (!hasReceivedHeartbeat || localNetworkDown || lastHeartbeatRxMs <= 0L) {
            return false;
        }
        return (nowMs - lastHeartbeatRxMs) > HEARTBEAT_TIMEOUT_MS;
    }

    public static boolean isAnyDisconnectFlagActive(boolean localDisconnected, boolean remoteDisconnected) {
        return localDisconnected || remoteDisconnected;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
