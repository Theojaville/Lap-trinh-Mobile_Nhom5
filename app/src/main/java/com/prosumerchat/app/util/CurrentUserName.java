package com.prosumerchat.app.util;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FirebaseFirestore;
import com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource;

/**
 * Tên hiển thị của người đang đăng nhập, dùng khi gửi tin, tạo nhóm, giao việc và gọi.
 * Không bao giờ trả về email vì tên này được ghi lên Firestore cho người khác thấy.
 */
public final class CurrentUserName {
    private static final String TAG = "CurrentUserName";
    public static final String FALLBACK = "User";

    /** Tên lấy từ hồ sơ, dùng trong lúc tài khoản Auth chưa có displayName. */
    private static volatile String profileUid;
    private static volatile String profileName;

    private CurrentUserName() {
    }

    @NonNull
    public static String get() {
        return get(FALLBACK);
    }

    @NonNull
    public static String get(@NonNull String fallback) {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) {
                return fallback;
            }
            return pick(user.getDisplayName(), user.getUid().equals(profileUid) ? profileName : null, fallback);
        } catch (IllegalStateException e) {
            return fallback; // Firebase chưa khởi tạo (unit test)
        }
    }

    @NonNull
    static String pick(@Nullable String authName, @Nullable String profileName, @NonNull String fallback) {
        if (authName != null && !authName.trim().isEmpty()) {
            return authName.trim();
        }
        if (profileName != null && !profileName.trim().isEmpty()) {
            return profileName.trim();
        }
        return fallback;
    }

    /** Ghi tên vào tài khoản Auth; lỗi mạng thì lần mở app sau {@link #syncFromProfile} thử lại. */
    public static void apply(@NonNull FirebaseUser user, @NonNull String displayName) {
        String name = displayName.trim();
        if (name.isEmpty()) {
            return;
        }
        profileName = name;
        profileUid = user.getUid();
        user.updateProfile(new UserProfileChangeRequest.Builder().setDisplayName(name).build())
                .addOnFailureListener(e -> Log.w(TAG, "updateProfile failed", e));
    }

    /** Tài khoản đăng ký trước đây chưa có tên trong Auth: lấy từ /users/{uid} rồi ghi bù. */
    public static void syncFromProfile(@NonNull FirebaseUser user) {
        if (!TextUtils.isEmpty(user.getDisplayName())) {
            return;
        }
        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .get()
                .addOnSuccessListener(doc -> {
                    String name = doc.getString("displayName");
                    if (name != null && TextUtils.isEmpty(user.getDisplayName())) {
                        apply(user, name);
                    }
                })
                .addOnFailureListener(e -> Log.w(TAG, "load profile name failed", e));
    }
}
