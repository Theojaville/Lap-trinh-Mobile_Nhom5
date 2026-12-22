package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource;
import com.prosumerchat.app.security.LinkedDevicePolicy;
import com.prosumerchat.app.security.SecurePreferencesManager;

import java.util.ArrayList;
import java.util.List;

/**
 * LinkedDevicesRepository — Đọc danh sách phiên đăng nhập (/users/{uid}/sessions) và
 * đăng xuất từ xa bằng cách đặt {@code isRevoked = true}. Máy bị thu hồi tự về màn đăng nhập
 * nhờ {@link com.prosumerchat.app.security.SessionManager}.
 */
public final class LinkedDevicesRepository {

    private static final String TAG = "LinkedDevicesRepo";

    public interface DevicesListener {
        void onDevices(@NonNull List<LinkedDevicePolicy.LinkedDevice> devices);

        void onError(@NonNull Exception error);
    }

    public interface ResultCallback {
        void onSuccess();

        void onError(@NonNull Exception error);
    }

    private final SecurePreferencesManager prefs;

    public LinkedDevicesRepository(@NonNull Context context) {
        prefs = SecurePreferencesManager.getInstance(context.getApplicationContext());
    }

    @Nullable
    public ListenerRegistration listen(@NonNull DevicesListener listener) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            listener.onError(new IllegalStateException("Not signed in"));
            return null;
        }
        String currentSessionId = prefs.getCurrentSessionId();
        return FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .collection(FirebaseAuthDataSource.COL_SESSIONS)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "listen sessions failed", error);
                        listener.onError(error);
                        return;
                    }
                    List<LinkedDevicePolicy.LinkedDevice> raw = new ArrayList<>();
                    if (snapshot != null) {
                        for (DocumentSnapshot doc : snapshot.getDocuments()) {
                            raw.add(toDevice(doc, currentSessionId));
                        }
                    }
                    listener.onDevices(LinkedDevicePolicy.sortForDisplay(raw));
                });
    }

    public void revoke(@NonNull String sessionId, @NonNull ResultCallback callback) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String currentSessionId = prefs.getCurrentSessionId();
        if (user == null || sessionId.equals(currentSessionId)) {
            callback.onError(new IllegalStateException("Cannot revoke this session"));
            return;
        }
        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .collection(FirebaseAuthDataSource.COL_SESSIONS)
                .document(sessionId)
                .update("isRevoked", true, "fcmToken", "")
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onError);
    }

    public void revokeAllOthers(@NonNull List<LinkedDevicePolicy.LinkedDevice> devices,
                                @NonNull ResultCallback callback) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            callback.onError(new IllegalStateException("Not signed in"));
            return;
        }
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        WriteBatch batch = db.batch();
        int count = 0;
        for (LinkedDevicePolicy.LinkedDevice d : devices) {
            if (!LinkedDevicePolicy.canRevoke(d)) {
                continue;
            }
            batch.update(db.collection(FirebaseAuthDataSource.COL_USERS)
                            .document(user.getUid())
                            .collection(FirebaseAuthDataSource.COL_SESSIONS)
                            .document(d.sessionId),
                    "isRevoked", true, "fcmToken", "");
            count++;
        }
        if (count == 0) {
            callback.onSuccess();
            return;
        }
        batch.commit()
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onError);
    }

    @NonNull
    private static LinkedDevicePolicy.LinkedDevice toDevice(@NonNull DocumentSnapshot doc,
                                                           @Nullable String currentSessionId) {
        Timestamp lastActive = doc.getTimestamp("lastActiveAt");
        if (lastActive == null) {
            lastActive = doc.getTimestamp("createdAt");
        }
        return new LinkedDevicePolicy.LinkedDevice(
                doc.getId(),
                doc.getString("deviceName"),
                doc.getString("osVersion"),
                lastActive != null ? lastActive.toDate().getTime() : 0L,
                Boolean.TRUE.equals(doc.getBoolean("isRevoked")),
                doc.getId().equals(currentSessionId)
        );
    }
}
