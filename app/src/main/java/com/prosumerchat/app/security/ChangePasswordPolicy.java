package com.prosumerchat.app.security;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.util.ValidationUtils;

/**
 * ChangePasswordPolicy — Quy tắc thuần Java cho màn Đổi mật khẩu:
 * kiểm tra dữ liệu nhập trước khi gọi Firebase và phân loại mã lỗi trả về.
 */
public final class ChangePasswordPolicy {

    /** Lỗi nhập liệu, kiểm tra theo đúng thứ tự khai báo. */
    public enum InputError {
        NONE,
        CURRENT_EMPTY,
        NEW_INVALID,
        SAME_AS_CURRENT,
        CONFIRM_MISMATCH
    }

    /** Lý do đổi mật khẩu thất bại, dùng làm {@code Resource.errorCode}. */
    public enum FailureReason {
        WRONG_CURRENT_PASSWORD,
        TOO_MANY_REQUESTS,
        NETWORK,
        WEAK_PASSWORD,
        REQUIRES_RECENT_LOGIN,
        NO_PASSWORD_ACCOUNT,
        UNKNOWN
    }

    private ChangePasswordPolicy() {
    }

    @NonNull
    public static InputError validate(@Nullable String currentPassword,
                                      @Nullable String newPassword,
                                      @Nullable String confirmPassword) {
        if (currentPassword == null || currentPassword.isEmpty()) {
            return InputError.CURRENT_EMPTY;
        }
        if (!ValidationUtils.isValidPassword(newPassword)) {
            return InputError.NEW_INVALID;
        }
        if (newPassword.equals(currentPassword)) {
            return InputError.SAME_AS_CURRENT;
        }
        if (!newPassword.equals(confirmPassword)) {
            return InputError.CONFIRM_MISMATCH;
        }
        return InputError.NONE;
    }

    /**
     * @param firebaseErrorCode {@code FirebaseAuthException.getErrorCode()} (có thể null)
     * @param networkError      true nếu lỗi là {@code FirebaseNetworkException}
     */
    @NonNull
    public static FailureReason classifyFirebaseError(@Nullable String firebaseErrorCode,
                                                      boolean networkError) {
        if (networkError) {
            return FailureReason.NETWORK;
        }
        if (firebaseErrorCode == null) {
            return FailureReason.UNKNOWN;
        }
        switch (firebaseErrorCode) {
            case "ERROR_WRONG_PASSWORD":
            case "ERROR_INVALID_CREDENTIAL":
            case "ERROR_INVALID_LOGIN_CREDENTIALS":
                return FailureReason.WRONG_CURRENT_PASSWORD;
            case "ERROR_TOO_MANY_REQUESTS":
                return FailureReason.TOO_MANY_REQUESTS;
            case "ERROR_NETWORK_REQUEST_FAILED":
                return FailureReason.NETWORK;
            case "ERROR_WEAK_PASSWORD":
                return FailureReason.WEAK_PASSWORD;
            case "ERROR_REQUIRES_RECENT_LOGIN":
            case "ERROR_USER_TOKEN_EXPIRED":
                return FailureReason.REQUIRES_RECENT_LOGIN;
            default:
                return FailureReason.UNKNOWN;
        }
    }

    /** Đọc lại lý do từ {@code Resource.errorCode}; mã lạ thì trả UNKNOWN. */
    @NonNull
    public static FailureReason parseReason(@Nullable String errorCode) {
        if (errorCode == null) {
            return FailureReason.UNKNOWN;
        }
        for (FailureReason reason : FailureReason.values()) {
            if (reason.name().equals(errorCode)) {
                return reason;
            }
        }
        return FailureReason.UNKNOWN;
    }
}
