package com.prosumerchat.app.ui.chatdetail;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MessageActionPolicyTest {

    private static final String VALID_URL = "https://res.cloudinary.com/demo/image/upload/v1/sample.jpg";

    @Test
    public void canCopy_onlyNonRecalledNonBlankTextWhenAllowed() {
        assertTrue(MessageActionPolicy.canCopy("TEXT", "Xin chào", false, true));
        assertFalse(MessageActionPolicy.canCopy("TEXT", "Xin chào", true, true));
        assertFalse(MessageActionPolicy.canCopy("TEXT", "Xin chào", false, false));
        assertFalse(MessageActionPolicy.canCopy("TEXT", "   ", false, true));
        assertFalse(MessageActionPolicy.canCopy("TEXT", null, false, true));
        assertFalse(MessageActionPolicy.canCopy("IMAGE", "caption", false, true));
        assertFalse(MessageActionPolicy.canCopy("CALL", "CALL|VOICE|ENDED|12", false, true));
    }

    @Test
    public void canReply_requiresSyncedUserMessageAndSendPermission() {
        assertTrue(MessageActionPolicy.canReply("TEXT", "SENT", false, true));
        assertTrue(MessageActionPolicy.canReply("IMAGE", "DELIVERED", false, true));
        assertTrue(MessageActionPolicy.canReply("VOICE", "SEEN", false, true));

        assertFalse(MessageActionPolicy.canReply("TEXT", "PENDING", false, true));
        assertFalse(MessageActionPolicy.canReply("TEXT", "SENDING", false, true));
        assertFalse(MessageActionPolicy.canReply("TEXT", "UPLOADING", false, true));
        assertFalse(MessageActionPolicy.canReply("TEXT", "FAILED", false, true));
        assertFalse(MessageActionPolicy.canReply("TEXT", "SENT", true, true));
        assertFalse(MessageActionPolicy.canReply("TEXT", "SENT", false, false));
        assertFalse(MessageActionPolicy.canReply("CALL", "SENT", false, true));
        assertFalse(MessageActionPolicy.canReply("SYSTEM", "SENT", false, true));
    }

    @Test
    public void canForward_supportsTextAndSyncedCloudinaryMedia() {
        assertTrue(MessageActionPolicy.canForward("TEXT", "SENT", "Hello", null, 0L, false, true));
        assertTrue(MessageActionPolicy.canForward("IMAGE", "DELIVERED", "", VALID_URL, 2048L, false, true));
        assertTrue(MessageActionPolicy.canForward("FILE", "SEEN", "", VALID_URL, 1024L, false, true));

        assertFalse(MessageActionPolicy.canForward("TEXT", "PENDING", "Hello", null, 0L, false, true));
        assertFalse(MessageActionPolicy.canForward("TEXT", "SENT", "Hello", null, 0L, true, true));
        assertFalse(MessageActionPolicy.canForward("TEXT", "SENT", "Hello", null, 0L, false, false));
        assertFalse(MessageActionPolicy.canForward("IMAGE", "SENT", "", "http://insecure.com/a.jpg", 2048L, false, true));
        assertFalse(MessageActionPolicy.canForward("IMAGE", "SENT", "", VALID_URL, 0L, false, true));
        assertFalse(MessageActionPolicy.canForward("CALL", "SENT", "CALL|VOICE|ENDED|12", null, 0L, false, true));
    }

    @Test
    public void buildReplyPreview_handlesMediaNullAndLongMultilineText() {
        assertEquals("Ảnh", MessageActionPolicy.buildReplyPreview("IMAGE", null, null, true));
        assertEquals("Photo", MessageActionPolicy.buildReplyPreview("IMAGE", null, null, false));
        assertEquals("Video", MessageActionPolicy.buildReplyPreview("VIDEO", null, null, true));
        assertEquals("Tin nhắn thoại", MessageActionPolicy.buildReplyPreview("VOICE", null, null, true));
        assertEquals("Tệp: BaoCao.pdf", MessageActionPolicy.buildReplyPreview("FILE", null, "BaoCao.pdf", true));
        assertEquals("", MessageActionPolicy.buildReplyPreview("TEXT", null, null, true));

        String longText = "Dòng 1\nDòng 2   " + "a".repeat(120);
        String preview = MessageActionPolicy.buildReplyPreview("TEXT", longText, null, true);
        assertTrue(preview.length() <= MessageActionPolicy.MAX_PREVIEW_LENGTH);
        assertTrue(preview.endsWith("…"));
        assertFalse(preview.contains("\n"));
    }

    @Test
    public void isEligibleForwardTarget_filtersSourceArchivedAnnouncementAndBlocked() {
        assertFalse(MessageActionPolicy.isEligibleForwardTarget("c1", "c1", "DIRECT", false, false, null, "ACCEPTED"));
        assertFalse(MessageActionPolicy.isEligibleForwardTarget("c2", "c1", "DIRECT", true, false, null, "ACCEPTED"));
        assertFalse(MessageActionPolicy.isEligibleForwardTarget("c2", "c1", "DIRECT", false, false, null, "BLOCKED"));
        assertFalse(MessageActionPolicy.isEligibleForwardTarget("c2", "c1", "DIRECT", false, false, null, "BLOCKED_BY_OTHER"));
        assertTrue(MessageActionPolicy.isEligibleForwardTarget("c2", "c1", "DIRECT", false, false, null, "ACCEPTED"));
        assertTrue(MessageActionPolicy.isEligibleForwardTarget("saved_me", "c1", "SAVED", false, false, null, null));

        // Nhóm chỉ quản trị viên nhắn
        assertFalse(MessageActionPolicy.isEligibleForwardTarget("g1", "c1", "GROUP", false, true, "MEMBER", null));
        assertTrue(MessageActionPolicy.isEligibleForwardTarget("g1", "c1", "GROUP", false, true, "MODERATOR", null));
        assertTrue(MessageActionPolicy.isEligibleForwardTarget("g1", "c1", "GROUP", false, true, "OWNER", null));
        assertTrue(MessageActionPolicy.isEligibleForwardTarget("g2", "c1", "GROUP", false, false, "MEMBER", null));
    }

    @Test
    public void canRecall_enforcesOwnerSynced24hAndExcludesCallOrRecalled() {
        long now = 1_700_000_000_000L;
        long oneHourAgo = now - (60L * 60L * 1000L);
        long exact24hAgo = now - MessageActionPolicy.RECALL_WINDOW_MS;
        long over24hAgo = now - MessageActionPolicy.RECALL_WINDOW_MS - 1L;

        // Hợp lệ: tin của mình, đã đồng bộ, <= 24h
        assertTrue(MessageActionPolicy.canRecall("me", "me", "TEXT", "SENT", false, oneHourAgo, now));
        assertTrue(MessageActionPolicy.canRecall("me", "me", "IMAGE", "DELIVERED", false, exact24hAgo, now));
        assertTrue(MessageActionPolicy.canRecall("me", "me", "VOICE", "SEEN", false, oneHourAgo, now));

        // Không hợp lệ: tin người khác, quá 24h, chưa đồng bộ, đã thu hồi, hoặc tin CALL
        assertFalse(MessageActionPolicy.canRecall("other", "me", "TEXT", "SENT", false, oneHourAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "TEXT", "SENT", false, over24hAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "TEXT", "PENDING", false, oneHourAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "TEXT", "UPLOADING", false, oneHourAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "TEXT", "FAILED", false, oneHourAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "TEXT", "SENT", true, oneHourAgo, now));
        assertFalse(MessageActionPolicy.canRecall("me", "me", "CALL", "SENT", false, oneHourAgo, now));
    }

    @Test
    public void canHideForMe_allowsSyncedMessagesAndRejectsPendingOrFailed() {
        assertTrue(MessageActionPolicy.canHideForMe("SENT"));
        assertTrue(MessageActionPolicy.canHideForMe("DELIVERED"));
        assertTrue(MessageActionPolicy.canHideForMe("SEEN"));

        assertFalse(MessageActionPolicy.canHideForMe("PENDING"));
        assertFalse(MessageActionPolicy.canHideForMe("SENDING"));
        assertFalse(MessageActionPolicy.canHideForMe("UPLOADING"));
        assertFalse(MessageActionPolicy.canHideForMe("FAILED"));
        assertFalse(MessageActionPolicy.canHideForMe(null));
    }
}
