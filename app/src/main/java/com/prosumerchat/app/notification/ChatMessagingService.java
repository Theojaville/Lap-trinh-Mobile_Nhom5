package com.prosumerchat.app.notification;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.ui.main.MainActivity;

import java.util.Collections;
import java.util.Map;

/**
 * Nhận push FCM và hiển thị thông báo tin nhắn mới.
 * Payload data mong đợi: chatId, title, body (Cloud Function / Firebase Console gửi).
 */
public class ChatMessagingService extends FirebaseMessagingService {

    public static final String CHANNEL_MESSAGES = "messages";

    /** Gọi 1 lần ở Application.onCreate — tạo lại kênh đã tồn tại là no-op. */
    public static void createChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_MESSAGES,
                context.getString(R.string.notification_channel_messages),
                NotificationManager.IMPORTANCE_HIGH);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    /** Lưu token vào /users/{uid}.fcmToken để backend biết gửi push tới máy nào. */
    public static void saveToken(@NonNull Context context, @Nullable String token) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || token == null || token.isEmpty()) {
            return;
        }
        SecurePreferencesManager.getInstance(context).setFcmToken(token);
        Map<String, Object> data = Collections.singletonMap("fcmToken", token);
        FirebaseFirestore.getInstance().collection("users").document(user.getUid())
                .set(data, SetOptions.merge());
    }

    @Override
    public void onNewToken(@NonNull String token) {
        saveToken(getApplicationContext(), token);
    }

    /** Chạy trên thread FCM (không phải Main) nên truy vấn Room đồng bộ được. */
    private boolean isSecure(@Nullable String chatId) {
        SecureModeStore store = SecureModeStore.getInstance(this);
        if (store.isGlobalSecureMode()) {
            return true;
        }
        if (chatId == null || chatId.isEmpty()) {
            return false;
        }
        if (store.isSecureMode(chatId)) {
            return true;
        }
        // Cờ đồng bộ từ Firestore chỉ nằm trong Room, chưa chắc có trong SharedPreferences
        ChatEntity chat = AppDatabase.getInstance(this).chatDao().getChatByIdSync(chatId);
        return chat != null && chat.isSecureMode();
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        if (!SecurePreferencesManager.getInstance(this).isNotificationsEnabled()
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)) {
            return;
        }
        Map<String, String> data = message.getData();
        RemoteMessage.Notification n = message.getNotification();
        String chatId = data.get("chatId");
        String title = data.containsKey("title") ? data.get("title") : (n != null ? n.getTitle() : null);
        String body = data.containsKey("body") ? data.get("body") : (n != null ? n.getBody() : null);
        if (isSecure(chatId)) {
            // FR-06.02: chat bảo mật → không lộ tên người gửi / nội dung trên màn khoá
            title = getString(R.string.app_name);
            body = getString(R.string.notification_secure_body);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(title != null ? title : getString(R.string.app_name))
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true);
        if (chatId != null && !chatId.isEmpty()) {
            PendingIntent pi = PendingIntent.getActivity(this, chatId.hashCode(),
                    MainActivity.createOpenChatIntent(this, chatId, title),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.setContentIntent(pi);
        }
        // Mỗi hội thoại 1 notification (tin mới thay tin cũ của cùng chat)
        NotificationManagerCompat.from(this).notify(chatId != null ? chatId.hashCode() : 0, builder.build());
    }
}
