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
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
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
                com.prosumerchat.app.util.AppLocale.getString(context, R.string.notification_channel_messages),
                NotificationManager.IMPORTANCE_HIGH);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    /**
     * Lưu token vào phiên hiện tại (/users/{uid}/sessions/{sessionId}.fcmToken).
     * Bắt buộc dùng update() — cấm set(..., merge) để không tạo lại phiên đã bị thu hồi/xoá.
     * Đồng thời xoá trường cũ /users/{uid}.fcmToken để tránh lộ token qua rule đọc /users/{uid}.
     */
    public static void saveToken(@NonNull Context context, @Nullable String token) {
        if (token == null || token.trim().isEmpty()) {
            return;
        }
        String cleanToken = token.trim();
        SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(context);
        prefs.setFcmToken(cleanToken);

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            prefs.setFcmTokenPendingSync(true);
            return;
        }
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        String sessionId = prefs.getCurrentSessionId();
        if (sessionId != null && !sessionId.isEmpty()) {
            prefs.setFcmTokenPendingSync(true);
            db.collection("users").document(user.getUid())
                    .collection("sessions").document(sessionId)
                    .update("fcmToken", cleanToken)
                    .addOnSuccessListener(unused -> prefs.setFcmTokenPendingSync(false))
                    .addOnFailureListener(e -> prefs.setFcmTokenPendingSync(true));
        } else {
            prefs.setFcmTokenPendingSync(true);
        }
        // Dọn trường legacy /users/{uid}.fcmToken nếu còn tồn tại
        db.collection("users").document(user.getUid())
                .update("fcmToken", FieldValue.delete());
    }

    public static void syncCurrentToken(@NonNull Context context) {
        Context appCtx = context.getApplicationContext();
        try {
            com.google.firebase.messaging.FirebaseMessaging.getInstance().getToken()
                    .addOnSuccessListener(token -> saveToken(appCtx, token))
                    .addOnFailureListener(e -> SecurePreferencesManager.getInstance(appCtx).setFcmTokenPendingSync(true));
        } catch (Exception e) {
            SecurePreferencesManager.getInstance(appCtx).setFcmTokenPendingSync(true);
        }
    }

    public static void retryPendingTokenSync(@NonNull Context context) {
        Context appCtx = context.getApplicationContext();
        SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(appCtx);
        if (!prefs.isFcmTokenPendingSync()) {
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        String cachedToken = prefs.getFcmToken();
        if (cachedToken != null && !cachedToken.isEmpty()) {
            saveToken(appCtx, cachedToken);
        } else {
            syncCurrentToken(appCtx);
        }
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
        Map<String, String> data = message.getData();
        String pushType = data.get("type");
        if ("INCOMING_CALL".equals(pushType)) {
            handleIncomingCallPush(data);
            return;
        }
        if ("CALL_CANCELLED".equals(pushType)) {
            String callId = data.get("callId");
            if (callId != null && !callId.isEmpty()) {
                com.prosumerchat.app.call.IncomingCallHandler.dismissIncomingCall(this, callId);
            }
            return;
        }
        if (MessageNotificationPolicy.PUSH_TYPE_NEW_MESSAGE.equals(pushType)) {
            handleNewMessagePush(data);
            return;
        }

        if (!SecurePreferencesManager.getInstance(this).isNotificationsEnabled()
                || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED)) {
            return;
        }
        RemoteMessage.Notification n = message.getNotification();
        String chatId = data.get("chatId");
        String title = data.containsKey("title") ? data.get("title") : (n != null ? n.getTitle() : null);
        String body = data.containsKey("body") ? data.get("body") : (n != null ? n.getBody() : null);
        if (com.prosumerchat.app.call.model.CallMessageCodec.isEncodedCallContent(body)) {
            boolean isVi = com.prosumerchat.app.util.AppLocale.isVietnamese(this);
            body = com.prosumerchat.app.call.model.CallMessageCodec.formatSummary(body, false, isVi);
        } else {
            body = com.prosumerchat.app.util.ChatPreviewLocalizer.localize(
                    body, com.prosumerchat.app.util.AppLocale.isVietnamese(this));
        }
        if (isSecure(chatId) || "true".equalsIgnoreCase(data.get("isSecureMode"))) {
            // FR-06.02: chat bảo mật → không lộ tên người gửi / nội dung trên màn khoá
            title = com.prosumerchat.app.util.AppLocale.getString(this, R.string.app_name);
            body = com.prosumerchat.app.util.AppLocale.getString(this, R.string.notification_secure_body);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(title != null ? title : com.prosumerchat.app.util.AppLocale.getString(this, R.string.app_name))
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

    /**
     * Giai đoạn 3: tin mới do {@code /api/message-notify} gửi (data-only, kể cả khi app tắt).
     * Chạy trên thread FCM nên đọc Room đồng bộ được.
     */
    private void handleNewMessagePush(@NonNull Map<String, String> data) {
        String chatId = data.get("chatId");
        String senderId = data.get("senderId");
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return; // đã đăng xuất trên máy này: không hiện tin của tài khoản cũ
        }
        String recipientId = data.get("recipientId");
        if (recipientId != null && !recipientId.isEmpty() && !recipientId.equals(user.getUid())) {
            return; // máy này đang đăng nhập tài khoản khác: không lộ tin của tài khoản cũ
        }
        boolean canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
        ChatEntity chat = (chatId != null && !chatId.isEmpty())
                ? AppDatabase.getInstance(this).chatDao().getChatByIdSync(chatId)
                : null;
        boolean mutedLocally = chat != null && chat.isEffectivelyMuted(System.currentTimeMillis());
        if (!MessageNotificationPolicy.shouldShow(
                SecurePreferencesManager.getInstance(this).isNotificationsEnabled(),
                canPost,
                chatId,
                senderId,
                user.getUid(),
                ActiveChatTracker.getOpenChatId(),
                mutedLocally)) {
            return;
        }

        String appName = com.prosumerchat.app.util.AppLocale.getString(this, R.string.app_name);
        String chatType = data.get("chatType");
        String title = MessageNotificationPolicy.buildTitle(
                chatType, data.get("chatTitle"), data.get("senderName"), appName);
        String body = MessageNotificationPolicy.buildBody(
                data.get("msgType"),
                data.get("preview"),
                MessageNotificationPolicy.parseIntSafe(data.get("albumCount")),
                chatType,
                data.get("senderName"),
                com.prosumerchat.app.util.AppLocale.isVietnamese(this));
        if (isSecure(chatId) || "true".equalsIgnoreCase(data.get("secure"))) {
            // FR-06.02: chat bảo mật → không lộ tên người gửi / nội dung trên màn khoá
            title = appName;
            body = com.prosumerchat.app.util.AppLocale.getString(this, R.string.notification_secure_body);
        }

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_MESSAGES)
                .setSmallIcon(R.drawable.ic_notifications)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true);
        long sentAtMs = 0L;
        try {
            String rawSentAt = data.get("sentAtMs");
            sentAtMs = rawSentAt != null ? Long.parseLong(rawSentAt) : 0L;
        } catch (NumberFormatException ignored) {
        }
        if (sentAtMs > 0L) {
            builder.setWhen(sentAtMs).setShowWhen(true);
        }
        PendingIntent pi = PendingIntent.getActivity(this, ActiveChatTracker.notificationIdFor(chatId),
                MainActivity.createOpenChatIntent(this, chatId, title),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.setContentIntent(pi);
        NotificationManagerCompat.from(this).notify(ActiveChatTracker.notificationIdFor(chatId), builder.build());
    }

    private void handleIncomingCallPush(@NonNull Map<String, String> data) {
        String callId = data.get("callId");
        String callerId = data.get("callerId");
        String calleeId = data.get("calleeId");
        if (callId == null || callId.isEmpty() || callerId == null || calleeId == null) {
            return;
        }
        FirebaseUser callUser = FirebaseAuth.getInstance().getCurrentUser();
        if (callUser == null || !calleeId.equals(callUser.getUid())) {
            return; // cuộc gọi dành cho tài khoản khác từng đăng nhập trên máy này
        }
        long createdAtMs = System.currentTimeMillis();
        try {
            String rawTs = data.get("createdAtMs");
            if (rawTs != null && !rawTs.isEmpty()) {
                createdAtMs = Long.parseLong(rawTs);
            }
        } catch (NumberFormatException ignored) {
        }
        if (!com.prosumerchat.app.security.SecurePreferencesManager.getInstance(this).isCallNotificationsEnabled()) {
            return;
        }
        long serverNow = com.prosumerchat.app.call.CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
        if (!com.prosumerchat.app.call.policy.CallStatePolicy.isIncomingCallFresh(createdAtMs, serverNow)) {
            return;
        }
        com.prosumerchat.app.call.model.CallSession session = new com.prosumerchat.app.call.model.CallSession();
        session.setCallId(callId);
        String channel = data.get("channelName");
        session.setChannelName(channel != null && !channel.isEmpty()
                ? channel
                : com.prosumerchat.app.call.model.CallSession.buildChannelName(callId));
        String chatId = data.get("chatId");
        session.setChatId(chatId != null ? chatId : "");
        session.setCallerId(callerId);
        String callerName = data.get("callerName");
        session.setCallerName(callerName != null ? callerName : "");
        session.setCallerAvatarUrl(data.get("callerAvatarUrl"));
        session.setCalleeId(calleeId);
        session.setType(com.prosumerchat.app.call.model.CallType.normalize(data.get("callType")));
        session.setStatus(com.prosumerchat.app.call.model.CallStatus.RINGING);
        session.setCreatedAtMs(createdAtMs);
        com.prosumerchat.app.call.IncomingCallHandler.handleIncomingCall(getApplicationContext(), session);
    }
}
