package com.prosumerchat.app.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Unit test cho BiometricTimeoutPolicy (Thẻ 3):
 * - Chuẩn hoá 4 mốc timeout (0s / 60s / 300s / 900s)
 * - Hết hạn khi quay lại từ nền & chống lùi đồng hồ hệ thống
 * - Yêu cầu xác thực chat mật dựa theo cache RAM và khả năng thiết bị
 */
public class BiometricTimeoutPolicyTest {

    @Test
    public void normalizeTimeoutSeconds_acceptsAllowedValuesAndDefaultsOtherwise() {
        assertEquals(0, BiometricTimeoutPolicy.normalizeTimeoutSeconds(0));
        assertEquals(60, BiometricTimeoutPolicy.normalizeTimeoutSeconds(60));
        assertEquals(300, BiometricTimeoutPolicy.normalizeTimeoutSeconds(300));
        assertEquals(900, BiometricTimeoutPolicy.normalizeTimeoutSeconds(900));
        assertEquals(60, BiometricTimeoutPolicy.normalizeTimeoutSeconds(42));
        assertEquals(60, BiometricTimeoutPolicy.normalizeTimeoutSeconds(-1));
    }

    @Test
    public void hasTimeoutExpired_handlesImmediateTimedAndClockRollback() {
        assertFalse(BiometricTimeoutPolicy.hasTimeoutExpired(0L, 100_000L, 0));
        assertTrue(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 100_000L, 0));

        assertFalse(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 159_999L, 60));
        assertTrue(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 160_000L, 60));

        assertFalse(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 399_999L, 300));
        assertTrue(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 400_000L, 300));

        assertFalse(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 999_999L, 900));
        assertTrue(BiometricTimeoutPolicy.hasTimeoutExpired(100_000L, 1_000_000L, 900));

        // Chống lùi đồng hồ hệ thống
        assertTrue(BiometricTimeoutPolicy.hasTimeoutExpired(500_000L, 400_000L, 900));
    }

    @Test
    public void shouldLockApp_respectsEnabledAndAlreadyLockedFlags() {
        assertFalse(BiometricTimeoutPolicy.shouldLockApp(false, true, 100_000L, 200_000L, 0));
        assertTrue(BiometricTimeoutPolicy.shouldLockApp(true, true, 0L, 100_000L, 900));
        assertFalse(BiometricTimeoutPolicy.shouldLockApp(true, false, 100_000L, 120_000L, 60));
        assertTrue(BiometricTimeoutPolicy.shouldLockApp(true, false, 100_000L, 160_000L, 60));
    }

    @Test
    public void shouldRequireSecureChatAuth_checksSecureFlagCacheAndDeviceCapability() {
        Set<String> unlocked = new HashSet<>(Collections.singletonList("chat_unlocked"));

        assertFalse(BiometricTimeoutPolicy.shouldRequireSecureChatAuth(false, "chat_1", unlocked, true));
        assertFalse(BiometricTimeoutPolicy.shouldRequireSecureChatAuth(true, "chat_1", unlocked, false));
        assertFalse(BiometricTimeoutPolicy.shouldRequireSecureChatAuth(true, "", unlocked, true));
        assertFalse(BiometricTimeoutPolicy.shouldRequireSecureChatAuth(true, "chat_unlocked", unlocked, true));
        assertTrue(BiometricTimeoutPolicy.shouldRequireSecureChatAuth(true, "chat_locked", unlocked, true));
    }
}
