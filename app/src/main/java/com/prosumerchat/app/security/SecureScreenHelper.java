package com.prosumerchat.app.security;

import android.app.Activity;
import android.view.WindowManager;

import androidx.annotation.NonNull;

/**
 * Điều khiển cờ WindowManager.LayoutParams.FLAG_SECURE (SRS FR-07.03):
 * - Chặn chụp ảnh màn hình (Screenshot).
 * - Chặn quay video màn hình (Screen Recording).
 * - Làm mờ/ẩn nội dung xem trước trong danh sách Recent Apps.
 * Gỡ cờ ngay khi người dùng rời khỏi hội thoại bảo mật.
 */
public final class SecureScreenHelper {
    private SecureScreenHelper() {
    }

    public static void applySecureMode(@NonNull Activity activity, boolean enableSecureMode) {
        if (enableSecureMode) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }
}
