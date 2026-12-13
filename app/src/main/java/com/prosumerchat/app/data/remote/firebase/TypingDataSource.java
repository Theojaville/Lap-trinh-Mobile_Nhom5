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

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TypingDataSource — Tầng Firebase Realtime Database quản lý trạng thái đang nhập tin nhắn
 * tại {@code /typing/{chatId}/{uid}} kèm {@code onDisconnect().removeValue()}.
 *
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public class TypingDataSource {

    private static final String TAG = "TypingDataSource";

    public interface TypingListener {
        void onTypingUsersChanged(@NonNull List<String> activeTypingUids);
    }

    @Nullable
    private FirebaseDatabase database;
    private boolean warnedUnavailable = false;

    public TypingDataSource() {
        // Khởi tạo lazy an toàn qua getDatabaseOrNull()
    }

    public TypingDataSource(@NonNull FirebaseDatabase database) {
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
                    Log.w(TAG, "Firebase Realtime Database chưa được cấu hình cho Typing Indicator.", e);
                }
                return null;
            }
        }
        return database;
    }

    /**
     * Đánh dấu người dùng đang gõ trong phòng chat tại {@code /typing/{chatId}/{uid}}.
     * Đăng ký {@code onDisconnect().removeValue()} trước khi ghi để tự dọn khi rớt mạng.
     */
    public void setTypingActive(@NonNull String chatId, @NonNull String uid) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            return;
        }
        DatabaseReference typingRef = db.getReference(PresenceTypingPolicy.PATH_TYPING)
                .child(chatId)
                .child(uid);

        Map<String, Object> payload = PresenceTypingPolicy.buildTypingPayload(ServerValue.TIMESTAMP);
        typingRef.onDisconnect()
                .removeValue()
                .addOnSuccessListener(unused -> typingRef.setValue(payload))
                .addOnFailureListener(e -> Log.w(TAG, "Không thể ghi trạng thái typing", e));
    }

    /**
     * Xóa trạng thái đang gõ của người dùng tại {@code /typing/{chatId}/{uid}}.
     */
    public void clearTyping(@NonNull String chatId, @NonNull String uid) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            return;
        }
        DatabaseReference typingRef = db.getReference(PresenceTypingPolicy.PATH_TYPING)
                .child(chatId)
                .child(uid);

        typingRef.onDisconnect().cancel();
        typingRef.removeValue()
                .addOnFailureListener(e -> Log.w(TAG, "Không thể xóa trạng thái typing", e));
    }

    /**
     * Lắng nghe realtime danh sách UID đang gõ trong phòng chat {@code /typing/{chatId}},
     * tự động loại trừ {@code excludeUid} và các bản ghi quá hạn.
     */
    @Nullable
    public PresenceDataSource.Registration observeChatTyping(
            @NonNull String chatId,
            @Nullable String excludeUid,
            @NonNull TypingListener listener
    ) {
        FirebaseDatabase db = getDatabaseOrNull();
        if (db == null) {
            listener.onTypingUsersChanged(Collections.emptyList());
            return null;
        }

        DatabaseReference chatTypingRef = db.getReference(PresenceTypingPolicy.PATH_TYPING).child(chatId);
        ValueEventListener valueListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    listener.onTypingUsersChanged(Collections.emptyList());
                    return;
                }

                Map<String, Object> rawMap = new HashMap<>();
                for (DataSnapshot child : snapshot.getChildren()) {
                    if (child.getKey() != null) {
                        rawMap.put(child.getKey(), child.getValue());
                    }
                }
                List<String> activeUids = PresenceTypingPolicy.filterActiveTypingUsers(
                        rawMap, excludeUid, System.currentTimeMillis());
                listener.onTypingUsersChanged(activeUids);
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                Log.w(TAG, "observeChatTyping bị hủy: " + error.getMessage());
            }
        };

        chatTypingRef.addValueEventListener(valueListener);
        return () -> chatTypingRef.removeEventListener(valueListener);
    }
}
