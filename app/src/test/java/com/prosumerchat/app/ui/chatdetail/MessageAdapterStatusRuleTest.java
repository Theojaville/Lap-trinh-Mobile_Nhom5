package com.prosumerchat.app.ui.chatdetail;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MessageAdapterStatusRuleTest {

    @Test
    public void statusVisibility_showsOnlyLatestOutgoingLatestSeenAndPendingOrFailed() {
        // Position 0 is CALL (skipped), position 1 is latest outgoing (DELIVERED), position 2 is latest SEEN, position 3 is older SEEN
        assertFalse(MessageAdapter.isStatusCandidateMessage("CALL", false));
        assertFalse(MessageAdapter.isStatusCandidateMessage("TEXT", true));
        assertTrue(MessageAdapter.isStatusCandidateMessage("TEXT", false));

        assertTrue(MessageAdapter.shouldShowOutgoingStatus(1, 1, 2, "DELIVERED"));
        assertTrue(MessageAdapter.shouldShowOutgoingStatus(2, 1, 2, "SEEN"));
        assertFalse(MessageAdapter.shouldShowOutgoingStatus(3, 1, 2, "SEEN"));
        assertFalse(MessageAdapter.shouldShowOutgoingStatus(4, 1, 2, "SENT"));

        // PENDING / UPLOADING / FAILED luôn hiển thị ở mọi vị trí
        assertTrue(MessageAdapter.shouldShowOutgoingStatus(5, 1, 2, "PENDING"));
        assertTrue(MessageAdapter.shouldShowOutgoingStatus(6, 1, 2, "UPLOADING"));
        assertTrue(MessageAdapter.shouldShowOutgoingStatus(7, 1, 2, "FAILED"));
    }
}
