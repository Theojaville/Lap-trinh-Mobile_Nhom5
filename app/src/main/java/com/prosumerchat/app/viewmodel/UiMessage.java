package com.prosumerchat.app.viewmodel;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupDataSource;
import com.google.firebase.firestore.FirebaseFirestoreException;

/**
 * UiMessage — Đối tượng gói thông báo UI (Snackbar / lỗi) hỗ trợ đa ngôn ngữ VI/EN
 * bằng @StringRes kèm tham số định dạng hoặc ánh xạ mã lỗi nghiệp vụ từ DataSource.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public final class UiMessage {

    @StringRes
    private final int resId;

    @Nullable
    private final Object[] formatArgs;

    @Nullable
    private final String rawText;

    private UiMessage(@StringRes int resId, @Nullable Object[] formatArgs, @Nullable String rawText) {
        this.resId = resId;
        this.formatArgs = formatArgs;
        this.rawText = rawText;
    }

    @NonNull
    public static UiMessage of(@StringRes int resId, @NonNull Object... formatArgs) {
        return new UiMessage(resId, formatArgs.length > 0 ? formatArgs : null, null);
    }

    @NonNull
    public static UiMessage raw(@NonNull String text) {
        return new UiMessage(0, null, text);
    }

    /**
     * Ánh xạ lỗi từ FriendDataSource / FriendRepository sang thông báo song ngữ VI/EN.
     */
    @NonNull
    public static UiMessage fromError(@Nullable Throwable error, @StringRes int fallbackResId) {
        // Lỗi hạ tầng Firestore: không được rơi xuống thông báo nghiệp vụ mặc định (vd "chưa là bạn bè")
        if (error instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException.Code firestoreCode = ((FirebaseFirestoreException) error).getCode();
            if (firestoreCode == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return of(R.string.friends_error_not_authorized);
            }
            if (firestoreCode == FirebaseFirestoreException.Code.UNAVAILABLE) {
                return of(R.string.error_network);
            }
        }
        String code = error != null ? error.getMessage() : null;
        if (code != null) {
            switch (code) {
                case FriendDataSource.ERR_FIREBASE_UNCONFIGURED:
                    return of(R.string.friends_error_firebase_unconfigured);
                case FriendDataSource.ERR_SIGN_IN_REQUIRED:
                    return of(R.string.friends_error_sign_in_required);
                case FriendDataSource.ERR_SELF_REQUEST:
                    return of(R.string.friends_error_cannot_add_self);
                case FriendDataSource.ERR_USER_BLOCKED:
                    return of(R.string.friends_error_user_blocked);
                case FriendDataSource.ERR_REQUEST_NOT_FOUND:
                    return of(R.string.friends_error_request_missing);
                case FriendDataSource.ERR_NOT_AUTHORIZED:
                    return of(R.string.friends_error_not_authorized);
                case FriendDataSource.ERR_EMAIL_NOT_VERIFIED:
                    return of(R.string.friends_error_email_not_verified);
                case FriendDataSource.ERR_NOT_FRIENDS:
                    return of(R.string.public_profile_message_friends_only);
                case GroupDataSource.ERR_PIN_LIMIT_REACHED:
                    return of(R.string.group_error_pin_limit);
                default:
                    break;
            }
        }
        return of(fallbackResId);
    }

    @StringRes
    int getResIdForTest() {
        return resId;
    }

    @NonNull
    public String resolve(@NonNull Context context) {
        if (resId != 0) {
            if (formatArgs != null && formatArgs.length > 0) {
                return context.getString(resId, formatArgs);
            }
            return context.getString(resId);
        }
        return rawText != null ? rawText : "";
    }
}
