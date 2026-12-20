package com.prosumerchat.app.security;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.AppDatabase;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lưu trữ nhanh trạng thái isSecureMode cho từng chatId (đọc O(1) được ngay cả khi app nhận FCM ở background)
 * đồng thời đồng bộ vào ChatEntity trong Room DB.
 */
public final class SecureModeStore implements SecureModeProvider {
    private static final String PREF_FILE = "prosumer_secure_mode_flags";
    private static final String KEY_PREFIX = "secure_mode_";
    /** Key toàn cục cho màn hình Cài đặt (không dùng chung với chatId cụ thể). */
    public static final String GLOBAL_DEFAULT_KEY = "global_default";

    private static volatile SecureModeStore instance;

    private final SharedPreferences prefs;
    private final Context appContext;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private SecureModeStore(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE);
    }

    @NonNull
    public static SecureModeStore getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (SecureModeStore.class) {
                if (instance == null) {
                    instance = new SecureModeStore(context);
                }
            }
        }
        return instance;
    }

    @Override
    public boolean isSecureMode(@NonNull String chatId) {
        return prefs.getBoolean(KEY_PREFIX + chatId, false);
    }

    @Override
    public void setSecureMode(@NonNull String chatId, boolean enabled) {
        prefs.edit().putBoolean(KEY_PREFIX + chatId, enabled).apply();
        if (!GLOBAL_DEFAULT_KEY.equals(chatId)) {
            ioExecutor.execute(() -> AppDatabase.getInstance(appContext)
                    .chatDao()
                    .updateSecureMode(chatId, enabled, System.currentTimeMillis()));
        }
    }

    /**
     * Đồng bộ cờ từ Firestore vào SharedPreferences O(1) mà không ghi ngược lại Room.
     */
    public void syncFlagFromRemote(@NonNull String chatId, boolean enabled) {
        if (!GLOBAL_DEFAULT_KEY.equals(chatId)) {
            prefs.edit().putBoolean(KEY_PREFIX + chatId, enabled).apply();
        }
    }

    public boolean isGlobalSecureMode() {
        return isSecureMode(GLOBAL_DEFAULT_KEY);
    }

    public void setGlobalSecureMode(boolean enabled) {
        setSecureMode(GLOBAL_DEFAULT_KEY, enabled);
    }

    @NonNull
    @Override
    public NotificationPreview resolveNotificationPreview(@NonNull String chatId,
                                                          @Nullable String senderName,
                                                          @Nullable String messageContent) {
        return buildPreview(isSecureMode(chatId), senderName, messageContent);
    }

    /**
     * Hàm thuần giúp Unit Test dễ dàng không cần Android Context.
     */
    @NonNull
    public static NotificationPreview buildPreview(boolean isSecure,
                                                   @Nullable String senderName,
                                                   @Nullable String messageContent) {
        if (isSecure) {
            return new NotificationPreview(SECURE_NOTIFICATION_TITLE, SECURE_NOTIFICATION_BODY, true);
        }
        String safeSender = (senderName != null && !senderName.trim().isEmpty())
                ? senderName.trim()
                : SECURE_NOTIFICATION_TITLE;
        String safeBody = (messageContent != null && !messageContent.trim().isEmpty())
                ? messageContent.trim()
                : "Tin nhắn mới";
        return new NotificationPreview(safeSender, safeBody, false);
    }
}
