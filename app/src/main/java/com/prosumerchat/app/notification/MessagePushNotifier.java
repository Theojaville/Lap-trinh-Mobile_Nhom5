package com.prosumerchat.app.notification;

import android.util.Log;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.local.room.MessageEntity;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * MessagePushNotifier — Sau khi tin đã lên Firestore, nhờ Vercel ({@code POST /api/message-notify})
 * gửi FCM tới người nhận để họ thấy thông báo cả khi app đang tắt.
 * Server tự đọc tin và phòng chat để kiểm tra; app chỉ gửi chatId + messageId.
 */
public final class MessagePushNotifier {

    private static final String TAG = "MessagePushNotifier";

    private MessagePushNotifier() {
    }

    public static void notifyNewMessage(@NonNull MessageEntity message) {
        if (!MessageNotificationPolicy.shouldRequestPush(
                message.getType(), message.getAlbumId(), message.getAlbumIndex())) {
            return;
        }
        notifyNewMessage(message.getChatId(), message.getMessageId());
    }

    public static void notifyNewMessage(@NonNull String chatId, @NonNull String messageId) {
        if (chatId.isEmpty() || messageId.isEmpty()) {
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("chatId", chatId);
            body.put("messageId", messageId);
            PushApiClient.postAuthorized("/api/message-notify", body);
        } catch (JSONException e) {
            Log.w(TAG, "message-notify body failed", e);
        }
    }
}
