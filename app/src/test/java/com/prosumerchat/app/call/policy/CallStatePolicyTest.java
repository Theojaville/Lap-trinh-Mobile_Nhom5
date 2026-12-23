package com.prosumerchat.app.call.policy;

import com.prosumerchat.app.call.model.CallStatus;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CallStatePolicyTest {

    private static final String CALLER = "uid_a";
    private static final String CALLEE = "uid_b";

    @Test
    public void canInitiateCall_onlyDirectAndAcceptedFriends() {
        assertTrue(CallStatePolicy.canInitiateCall("DIRECT", "ACCEPTED", CALLER, CALLEE));
        assertTrue(CallStatePolicy.canInitiateCall("DIRECT", "FRIEND", CALLER, CALLEE));

        assertFalse(CallStatePolicy.canInitiateCall("GROUP", "ACCEPTED", CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("SAVED", "ACCEPTED", CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("DIRECT", "BLOCKED", CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("DIRECT", "BLOCKED_BY_OTHER", CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("DIRECT", "PENDING", CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("DIRECT", null, CALLER, CALLEE));
        assertFalse(CallStatePolicy.canInitiateCall("DIRECT", "ACCEPTED", CALLER, CALLER));
    }

    @Test
    public void canTransition_ringing_respectsRolesAndTimeout() {
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.ACCEPTED, CALLEE, CALLER, CALLEE, 2_000L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.DECLINED, CALLEE, CALLER, CALLEE, 2_000L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.BUSY, CALLEE, CALLER, CALLEE, 1_000L));

        // Caller không được tự ACCEPT hoặc DECLINE
        assertFalse(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.ACCEPTED, CALLER, CALLER, CALLEE, 2_000L));
        assertFalse(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.DECLINED, CALLER, CALLER, CALLEE, 2_000L));

        // Caller huỷ hoặc hết giờ
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.ENDED, CALLER, CALLER, CALLEE, 5_000L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.MISSED, CALLER, CALLER, CALLEE, 30_000L));

        // Callee chỉ được chuyển MISSED khi >= 30s
        assertFalse(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.MISSED, CALLEE, CALLER, CALLEE, 29_999L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.MISSED, CALLEE, CALLER, CALLEE, 30_000L));

        // Người lạ bị từ chối
        assertFalse(CallStatePolicy.canTransition(CallStatus.RINGING, CallStatus.ENDED, "uid_intruder", CALLER, CALLEE, 1_000L));
    }

    @Test
    public void canTransition_terminalStatesCannotChange() {
        String[] terminals = {
                CallStatus.DECLINED,
                CallStatus.MISSED,
                CallStatus.BUSY,
                CallStatus.ENDED,
                CallStatus.FAILED
        };
        for (String terminal : terminals) {
            assertFalse(CallStatePolicy.canTransition(terminal, CallStatus.ENDED, CALLER, CALLER, CALLEE, 40_000L));
            assertFalse(CallStatePolicy.canTransition(terminal, CallStatus.ACCEPTED, CALLEE, CALLER, CALLEE, 40_000L));
        }
    }

    @Test
    public void canTransition_accepted_bothCanEndOrFail() {
        assertTrue(CallStatePolicy.canTransition(CallStatus.ACCEPTED, CallStatus.ENDED, CALLER, CALLER, CALLEE, 0L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.ACCEPTED, CallStatus.ENDED, CALLEE, CALLER, CALLEE, 0L));
        assertTrue(CallStatePolicy.canTransition(CallStatus.ACCEPTED, CallStatus.FAILED, CALLER, CALLER, CALLEE, 0L));
        assertFalse(CallStatePolicy.canTransition(CallStatus.ACCEPTED, CallStatus.RINGING, CALLER, CALLER, CALLEE, 0L));
    }

    @Test
    public void glare_largerUidYields() {
        assertFalse(CallStatePolicy.shouldYieldOnGlare("aaa", "bbb"));
        assertTrue(CallStatePolicy.shouldYieldOnGlare("bbb", "aaa"));
        assertFalse(CallStatePolicy.shouldYieldOnGlare("aaa", "aaa"));
    }

    @Test
    public void timingAndDurationHelpers() {
        assertEquals(20_000L, CallStatePolicy.RECONNECT_TIMEOUT_MS);
        assertFalse(CallStatePolicy.isRingTimedOut(1_000L, 30_999L));
        assertTrue(CallStatePolicy.isRingTimedOut(1_000L, 31_000L));
        assertTrue(CallStatePolicy.isIncomingCallFresh(10_000L, 45_000L));
        // Máy nhận đồng hồ chậm hơn server vẫn phải đổ chuông
        assertTrue(CallStatePolicy.isIncomingCallFresh(100_000L, 40_000L));
        assertFalse(CallStatePolicy.isIncomingCallFresh(10_000L, 45_001L));
        assertEquals(105_000L, CallStatePolicy.estimateServerNowMs(100_000L, 5_000L));
        assertEquals(0L, CallStatePolicy.computeDurationSeconds(0L, 10_000L));
        assertEquals(192L, CallStatePolicy.computeDurationSeconds(10_000L, 202_500L));
    }

    @Test
    public void callFixPlan_duplicateGuardTokenRetryAndHeartbeatRules() {
        assertEquals(CallStatePolicy.BusyAction.PROCEED, CallStatePolicy.resolveStartAction(null, "c1"));
        assertEquals(CallStatePolicy.BusyAction.IGNORE_SAME_CALL, CallStatePolicy.resolveStartAction("c1", "c1"));
        assertEquals(CallStatePolicy.BusyAction.REJECT_OTHER_CALL, CallStatePolicy.resolveStartAction("c1", "c2"));

        assertTrue(CallStatePolicy.shouldRetryTokenHttp(500, 0));
        assertTrue(CallStatePolicy.shouldRetryTokenHttp(429, 1));
        assertFalse(CallStatePolicy.shouldRetryTokenHttp(500, 2));
        assertFalse(CallStatePolicy.shouldRetryTokenHttp(403, 0));
        assertFalse(CallStatePolicy.shouldRetryTokenHttp(404, 0));
        assertTrue(CallStatePolicy.shouldRefreshFirebaseTokenOnHttp(401, false));
        assertFalse(CallStatePolicy.shouldRefreshFirebaseTokenOnHttp(401, true));

        // Heartbeat 2.9s vs 3.1s & 2 cờ mất mạng
        assertFalse(CallStatePolicy.isHeartbeatTimedOut(false, false, 1_000L, 10_000L));
        assertFalse(CallStatePolicy.isHeartbeatTimedOut(true, true, 1_000L, 10_000L));
        assertFalse(CallStatePolicy.isHeartbeatTimedOut(true, false, 1_000L, 3_900L));
        assertTrue(CallStatePolicy.isHeartbeatTimedOut(true, false, 1_000L, 4_100L));

        assertFalse(CallStatePolicy.isAnyDisconnectFlagActive(false, false));
        assertTrue(CallStatePolicy.isAnyDisconnectFlagActive(true, false));
        assertTrue(CallStatePolicy.isAnyDisconnectFlagActive(false, true));
    }

    @Test
    public void decideMultiDeviceBusyAction_handlesOneManyAndUnknownSessions() {
        assertEquals(CallStatePolicy.MultiDeviceBusyAction.REPORT_BUSY,
                CallStatePolicy.decideMultiDeviceBusyAction(1));
        assertEquals(CallStatePolicy.MultiDeviceBusyAction.IGNORE_FOR_OTHER_DEVICE,
                CallStatePolicy.decideMultiDeviceBusyAction(2));
        assertEquals(CallStatePolicy.MultiDeviceBusyAction.IGNORE_FOR_OTHER_DEVICE,
                CallStatePolicy.decideMultiDeviceBusyAction(5));
        assertEquals(CallStatePolicy.MultiDeviceBusyAction.UNKNOWN_WAIT_TIMEOUT,
                CallStatePolicy.decideMultiDeviceBusyAction(0));
        assertEquals(CallStatePolicy.MultiDeviceBusyAction.UNKNOWN_WAIT_TIMEOUT,
                CallStatePolicy.decideMultiDeviceBusyAction(-1));
    }
}
