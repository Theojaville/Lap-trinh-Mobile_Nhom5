package com.prosumerchat.app.notification;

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
 * PushApiClient — Gọi API Vercel ({@code CALL_SERVER_BASE_URL}) kèm Firebase ID Token.
 * Dùng chung cho thông báo cuộc gọi ({@code /api/call-notify}) và tin nhắn ({@code /api/message-notify}).
 * Chạy mạng trên {@code networkIO}, không chặn Main Thread; lỗi chỉ ghi log.
 */
public final class PushApiClient {

    private static final String TAG = "PushApiClient";
    private static final int TIMEOUT_MS = 8_000;

    private PushApiClient() {
    }

    public static boolean isConfigured() {
        return BuildConfig.CALL_SERVER_BASE_URL != null
                && !BuildConfig.CALL_SERVER_BASE_URL.trim().isEmpty();
    }

    public static void postAuthorized(@NonNull String path, @NonNull JSONObject body) {
        if (!isConfigured()) {
            return;
        }
        String baseUrl = BuildConfig.CALL_SERVER_BASE_URL.trim();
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
                    URL url = new URL(baseUrl + path);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(TIMEOUT_MS);
                    conn.setReadTimeout(TIMEOUT_MS);
                    conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                    conn.setRequestProperty("Authorization", "Bearer " + idToken);
                    byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(bytes);
                    }
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        Log.w(TAG, path + " returned HTTP " + code);
                    }
                } catch (Exception e) {
                    Log.w(TAG, path + " failed", e);
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            });
        });
    }
}
