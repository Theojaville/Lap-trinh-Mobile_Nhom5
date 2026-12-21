package com.prosumerchat.app.call;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.call.policy.CallStatePolicy;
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
 * AgoraTokenProvider — Lấy Agora RTC Token động từ Vercel API ({@code POST /api/agora-token})
 * với retry (tối đa 3 lần, tổng thời gian <= 20s) và tự làm mới Firebase ID token khi gặp 401.
 */
public final class AgoraTokenProvider {

    private static final String TAG = "AgoraTokenProvider";
    private static final int TIMEOUT_MS = 8_000;
    private static final long TOTAL_BUDGET_MS = 20_000L;

    public static final class HttpStatusException extends Exception {
        public final int statusCode;

        public HttpStatusException(int statusCode, @NonNull String message) {
            super(message);
            this.statusCode = statusCode;
        }
    }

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

        long deadlineMs = System.currentTimeMillis() + TOTAL_BUDGET_MS;
        attemptFetchWithAuth(user, baseUrl, callId, false, 0, deadlineMs, callback);
    }

    private static void attemptFetchWithAuth(@NonNull FirebaseUser user,
                                             @NonNull String baseUrl,
                                             @NonNull String callId,
                                             boolean forceRefreshAuth,
                                             int attemptIndex,
                                             long deadlineMs,
                                             @NonNull TokenCallback callback) {
        user.getIdToken(forceRefreshAuth)
                .addOnSuccessListener(tokenResult -> {
                    String idToken = tokenResult != null ? tokenResult.getToken() : null;
                    if (idToken == null || idToken.isEmpty()) {
                        callback.onError(new IllegalStateException("Empty Firebase ID token"));
                        return;
                    }
                    executeHttpAttempt(user, baseUrl, idToken, callId, forceRefreshAuth, attemptIndex, deadlineMs, callback);
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Failed to get Firebase ID token", e);
                    callback.onError(e);
                });
    }

    private static void executeHttpAttempt(@NonNull FirebaseUser user,
                                           @NonNull String baseUrl,
                                           @NonNull String idToken,
                                           @NonNull String callId,
                                           boolean alreadyRefreshedAuth,
                                           int attemptIndex,
                                           long deadlineMs,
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
                    throw new HttpStatusException(code, "Token server HTTP " + code + ": " + responseText);
                }
                JSONObject json = new JSONObject(responseText);
                String rtcToken = json.optString("token", "");
                if (rtcToken.isEmpty()) {
                    throw new IllegalStateException("Empty RTC token from Vercel");
                }
                AppExecutors.getInstance().mainThread().execute(() -> callback.onTokenReady(rtcToken));
            } catch (Exception e) {
                long remainingMs = deadlineMs - System.currentTimeMillis();
                if (e instanceof HttpStatusException) {
                    int code = ((HttpStatusException) e).statusCode;
                    if (CallStatePolicy.shouldRefreshFirebaseTokenOnHttp(code, alreadyRefreshedAuth)
                            && remainingMs > 500L) {
                        Log.w(TAG, "Token server HTTP 401 — refreshing Firebase ID token");
                        AppExecutors.getInstance().mainThread().execute(() ->
                                attemptFetchWithAuth(user, baseUrl, callId, true, attemptIndex, deadlineMs, callback));
                        return;
                    }
                    if (!CallStatePolicy.shouldRetryTokenHttp(code, attemptIndex) || remainingMs <= 500L) {
                        Log.w(TAG, "fetchToken stopped at HTTP " + code + " attempt=" + attemptIndex);
                        AppExecutors.getInstance().mainThread().execute(() -> callback.onError(e));
                        return;
                    }
                } else if (attemptIndex >= CallStatePolicy.MAX_TOKEN_ATTEMPTS - 1 || remainingMs <= 500L) {
                    Log.w(TAG, "fetchToken failed after attempts=" + (attemptIndex + 1), e);
                    AppExecutors.getInstance().mainThread().execute(() -> callback.onError(e));
                    return;
                }

                long delay = Math.min(CallStatePolicy.tokenRetryDelayMs(attemptIndex), Math.max(100L, remainingMs - 200L));
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    AppExecutors.getInstance().mainThread().execute(() -> callback.onError(e));
                    return;
                }
                executeHttpAttempt(user, baseUrl, idToken, callId, alreadyRefreshedAuth, attemptIndex + 1, deadlineMs, callback);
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
