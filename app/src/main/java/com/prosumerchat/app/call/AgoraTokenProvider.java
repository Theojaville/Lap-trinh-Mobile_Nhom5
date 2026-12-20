package com.prosumerchat.app.call;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.util.AppExecutors;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * AgoraTokenProvider — Lấy Agora RTC Token động từ Vercel API ({@code POST /api/agora-token}).
 *
 * Nếu {@code CALL_SERVER_BASE_URL} chưa cấu hình trong {@code local.properties} và
 * {@code AGORA_USE_TOKEN_SERVER=false}, trả về {@code null} (Testing mode).
 */
public final class AgoraTokenProvider {

    private static final String TAG = "AgoraTokenProvider";
    private static final int TIMEOUT_MS = 10_000;

    public interface TokenCallback {
        void onTokenReady(@Nullable String token);
        void onError(@NonNull Exception e);
    }

    private AgoraTokenProvider() {
    }

    public static void fetchToken(@NonNull String callId,
                                  @NonNull String channelName,
                                  @NonNull TokenCallback callback) {
        String baseUrl = BuildConfig.CALL_SERVER_BASE_URL != null
                ? BuildConfig.CALL_SERVER_BASE_URL.trim()
                : "";
        if (baseUrl.isEmpty()) {
            if (!BuildConfig.AGORA_USE_TOKEN_SERVER) {
                callback.onTokenReady(null);
            } else {
                callback.onError(new IllegalStateException("CALL_SERVER_BASE_URL is not configured"));
            }
            return;
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            callback.onError(new IllegalStateException("User not signed in"));
            return;
        }

        user.getIdToken(false)
                .addOnSuccessListener(tokenResult -> {
                    String idToken = tokenResult != null ? tokenResult.getToken() : null;
                    if (idToken == null || idToken.isEmpty()) {
                        callback.onError(new IllegalStateException("Empty Firebase ID token"));
                        return;
                    }
                    requestTokenFromVercel(baseUrl, idToken, callId, callback);
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Failed to get Firebase ID token", e);
                    callback.onError(e);
                });
    }

    private static void requestTokenFromVercel(@NonNull String baseUrl,
                                               @NonNull String idToken,
                                               @NonNull String callId,
                                               @NonNull TokenCallback callback) {
        AppExecutors.getInstance().networkIO().execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(baseUrl + "/api/agora-token");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(TIMEOUT_MS);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("Authorization", "Bearer " + idToken);

                JSONObject body = new JSONObject();
                body.put("callId", callId);
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }

                int code = conn.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                        ? conn.getInputStream()
                        : conn.getErrorStream();
                String responseText = readAll(stream);
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("Token server HTTP " + code + ": " + responseText);
                }
                JSONObject json = new JSONObject(responseText);
                String rtcToken = json.optString("token", "");
                if (rtcToken.isEmpty()) {
                    throw new IllegalStateException("Empty RTC token from Vercel");
                }
                AppExecutors.getInstance().mainThread().execute(() -> callback.onTokenReady(rtcToken));
            } catch (Exception e) {
                Log.w(TAG, "fetchToken failed for call=" + callId, e);
                AppExecutors.getInstance().mainThread().execute(() -> callback.onError(e));
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    @NonNull
    private static String readAll(@Nullable InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }
        return sb.toString();
    }
}
