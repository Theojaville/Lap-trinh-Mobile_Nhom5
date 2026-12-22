package com.prosumerchat.app.call;

import android.util.Log;

import androidx.annotation.NonNull;

import com.prosumerchat.app.notification.PushApiClient;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * CallPushNotifier — Gọi Vercel API ({@code POST /api/call-notify}) để bắn FCM ưu tiên cao
 * đánh thức máy nhận khi app tắt hoặc tắt chuông khi cuộc gọi kết thúc.
 */
public final class CallPushNotifier {

    private static final String TAG = "CallPushNotifier";

    private CallPushNotifier() {
    }

    public static void notifyIncomingCall(@NonNull String callId) {
        sendEvent(callId, "INCOMING_CALL");
    }

    public static void notifyCallCancelled(@NonNull String callId) {
        sendEvent(callId, "CALL_CANCELLED");
    }

    private static void sendEvent(@NonNull String callId, @NonNull String event) {
        if (callId.isEmpty()) {
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("callId", callId);
            body.put("event", event);
            PushApiClient.postAuthorized("/api/call-notify", body);
        } catch (JSONException e) {
            Log.w(TAG, "call-notify " + event + " body failed", e);
        }
    }
}
