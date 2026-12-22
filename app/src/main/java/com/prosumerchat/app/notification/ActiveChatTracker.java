package com.prosumerchat.app.notification;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;

/**
 * ActiveChatTracker — Nhớ chat đang mở trên màn hình để không hiện thông báo cho chính chat đó,
 * và xoá thông báo của chat khi người dùng mở nó.
 */
public final class ActiveChatTracker {

    @Nullable
    private static volatile String openChatId;

    private ActiveChatTracker() {
    }

    @Nullable
    public static String getOpenChatId() {
        return openChatId;
    }

    public static void onChatVisible(@NonNull Context context, @Nullable String chatId) {
        openChatId = chatId;
        if (chatId != null && !chatId.isEmpty()) {
            NotificationManagerCompat.from(context).cancel(notificationIdFor(chatId));
        }
    }

    public static void onChatHidden(@Nullable String chatId) {
        if (chatId != null && chatId.equals(openChatId)) {
            openChatId = null;
        }
    }

    /** Mỗi hội thoại một thông báo; tin mới thay tin cũ của cùng chat. */
    public static int notificationIdFor(@NonNull String chatId) {
        return chatId.hashCode();
    }
}
