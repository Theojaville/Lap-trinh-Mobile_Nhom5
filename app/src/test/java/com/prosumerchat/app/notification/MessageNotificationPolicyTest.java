package com.prosumerchat.app.notification;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MessageNotificationPolicyTest {

    @Test
    public void shouldRequestPush_userTypesOnly_andFirstAlbumPhoto() {
        assertTrue(MessageNotificationPolicy.shouldRequestPush("TEXT", null, 0));
        assertTrue(MessageNotificationPolicy.shouldRequestPush("IMAGE", "album1", 0));
        assertFalse(MessageNotificationPolicy.shouldRequestPush("IMAGE", "album1", 2));
        assertFalse(MessageNotificationPolicy.shouldRequestPush("CALL", null, 0));
        assertFalse(MessageNotificationPolicy.shouldRequestPush(null, null, 0));
    }

    @Test
    public void shouldShow_respectsTogglesOpenChatMuteAndSelf() {
        assertTrue(MessageNotificationPolicy.shouldShow(true, true, "c1", "peer", "me", null, false));
        assertFalse(MessageNotificationPolicy.shouldShow(false, true, "c1", "peer", "me", null, false));
        assertFalse(MessageNotificationPolicy.shouldShow(true, false, "c1", "peer", "me", null, false));
        assertFalse(MessageNotificationPolicy.shouldShow(true, true, "c1", "peer", "me", "c1", false));
        assertTrue(MessageNotificationPolicy.shouldShow(true, true, "c1", "peer", "me", "c2", false));
        assertFalse(MessageNotificationPolicy.shouldShow(true, true, "c1", "peer", "me", null, true));
        assertFalse(MessageNotificationPolicy.shouldShow(true, true, "c1", "me", "me", null, false));
        assertFalse(MessageNotificationPolicy.shouldShow(true, true, "", "peer", "me", null, false));
    }

    @Test
    public void buildTitle_groupUsesGroupName_directUsesSender() {
        assertEquals("Nhóm 5", MessageNotificationPolicy.buildTitle("GROUP", "Nhóm 5", "An", "App"));
        assertEquals("An", MessageNotificationPolicy.buildTitle("DIRECT", "", "An", "App"));
        assertEquals("App", MessageNotificationPolicy.buildTitle("DIRECT", null, " ", "App"));
    }

    @Test
    public void buildBody_byTypeAndLanguage() {
        assertEquals("Xin chào", MessageNotificationPolicy.buildBody("TEXT", "Xin chào", 0, "DIRECT", "An", true));
        assertEquals("An: Xin chào", MessageNotificationPolicy.buildBody("TEXT", "Xin chào", 0, "GROUP", "An", true));
        assertEquals("📷 3 ảnh", MessageNotificationPolicy.buildBody("IMAGE", "", 3, "DIRECT", "An", true));
        assertEquals("📷 Photo", MessageNotificationPolicy.buildBody("IMAGE", "", 1, "DIRECT", "An", false));
        assertEquals("🎤 Voice message", MessageNotificationPolicy.buildBody("VOICE", "", 0, "DIRECT", "An", false));
        assertEquals("📎 Tệp: a.pdf", MessageNotificationPolicy.buildBody("FILE", "a.pdf", 0, "DIRECT", "An", true));
        assertEquals("Tin nhắn mới", MessageNotificationPolicy.buildBody("TEXT", "", 0, "DIRECT", "An", true));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longText.append('x');
        }
        assertEquals(MessageNotificationPolicy.MAX_BODY_LENGTH,
                MessageNotificationPolicy.buildBody("TEXT", longText.toString(), 0, "DIRECT", "An", true).length());
    }

    @Test
    public void parseIntSafe() {
        assertEquals(4, MessageNotificationPolicy.parseIntSafe(" 4 "));
        assertEquals(0, MessageNotificationPolicy.parseIntSafe("x"));
        assertEquals(0, MessageNotificationPolicy.parseIntSafe(null));
    }
}
