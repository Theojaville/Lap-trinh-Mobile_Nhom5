package com.prosumerchat.app.security;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Contract do Dev D cung cấp sớm cho Dev A (NotificationHelper / FirebaseMessagingService)
 * để ẩn preview tin nhắn và tên người gửi khi hội thoại bật chế độ bảo vệ màn hình (isSecureMode = true).
 *
 * Theo phân công Tuần 4 Dev D: "cung cấp sớm cờ isSecureMode cho Dev A dùng ở ẩn preview thông báo".
 * Theo SRS FR-06.02 mục 5: Khi isSecureMode = true, thông báo chỉ hiển thị "🔒 Bạn có một tin nhắn mới".
 */
public interface SecureModeProvider {

    String SECURE_NOTIFICATION_TITLE = "ProsumerChat";
    String SECURE_NOTIFICATION_BODY = "🔒 Bạn có một tin nhắn mới";

    boolean isSecureMode(@NonNull String chatId);

    void setSecureMode(@NonNull String chatId, boolean enabled);

    @NonNull
    NotificationPreview resolveNotificationPreview(@NonNull String chatId,
                                                   @Nullable String senderName,
                                                   @Nullable String messageContent);

    final class NotificationPreview {
        @NonNull
        public final String title;
        @NonNull
        public final String body;
        public final boolean hiddenBySecureMode;

        public NotificationPreview(@NonNull String title,
                                   @NonNull String body,
                                   boolean hiddenBySecureMode) {
            this.title = title;
            this.body = body;
            this.hiddenBySecureMode = hiddenBySecureMode;
        }
    }
}
