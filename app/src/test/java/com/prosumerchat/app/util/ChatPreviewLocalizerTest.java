package com.prosumerchat.app.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class ChatPreviewLocalizerTest {

    @Test
    public void recalled_bothDirections() {
        assertEquals("This message was recalled", ChatPreviewLocalizer.localize("Tin nhắn này đã bị thu hồi", false));
        assertEquals("This message was recalled", ChatPreviewLocalizer.localize("Tin nhắn đã thu hồi", false));
        assertEquals("Tin nhắn này đã bị thu hồi", ChatPreviewLocalizer.localize("This message was recalled", true));
    }

    @Test
    public void mediaPlaceholders() {
        assertEquals("[Photo]", ChatPreviewLocalizer.localize("[Hình ảnh]", false));
        assertEquals("[Hình ảnh]", ChatPreviewLocalizer.localize("[Photo]", true));
        assertEquals("[Voice message]", ChatPreviewLocalizer.localize("[Tin nhắn thoại]", false));
        assertEquals("[File] bao-cao.pdf", ChatPreviewLocalizer.localize("[Tệp] bao-cao.pdf", false));
        assertEquals("[File] Document", ChatPreviewLocalizer.localize("[Tệp] Tài liệu", false));
        assertEquals("[Tệp] a.zip", ChatPreviewLocalizer.localize("[File] a.zip", true));
    }

    @Test
    public void taskPreview_bothDirections() {
        assertEquals("[Task] Chuẩn bị slide", ChatPreviewLocalizer.localize("[Việc] Chuẩn bị slide", false));
        assertEquals("[Việc] Prepare slides", ChatPreviewLocalizer.localize("[Task] Prepare slides", true));
        assertEquals("[Task]", ChatPreviewLocalizer.localize("[Việc]", false));
    }

    @Test
    public void groupCreated() {
        assertEquals("An created the group", ChatPreviewLocalizer.localize("An đã tạo nhóm", false));
        assertEquals("An đã tạo nhóm", ChatPreviewLocalizer.localize("An created the group", true));
    }

    @Test
    public void userTextUnchanged() {
        assertEquals("Chào bạn", ChatPreviewLocalizer.localize("Chào bạn", false));
        assertEquals("[Tệp] ", ChatPreviewLocalizer.localize("[Tệp] ", false));
        assertEquals("", ChatPreviewLocalizer.localize("", false));
        assertNull(ChatPreviewLocalizer.localize(null, true));
    }

    @Test
    public void savedChatTitle() {
        assertEquals("Saved Messages", ChatPreviewLocalizer.savedChatTitle("SAVED", "Saved Messages", "Saved Messages"));
        assertEquals("Kho lưu trữ cá nhân", ChatPreviewLocalizer.savedChatTitle("SAVED", "Saved Messages", "Kho lưu trữ cá nhân"));
        assertEquals("Kho lưu trữ cá nhân", ChatPreviewLocalizer.savedChatTitle("SAVED", "saved_abc", "Kho lưu trữ cá nhân"));
        assertEquals("Ghi chú", ChatPreviewLocalizer.savedChatTitle("SAVED", "Ghi chú", "Kho lưu trữ cá nhân"));
        assertEquals("Nhóm 5", ChatPreviewLocalizer.savedChatTitle("GROUP", "Nhóm 5", "Kho lưu trữ cá nhân"));
    }
}
