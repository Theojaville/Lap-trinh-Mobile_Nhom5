package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PresenceTypingPolicy — Lớp thuần Java tập trung hằng số đường dẫn RTDB,
 * quy tắc throttle 2s cho Typing Indicator, lọc trạng thái quá hạn và ánh xạ payload RTDB.
 *
 * Không phụ thuộc Android/Firebase runtime để có thể chạy JVM Unit Test trực tiếp.
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public final class PresenceTypingPolicy {

    // ── Đường dẫn Firebase Realtime Database ────────────────────────────
    public static final String PATH_INFO_CONNECTED = ".info/connected";
    public static final String PATH_PRESENCE = "presence";
    public static final String PATH_TYPING = "typing";

    // ── Trường trong /presence/{uid} ────────────────────────────────────
    public static final String FIELD_ONLINE = "online";
    public static final String FIELD_STATE = "state";
    public static final String FIELD_LAST_SEEN = "lastSeen";
    public static final String STATE_ONLINE = "online";
    public static final String STATE_OFFLINE = "offline";

    // ── Trường trong /typing/{chatId}/{uid} ─────────────────────────────
    public static final String FIELD_IS_TYPING = "isTyping";
    public static final String FIELD_UPDATED_AT = "updatedAt";

    // ── Tham số thời gian Typing Indicator ──────────────────────────────
    /** Giới hạn tần suất ghi trạng thái đang gõ lên RTDB: tối đa 1 lần mỗi 2 giây. */
    public static final long TYPING_THROTTLE_MS = 2_000L;

    /** Tự động xóa trạng thái đang gõ nếu người dùng dừng gõ quá 4.5 giây. */
    public static final long TYPING_AUTO_CLEAR_MS = 4_500L;

    /** Bỏ qua node typing quá cũ (> 10 giây) phòng trường hợp client mất kết nối đột ngột. */
    public static final long TYPING_STALE_WINDOW_MS = 10_000L;
    public static final long SELF_HEAL_THROTTLE_MS = 5_000L;
    private static final long[] PRESENCE_RETRY_DELAYS_MS = new long[]{2_000L, 5_000L, 15_000L};

    private PresenceTypingPolicy() {
        // Utility class
    }

    public static long getPresenceRetryDelayMs(int retryAttempt) {
        if (retryAttempt < 0 || retryAttempt >= PRESENCE_RETRY_DELAYS_MS.length) {
            return -1L;
        }
        return PRESENCE_RETRY_DELAYS_MS[retryAttempt];
    }

    public static boolean shouldSelfHealOnline(boolean appInForeground,
                                               boolean remoteOnline,
                                               long lastSelfHealMs,
                                               long nowMs) {
        if (!appInForeground || remoteOnline) {
            return false;
        }
        return lastSelfHealMs <= 0L || (nowMs - lastSelfHealMs) >= SELF_HEAL_THROTTLE_MS;
    }

    /**
     * Quyết định có nên ghi sự kiện đang gõ lên RTDB hay không theo quy tắc throttle 2s:
     * - Lần gõ đầu tiên (!isCurrentlyActive) -> ghi ngay lập tức.
     * - Khi đang gõ liên tục -> chỉ ghi lại khi đã trôi qua ít nhất {@link #TYPING_THROTTLE_MS}.
     */
    public static boolean shouldEmitTyping(long nowMs, long lastEmitMs, boolean isCurrentlyActive) {
        if (!isCurrentlyActive) {
            return true;
        }
        return (nowMs - lastEmitMs) >= TYPING_THROTTLE_MS;
    }

    /**
     * Kiểm tra một bản ghi trong /typing/{chatId}/{uid} còn hiệu lực hay đã quá hạn.
     */
    public static boolean isTypingEntryActive(boolean isTypingFlag, long updatedAtMs, long nowMs) {
        if (!isTypingFlag) {
            return false;
        }
        if (updatedAtMs <= 0L) {
            return true;
        }
        long age = nowMs - updatedAtMs;
        return age <= TYPING_STALE_WINDOW_MS;
    }

    @NonNull
    public static Map<String, Object> buildOnlinePayload(@NonNull Object serverTimestamp) {
        Map<String, Object> map = new HashMap<>();
        map.put(FIELD_ONLINE, true);
        map.put(FIELD_STATE, STATE_ONLINE);
        map.put(FIELD_LAST_SEEN, serverTimestamp);
        return map;
    }

    @NonNull
    public static Map<String, Object> buildOfflinePayload(@NonNull Object serverTimestamp) {
        Map<String, Object> map = new HashMap<>();
        map.put(FIELD_ONLINE, false);
        map.put(FIELD_STATE, STATE_OFFLINE);
        map.put(FIELD_LAST_SEEN, serverTimestamp);
        return map;
    }

    @NonNull
    public static Map<String, Object> buildTypingPayload(@NonNull Object serverTimestamp) {
        Map<String, Object> map = new HashMap<>();
        map.put(FIELD_IS_TYPING, true);
        map.put(FIELD_UPDATED_AT, serverTimestamp);
        return map;
    }

    /**
     * Chuyển dữ liệu thô đọc từ /presence/{uid} thành {@link PresenceModel}.
     */
    @NonNull
    public static PresenceModel parsePresence(@NonNull String uid, @Nullable Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            return PresenceModel.offline(uid);
        }

        boolean online = false;
        Object onlineObj = raw.get(FIELD_ONLINE);
        if (onlineObj instanceof Boolean) {
            online = (Boolean) onlineObj;
        } else {
            Object stateObj = raw.get(FIELD_STATE);
            if (stateObj instanceof String) {
                online = STATE_ONLINE.equals(stateObj);
            }
        }

        long lastSeen = asLong(raw.get(FIELD_LAST_SEEN));
        return new PresenceModel(uid, online, lastSeen);
    }

    /**
     * Lọc danh sách UID đang gõ hợp lệ từ map /typing/{chatId}, loại trừ chính excludeUid
     * và các bản ghi quá hạn (> TYPING_STALE_WINDOW_MS).
     */
    @NonNull
    @SuppressWarnings("unchecked")
    public static List<String> filterActiveTypingUsers(
            @Nullable Map<String, Object> chatTypingMap,
            @Nullable String excludeUid,
            long nowMs
    ) {
        if (chatTypingMap == null || chatTypingMap.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> activeUids = new ArrayList<>();
        for (Map.Entry<String, Object> entry : chatTypingMap.entrySet()) {
            String uid = entry.getKey();
            if (uid == null || uid.isEmpty() || uid.equals(excludeUid)) {
                continue;
            }
            Object value = entry.getValue();
            if (value instanceof Boolean) {
                if ((Boolean) value) {
                    activeUids.add(uid);
                }
            } else if (value instanceof Map<?, ?>) {
                Map<String, Object> map = (Map<String, Object>) value;
                boolean flag = Boolean.TRUE.equals(map.get(FIELD_IS_TYPING));
                long updatedAt = asLong(map.get(FIELD_UPDATED_AT));
                if (isTypingEntryActive(flag, updatedAt, nowMs)) {
                    activeUids.add(uid);
                }
            }
        }

        Collections.sort(activeUids);
        return activeUids;
    }

    private static long asLong(@Nullable Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return 0L;
    }
}
