package com.prosumerchat.app.call.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * CallMessageCodec — Mã hoá & giải mã nội dung tin nhắn lịch sử cuộc gọi (type = "CALL")
 * lưu vào cột {@code content} của bảng {@code messages} (không đổi schema Room v8, không dùng mimeType).
 *
 * Định dạng chuẩn: {@code CALL|<VOICE|VIDEO>|<OUTCOME_STATUS>|<durationSec>}
 * Ví dụ: {@code CALL|VOICE|ENDED|192} hoặc {@code CALL|VIDEO|MISSED|0}.
 */
public final class CallMessageCodec {

    public static final String PREFIX = "CALL|";

    private CallMessageCodec() {
    }

    public static final class DecodedCall {
        @NonNull
        public final String callType;
        @NonNull
        public final String outcomeStatus;
        public final long durationSec;
        public final boolean valid;

        public DecodedCall(@NonNull String callType,
                           @NonNull String outcomeStatus,
                           long durationSec,
                           boolean valid) {
            this.callType = callType;
            this.outcomeStatus = outcomeStatus;
            this.durationSec = Math.max(0L, durationSec);
            this.valid = valid;
        }

        public boolean isVideo() {
            return CallType.VIDEO.equals(callType);
        }

        public boolean isMissedOrDeclined() {
            return CallStatus.MISSED.equals(outcomeStatus)
                    || CallStatus.DECLINED.equals(outcomeStatus)
                    || CallStatus.BUSY.equals(outcomeStatus)
                    || CallStatus.FAILED.equals(outcomeStatus);
        }
    }

    @NonNull
    public static String encode(@Nullable String callType,
                                @Nullable String outcomeStatus,
                                long durationSec) {
        String safeType = CallType.normalize(callType);
        String safeOutcome = CallStatus.isValid(outcomeStatus) ? outcomeStatus : CallStatus.ENDED;
        boolean keepDuration = CallStatus.ENDED.equals(safeOutcome) || CallStatus.FAILED.equals(safeOutcome);
        long safeDuration = keepDuration ? Math.max(0L, durationSec) : 0L;
        return PREFIX + safeType + "|" + safeOutcome + "|" + safeDuration;
    }

    public static boolean isEncodedCallContent(@Nullable String rawContent) {
        return rawContent != null && rawContent.startsWith(PREFIX);
    }

    @NonNull
    public static DecodedCall decode(@Nullable String rawContent) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            return new DecodedCall(CallType.VOICE, CallStatus.ENDED, 0L, false);
        }
        String trimmed = rawContent.trim();
        String[] parts = trimmed.split("\\|", -1);
        int offset = 0;
        if (parts.length == 4 && "CALL".equals(parts[0])) {
            offset = 1;
        } else if (parts.length != 3) {
            return new DecodedCall(CallType.VOICE, CallStatus.ENDED, 0L, false);
        }

        String rawType = parts[offset];
        String rawOutcome = parts[offset + 1];
        String rawDur = parts[offset + 2];

        if (!CallType.isValid(rawType) || !CallStatus.isValid(rawOutcome)) {
            return new DecodedCall(CallType.VOICE, CallStatus.ENDED, 0L, false);
        }

        long durationSec = 0L;
        try {
            durationSec = Math.max(0L, Long.parseLong(rawDur));
        } catch (NumberFormatException ignored) {
            return new DecodedCall(rawType, rawOutcome, 0L, false);
        }
        return new DecodedCall(rawType, rawOutcome, durationSec, true);
    }

    @NonNull
    public static String formatDurationClock(long durationSec) {
        long safe = Math.max(0L, durationSec);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long seconds = safe % 60L;
        if (hours > 0) {
            return String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds);
    }

    @NonNull
    public static String formatDurationWords(long durationSec, boolean vietnamese) {
        long safe = Math.max(0L, durationSec);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long seconds = safe % 60L;
        if (vietnamese) {
            if (hours > 0) {
                return minutes > 0
                        ? hours + " giờ " + minutes + " phút"
                        : hours + " giờ";
            }
            if (minutes > 0) {
                return seconds > 0
                        ? minutes + " phút " + seconds + " giây"
                        : minutes + " phút";
            }
            return seconds + " giây";
        }
        if (hours > 0) {
            return minutes > 0
                    ? hours + "h " + minutes + "m"
                    : hours + "h";
        }
        if (minutes > 0) {
            return seconds > 0
                    ? minutes + "m " + seconds + "s"
                    : minutes + "m";
        }
        return seconds + "s";
    }

    @NonNull
    public static String formatSummary(@Nullable String rawContent,
                                       boolean isOutgoing,
                                       boolean vietnamese) {
        DecodedCall decoded = decode(rawContent);
        boolean isVideo = decoded.isVideo();
        String outcome = decoded.outcomeStatus;

        if (CallStatus.MISSED.equals(outcome)) {
            if (vietnamese) {
                return isOutgoing
                        ? (isVideo ? "Cuộc gọi video không trả lời" : "Cuộc gọi không trả lời")
                        : (isVideo ? "Cuộc gọi video nhỡ" : "Cuộc gọi nhỡ");
            }
            return isOutgoing
                    ? (isVideo ? "Unanswered video call" : "Unanswered call")
                    : (isVideo ? "Missed video call" : "Missed call");
        }
        if (CallStatus.DECLINED.equals(outcome)) {
            return vietnamese ? "Cuộc gọi bị từ chối" : "Call declined";
        }
        if (CallStatus.BUSY.equals(outcome)) {
            return vietnamese ? "Người nhận đang bận" : "Recipient busy";
        }
        if (CallStatus.FAILED.equals(outcome)) {
            if (decoded.durationSec > 0L) {
                String base = vietnamese
                        ? (isVideo ? "Cuộc gọi video" : "Cuộc gọi thoại")
                        : (isVideo ? "Video call" : "Voice call");
                String lost = vietnamese ? "Mất kết nối" : "Connection lost";
                return base + " · " + formatDurationClock(decoded.durationSec) + " · " + lost;
            }
            return vietnamese ? "Cuộc gọi thất bại" : "Call failed";
        }

        if (decoded.durationSec > 0L) {
            String base = vietnamese
                    ? (isVideo ? "Cuộc gọi video" : "Cuộc gọi thoại")
                    : (isVideo ? "Video call" : "Voice call");
            return base + " · " + formatDurationClock(decoded.durationSec);
        }
        if (vietnamese) {
            return isVideo ? "Cuộc gọi video đã kết thúc" : "Cuộc gọi thoại đã kết thúc";
        }
        return isVideo ? "Video call ended" : "Voice call ended";
    }
}
