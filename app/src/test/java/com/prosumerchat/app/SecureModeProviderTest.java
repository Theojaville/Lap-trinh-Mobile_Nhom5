package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.security.SecureModeProvider;
import com.prosumerchat.app.security.SecureModeStore;

import org.junit.Test;

public class SecureModeProviderTest {

    @Test
    public void buildPreview_whenSecureModeEnabled_hidesSenderAndBody() {
        SecureModeProvider.NotificationPreview preview = SecureModeStore.buildPreview(
                true,
                "Nguyễn Văn A",
                "Mật khẩu ngân hàng là 123456"
        );

        assertTrue(preview.hiddenBySecureMode);
        assertEquals(SecureModeProvider.SECURE_NOTIFICATION_TITLE, preview.title);
        assertEquals(SecureModeProvider.SECURE_NOTIFICATION_BODY, preview.body);
    }

    @Test
    public void buildPreview_whenSecureModeDisabled_showsSenderAndBody() {
        SecureModeProvider.NotificationPreview preview = SecureModeStore.buildPreview(
                false,
                "Cẩm Thúy",
                "Đã gửi file báo cáo.pdf"
        );

        assertFalse(preview.hiddenBySecureMode);
        assertEquals("Cẩm Thúy", preview.title);
        assertEquals("Đã gửi file báo cáo.pdf", preview.body);
    }
}
