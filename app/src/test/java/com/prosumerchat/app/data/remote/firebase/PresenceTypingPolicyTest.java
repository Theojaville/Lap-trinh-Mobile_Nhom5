package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Unit test cho PresenceTypingPolicy:
 * - Quy tắc throttle 2s cho Typing Indicator (/typing/{chatId}/{uid})
 * - Lọc bản ghi quá hạn & loại trừ chính người dùng hiện tại
 * - Ánh xạ payload Online/Offline (/presence/{uid}) sang PresenceModel
 */
public class PresenceTypingPolicyTest {

    @Test
    public void shouldEmitTyping_emitsImmediatelyWhenInactiveThenThrottlesTwoSeconds() {
        long t0 = 10_000L;

        // Lần gõ đầu tiên (chưa active) -> phát ngay lập tức
        assertTrue(PresenceTypingPolicy.shouldEmitTyping(t0, 0L, false));

        // Trong vòng < 2000ms khi đang active -> bị chặn bởi throttle 2s
        assertFalse(PresenceTypingPolicy.shouldEmitTyping(t0 + 500L, t0, true));
        assertFalse(PresenceTypingPolicy.shouldEmitTyping(t0 + 1_999L, t0, true));

        // Đủ >= 2000ms -> cho phép phát lại
        assertTrue(PresenceTypingPolicy.shouldEmitTyping(t0 + 2_000L, t0, true));
        assertTrue(PresenceTypingPolicy.shouldEmitTyping(t0 + 2_500L, t0, true));
    }

    @Test
    public void parsePresence_handlesOnlineOfflineAndMissingData() {
        Map<String, Object> onlineMap = PresenceTypingPolicy.buildOnlinePayload(1700000100000L);
        PresenceModel online = PresenceTypingPolicy.parsePresence("u1", onlineMap);
        assertEquals("u1", online.getUid());
        assertTrue(online.isOnline());
        assertEquals(1700000100000L, online.getLastSeen());

        Map<String, Object> offlineMap = PresenceTypingPolicy.buildOfflinePayload(1700000200000L);
        PresenceModel offline = PresenceTypingPolicy.parsePresence("u1", offlineMap);
        assertFalse(offline.isOnline());
        assertEquals(1700000200000L, offline.getLastSeen());

        PresenceModel missing = PresenceTypingPolicy.parsePresence("u2", null);
        assertFalse(missing.isOnline());
        assertEquals(0L, missing.getLastSeen());
    }

    @Test
    public void filterActiveTypingUsers_excludesSelfFalseAndStaleEntries() {
        long now = 50_000L;

        Map<String, Object> chatTyping = new HashMap<>();
        // Chính mình -> phải loại trừ
        chatTyping.put("me", PresenceTypingPolicy.buildTypingPayload(now - 500L));
        // User hợp lệ đang gõ cách đây 1s
        chatTyping.put("u_bob", PresenceTypingPolicy.buildTypingPayload(now - 1_000L));
        // User hợp lệ dạng boolean true
        chatTyping.put("u_alice", Boolean.TRUE);
        // User đã dừng (false)
        chatTyping.put("u_stopped", Boolean.FALSE);
        // User quá hạn (> 10s) do rớt mạng đột ngột
        chatTyping.put("u_stale", PresenceTypingPolicy.buildTypingPayload(
                now - PresenceTypingPolicy.TYPING_STALE_WINDOW_MS - 1L));

        List<String> active = PresenceTypingPolicy.filterActiveTypingUsers(chatTyping, "me", now);

        assertEquals(2, active.size());
        assertEquals("u_alice", active.get(0));
        assertEquals("u_bob", active.get(1));

        assertTrue(PresenceTypingPolicy.filterActiveTypingUsers(Collections.emptyMap(), "me", now).isEmpty());
    }

    @Test
    public void isTypingEntryActive_respectsStaleWindow() {
        long now = 100_000L;
        assertFalse(PresenceTypingPolicy.isTypingEntryActive(false, now - 100L, now));
        assertTrue(PresenceTypingPolicy.isTypingEntryActive(true, now - 9_999L, now));
        assertTrue(PresenceTypingPolicy.isTypingEntryActive(true, now - 10_000L, now));
        assertFalse(PresenceTypingPolicy.isTypingEntryActive(true, now - 10_001L, now));
    }

    @Test
    public void getPresenceRetryDelayMs_returnsBackoffSequenceAndStopsAfterLimit() {
        assertEquals(2_000L, PresenceTypingPolicy.getPresenceRetryDelayMs(0));
        assertEquals(5_000L, PresenceTypingPolicy.getPresenceRetryDelayMs(1));
        assertEquals(15_000L, PresenceTypingPolicy.getPresenceRetryDelayMs(2));
        assertEquals(-1L, PresenceTypingPolicy.getPresenceRetryDelayMs(3));
        assertEquals(-1L, PresenceTypingPolicy.getPresenceRetryDelayMs(-1));
    }

    @Test
    public void shouldSelfHealOnline_respectsForegroundAndThrottle() {
        long now = 50_000L;
        assertFalse(PresenceTypingPolicy.shouldSelfHealOnline(false, true, 0L, now));
        assertFalse(PresenceTypingPolicy.shouldSelfHealOnline(true, true, 0L, now));
        assertFalse(PresenceTypingPolicy.shouldSelfHealOnline(true, false, now - 4_999L, now));
        assertTrue(PresenceTypingPolicy.shouldSelfHealOnline(true, false, now - 5_000L, now));
        assertTrue(PresenceTypingPolicy.shouldSelfHealOnline(true, false, 0L, now));
    }
}
