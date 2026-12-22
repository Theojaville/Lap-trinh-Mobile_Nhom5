package com.prosumerchat.app.data.remote.firebase;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ServerValue;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * PresenceDataSource — Tầng Firebase Realtime Database quản lý trạng thái Online / Last seen
 * sử dụng cơ chế chuẩn {@code .info/connected} kết hợp {@code onDisconnect()}.
 *
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public class PresenceDataSource {

    private static final String TAG = "PresenceDataSource";

    /** Handle dùng để hủy lắng nghe RTDB tránh rò rỉ bộ nhớ. */
    public interface Registration {
        void remove();
    }

    public interface PresenceListener {
        void onPresenceChanged(@NonNull PresenceModel presence);
    }

    @Nullable
    private FirebaseDatabase database;
    private boolean warnedUnavailable = false;
    private static final long OFFLINE_FLUSH_TIMEOUT_MS = 800L;
    private long presenceGeneration = 0L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private synchronized long nextGeneration() {
        return ++presenceGeneration;
    }

    private synchronized boolean isCurrentGeneration(long gen) {
        return presenceGeneration == gen;
    }

    public PresenceDataSource() {
        // Khởi tạo lazy an toàn qua getDatabaseOrNull()
    }

    public PresenceDataSource(@NonNull FirebaseDatabase database) {
        this.database = database;
    }

    @Nullable
    private FirebaseDatabase getDatabaseOrNull() {
        if (database == null) {
            try {
                database = FirebaseDatabase.getInstance();
            } catch (Exception e) {
                if (!warnedUnavailable) {
                    warnedUnavailable = true;
                    Log.w(TAG, "Firebase Realtime Database chưa được cấu hình (kiểm tra firebase_url trong google-services.json).", e);
                }
                return null;
            }
        }
        return database;
    }

    public interface PresenceErrorListener {
        void onError(@NonNull String reason);
    }

    @Nullable
    public Registration bindLocalPresence(@NonNull String uid) {
        return bindLocalPresence(uid, null);
    }

    @Nullable
    public Registration bindLocalPresence(@NonNull String uid, @Nullable PresenceErrorListener errorListener) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            return null;
        }

        DatabaseReference connectedRef = db.getReference(PresenceTypingPolicy.PATH_INFO_CONNECTED);
        DatabaseReference userPresenceRef = db.getReference(PresenceTypingPolicy.PATH_PRESENCE).child(uid);

        ValueEventListener connectedListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                Boolean connected = snapshot.getValue(Boolean.class);
                if (!Boolean.TRUE.equals(connected)) {
                    return;
                }

                // Đăng ký onDisconnect TRƯỚC khi set online để tránh race condition khi rớt mạng đột ngột
                long gen = nextGeneration();
                Map<String, Object> offlinePayload =
                        PresenceTypingPolicy.buildOfflinePayload(ServerValue.TIMESTAMP);
                Map<String, Object> onlinePayload =
                        PresenceTypingPolicy.buildOnlinePayload(ServerValue.TIMESTAMP);

                userPresenceRef.onDisconnect()
                        .setValue(offlinePayload)
                        .addOnSuccessListener(unused -> {
                            if (isCurrentGeneration(gen)) {
                                userPresenceRef.setValue(onlinePayload)
                                        .addOnFailureListener(e -> {
                                            Log.w(TAG, "Không thể ghi trạng thái online", e);
                                            if (errorListener != null) {
                                                errorListener.onError(e.getMessage() != null ? e.getMessage() : "write_failed");
                                            }
                                        });
                            }
                        })
                        .addOnFailureListener(e -> {
                            Log.w(TAG, "Không thể đăng ký onDisconnect presence", e);
                            if (errorListener != null) {
                                errorListener.onError(e.getMessage() != null ? e.getMessage() : "ondisconnect_failed");
                            }
                        });
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Presence .info/connected listener bị hủy: " + error.getMessage());
                if (errorListener != null) {
                    errorListener.onError(error.getMessage());
                }
            }
        };

        connectedRef.addValueEventListener(connectedListener);
        return () -> connectedRef.removeEventListener(connectedListener);
    }

    public void writeOnlineNow(@NonNull String uid, @Nullable PresenceErrorListener errorListener) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            return;
        }
        long gen = nextGeneration();
        DatabaseReference userPresenceRef = db.getReference(PresenceTypingPolicy.PATH_PRESENCE).child(uid);
        Map<String, Object> offlinePayload = PresenceTypingPolicy.buildOfflinePayload(ServerValue.TIMESTAMP);
        Map<String, Object> onlinePayload = PresenceTypingPolicy.buildOnlinePayload(ServerValue.TIMESTAMP);
        userPresenceRef.onDisconnect()
                .setValue(offlinePayload)
                .addOnSuccessListener(unused -> {
                    if (isCurrentGeneration(gen)) {
                        userPresenceRef.setValue(onlinePayload)
                                .addOnFailureListener(e -> {
                                    Log.w(TAG, "writeOnlineNow failed", e);
                                    if (errorListener != null) {
                                        errorListener.onError(e.getMessage() != null ? e.getMessage() : "write_failed");
                                    }
                                });
                    }
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "writeOnlineNow onDisconnect failed", e);
                    if (errorListener != null) {
                        errorListener.onError(e.getMessage() != null ? e.getMessage() : "ondisconnect_failed");
                    }
                });
    }

    /**
     * Chủ động đánh dấu người dùng chuyển sang Offline (khi app vào nền hoặc đăng xuất).
     */
    public void setOffline(@NonNull String uid) {
        setOffline(uid, null);
    }

    public void setOffline(@NonNull String uid, @Nullable Runnable onComplete) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            if (onComplete != null) {
                mainHandler.post(onComplete);
            }
            return;
        }
        long gen = nextGeneration();
        AtomicBoolean finished = new AtomicBoolean(false);
        Runnable finishOnce = () -> {
            if (finished.compareAndSet(false, true) && onComplete != null) {
                onComplete.run();
            }
        };
        if (onComplete != null) {
            mainHandler.postDelayed(finishOnce, OFFLINE_FLUSH_TIMEOUT_MS);
        }

        DatabaseReference userPresenceRef = db.getReference(PresenceTypingPolicy.PATH_PRESENCE).child(uid);
        userPresenceRef.setValue(PresenceTypingPolicy.buildOfflinePayload(ServerValue.TIMESTAMP))
                .addOnSuccessListener(unused -> {
                    if (isCurrentGeneration(gen)) {
                        userPresenceRef.onDisconnect().cancel();
                    }
                    mainHandler.post(finishOnce);
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Không thể cập nhật trạng thái offline", e);
                    mainHandler.post(finishOnce);
                });
    }

    /**
     * Lắng nghe realtime trạng thái Online / Last seen của một người dùng bất kỳ tại {@code /presence/{targetUid}}.
     */
    @Nullable
    public Registration observeUserPresence(
            @NonNull String targetUid,
            @NonNull PresenceListener listener
    ) {
        return observeUserPresence(targetUid, listener, null);
    }

    @Nullable
    public Registration observeUserPresence(
            @NonNull String targetUid,
            @NonNull PresenceListener listener,
            @Nullable PresenceErrorListener errorListener
    ) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            listener.onPresenceChanged(PresenceModel.offline(targetUid));
            return null;
        }

        DatabaseReference ref = db.getReference(PresenceTypingPolicy.PATH_PRESENCE).child(targetUid);
        ValueEventListener valueListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    listener.onPresenceChanged(PresenceModel.offline(targetUid));
                    return;
                }
                Map<String, Object> map = new HashMap<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    if (child.getKey() != null) {
                        map.put(child.getKey(), child.getValue());
                    }
                }
                listener.onPresenceChanged(PresenceTypingPolicy.parsePresence(targetUid, map));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "observeUserPresence bị hủy: " + error.getMessage());
                if (errorListener != null) {
                    errorListener.onError(error.getMessage());
                }
            }
        };

        ref.addValueEventListener(valueListener);
        return () -> ref.removeEventListener(valueListener);
    }
}
