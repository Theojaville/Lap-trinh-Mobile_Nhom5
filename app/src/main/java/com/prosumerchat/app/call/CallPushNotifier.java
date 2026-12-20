package com.prosumerchat.app.call;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.util.AppExecutors;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * CallPushNotifier — Gọi Vercel API ({@code POST /api/call-notify}) để bắn FCM ưu tiên cao
 * đánh thức máy nhận khi app tắt hoặc tắt chuông khi cuộc gọi kết thúc.
 */
public final class CallPushNotifier {

    private static final String TAG = "CallPushNotifier";
    private static final int TIMEOUT_MS = 8_000;

    private CallPushNotifier() {
    }

    public static void notifyIncomingCall(@NonNull String callId) {
        sendEvent(callId, "INCOMING_CALL");
    }

    public static void notifyCallCancelled(@NonNull String callId) {
        sendEvent(callId, "CALL_CANCELLED");
    }

    private static void sendEvent(@NonNull String callId, @NonNull String event) {
        String baseUrl = BuildConfig.CALL_SERVER_BASE_URL != null
                ? BuildConfig.CALL_SERVER_BASE_URL.trim()
                : "";
        if (baseUrl.isEmpty() || callId.isEmpty()) {
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        user.getIdToken(false).addOnSuccessListener(result -> {
            String idToken = result != null ? result.getToken() : null;
            if (idToken == null || idToken.isEmpty()) {
                return;
            }
            AppExecutors.getInstance().networkIO().execute(() -> {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(baseUrl + "/api/call-notify");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(TIMEOUT_MS);
                    conn.setReadTimeout(TIMEOUT_MS);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    conn.setRequestProperty("Authorization", "Bearer " + idToken);

                    JSONObject body = new JSONObject();
                    body.put("callId", callId);
                    body.put("event", event);
                    byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(bytes);
                    }
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        Log.w(TAG, "call-notify " + event + " returned HTTP " + code);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "call-notify " + event + " failed for call=" + callId, e);
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            });
        });
    }
}
