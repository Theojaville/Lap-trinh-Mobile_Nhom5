package com.prosumerchat.app.notification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * MessageNotificationPolicy — Quy tắc thuần Java cho thông báo tin nhắn khi app tắt (giai đoạn 3):
 * khi nào máy gửi gọi API, khi nào máy nhận hiện thông báo và nội dung hiện ra sao.
 */
public final class MessageNotificationPolicy {

    public static final String PUSH_TYPE_NEW_MESSAGE = "NEW_MESSAGE";
    public static final int MAX_BODY_LENGTH = 200;

    private MessageNotificationPolicy() {
    }

    /** Máy gửi: chỉ báo tin người dùng soạn; cụm nhiều ảnh chỉ báo một lần (ảnh đầu). */
    public static boolean shouldRequestPush(@Nullable String type,
                                            @Nullable String albumId,
                                            int albumIndex) {
        boolean userType = "TEXT".equals(type) || "IMAGE".equals(type) || "VIDEO".equals(type)
                || "VOICE".equals(type) || "FILE".equals(type) || "TASK".equals(type);
        if (!userType) {
            return false;
        }
        return isBlank(albumId) || albumIndex <= 0;
    }

    /** Máy nhận: có hiện thông báo không. */
    public static boolean shouldShow(boolean messageNotificationsEnabled,
                                     boolean canPostNotifications,
                                     @Nullable String chatId,
                                     @Nullable String senderId,
                                     @Nullable String myUid,
                                     @Nullable String openChatId,
                                     boolean mutedLocally) {
        if (!messageNotificationsEnabled || !canPostNotifications || isBlank(chatId)) {
            return false;
        }
        if (!isBlank(myUid) && myUid.equals(senderId)) {
            return false;
        }
        if (chatId.equals(openChatId)) {
            return false;
        }
        return !mutedLocally;
    }

    /** Tiêu đề: tên nhóm cho chat nhóm, tên người gửi cho chat 1-1. */
    @NonNull
    public static String buildTitle(@Nullable String chatType,
                                    @Nullable String chatTitle,
                                    @Nullable String senderName,
                                    @NonNull String fallback) {
        if ("GROUP".equals(chatType) && !isBlank(chatTitle)) {
            return chatTitle.trim();
        }
        if (!isBlank(senderName)) {
            return senderName.trim();
        }
        return fallback;
    }

    /** Nội dung theo loại tin; chat nhóm thêm "Tên: " ở đầu. */
    @NonNull
    public static String buildBody(@Nullable String msgType,
                                   @Nullable String preview,
                                   int albumCount,
                                   @Nullable String chatType,
                                   @Nullable String senderName,
                                   boolean isVietnamese) {
        String content;
        if ("IMAGE".equals(msgType)) {
            content = albumCount > 1
                    ? (isVietnamese ? "📷 " + albumCount + " ảnh" : "📷 " + albumCount + " photos")
                    : (isVietnamese ? "📷 Ảnh" : "📷 Photo");
        } else if ("VIDEO".equals(msgType)) {
            content = "🎥 Video";
        } else if ("VOICE".equals(msgType)) {
            content = isVietnamese ? "🎤 Tin nhắn thoại" : "🎤 Voice message";
        } else if ("FILE".equals(msgType)) {
            String base = isVietnamese ? "📎 Tệp" : "📎 File";
            content = isBlank(preview) ? base : base + ": " + preview.trim();
        } else if ("TASK".equals(msgType)) {
            // Thẻ 7: nhóm bảo mật -> preview rỗng, không lộ tiêu đề thẻ việc
            String base = isVietnamese ? "Việc mới" : "New task";
            content = isBlank(preview) ? base : base + ": " + preview.trim();
        } else {
            content = isBlank(preview)
                    ? (isVietnamese ? "Tin nhắn mới" : "New message")
                    : preview.trim();
        }
        if ("GROUP".equals(chatType) && !isBlank(senderName)) {
            content = senderName.trim() + ": " + content;
        }
        if (content.length() > MAX_BODY_LENGTH) {
            content = content.substring(0, MAX_BODY_LENGTH - 1).trim() + "…";
        }
        return content;
    }

    public static int parseIntSafe(@Nullable String raw) {
        if (isBlank(raw)) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean isBlank(@Nullable String s) {
        return s == null || s.trim().isEmpty();
    }
}
