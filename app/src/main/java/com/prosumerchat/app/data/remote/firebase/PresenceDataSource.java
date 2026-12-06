package com.prosumerchat.app.data.remote.firebase;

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

    /**
     * Gắn listener vào {@code .info/connected} để tự động đăng ký {@code onDisconnect()}
     * trước khi ghi trạng thái Online vào {@code /presence/{uid}}.
     */
    @Nullable
    public Registration bindLocalPresence(@NonNull String uid) {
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
                Map<String, Object> offlinePayload =
                        PresenceTypingPolicy.buildOfflinePayload(ServerValue.TIMESTAMP);
                Map<String, Object> onlinePayload =
                        PresenceTypingPolicy.buildOnlinePayload(ServerValue.TIMESTAMP);

                userPresenceRef.onDisconnect()
                        .setValue(offlinePayload)
                        .addOnSuccessListener(unused -> userPresenceRef.setValue(onlinePayload))
                        .addOnFailureListener(e -> Log.w(TAG, "Không thể đăng ký onDisconnect presence", e));
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "Presence .info/connected listener bị hủy: " + error.getMessage());
            }
        };

        connectedRef.addValueEventListener(connectedListener);
        return () -> connectedRef.removeEventListener(connectedListener);
    }

    /**
     * Chủ động đánh dấu người dùng chuyển sang Offline (khi app vào nền hoặc đăng xuất).
     */
    public void setOffline(@NonNull String uid) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            return;
        }
        DatabaseReference userPresenceRef = db.getReference(PresenceTypingPolicy.PATH_PRESENCE).child(uid);
        userPresenceRef.onDisconnect().cancel();
        userPresenceRef.setValue(PresenceTypingPolicy.buildOfflinePayload(ServerValue.TIMESTAMP))
                .addOnFailureListener(e -> Log.w(TAG, "Không thể cập nhật trạng thái offline", e));
    }

    /**
     * Lắng nghe realtime trạng thái Online / Last seen của một người dùng bất kỳ tại {@code /presence/{targetUid}}.
     */
    @Nullable
    public Registration observeUserPresence(
            @NonNull String targetUid,
            @NonNull PresenceListener listener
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
            }
        };

        ref.addValueEventListener(valueListener);
        return () -> ref.removeEventListener(valueListener);
    }
}
