package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BlockPolicyTest {

    @Test
    public void resolveUnblockAction_restoresAcceptedOnlyWhenPreviouslyFriends() {
        assertEquals(BlockPolicy.UnblockAction.RESTORE_ACCEPTED,
                BlockPolicy.resolveUnblockAction(BlockPolicy.STATUS_ACCEPTED));
        assertEquals(BlockPolicy.UnblockAction.RESTORE_ACCEPTED,
                BlockPolicy.resolveUnblockAction(BlockPolicy.STATUS_FRIEND));
        assertEquals(BlockPolicy.UnblockAction.DELETE_RELATIONSHIP,
                BlockPolicy.resolveUnblockAction(BlockPolicy.STATUS_PENDING));
        assertEquals(BlockPolicy.UnblockAction.DELETE_RELATIONSHIP,
                BlockPolicy.resolveUnblockAction(null));
    }

    @Test
    public void resolveDirectChatUiState_handlesNormalNotFriendsAndBlockedSides() {
        assertEquals(BlockPolicy.ChatBlockUiState.NORMAL,
                BlockPolicy.resolveDirectChatUiState(BlockPolicy.STATUS_ACCEPTED));
        assertEquals(BlockPolicy.ChatBlockUiState.NORMAL,
                BlockPolicy.resolveDirectChatUiState(BlockPolicy.STATUS_FRIEND));
        assertEquals(BlockPolicy.ChatBlockUiState.BLOCKED_BY_ME,
                BlockPolicy.resolveDirectChatUiState(BlockPolicy.STATUS_BLOCKED));
        assertEquals(BlockPolicy.ChatBlockUiState.BLOCKED_BY_OTHER,
                BlockPolicy.resolveDirectChatUiState(BlockPolicy.STATUS_BLOCKED_BY_OTHER));
        assertEquals(BlockPolicy.ChatBlockUiState.NOT_FRIENDS,
                BlockPolicy.resolveDirectChatUiState(null));
        assertEquals(BlockPolicy.ChatBlockUiState.NOT_FRIENDS,
                BlockPolicy.resolveDirectChatUiState(BlockPolicy.STATUS_PENDING_SENT));
    }

    @Test
    public void canUpgradeMessageStatus_preventsDowngradeFromSeen() {
        assertTrue(BlockPolicy.canUpgradeMessageStatus("SENT", "DELIVERED"));
        assertTrue(BlockPolicy.canUpgradeMessageStatus("SENT", "SEEN"));
        assertTrue(BlockPolicy.canUpgradeMessageStatus("DELIVERED", "SEEN"));

        assertFalse(BlockPolicy.canUpgradeMessageStatus("SEEN", "DELIVERED"));
        assertFalse(BlockPolicy.canUpgradeMessageStatus("SEEN", "SENT"));
        assertFalse(BlockPolicy.canUpgradeMessageStatus("DELIVERED", "DELIVERED"));
    }
}
