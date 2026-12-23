package com.prosumerchat.app.security;

import androidx.annotation.Nullable;

/**
 * LocalDataOwnerPolicy — Quy tắc thuần Java đảm bảo dữ liệu Room trên máy
 * không bị lộ giữa hai tài khoản khác nhau khi người dùng tắt "Xoá dữ liệu khi đăng xuất".
 */
public final class LocalDataOwnerPolicy {

    private LocalDataOwnerPolicy() {
    }

    /**
     * Có cần xoá toàn bộ dữ liệu cục bộ trước khi mở màn chính cho tài khoản mới đăng nhập hay không.
     * - Cùng tài khoản: giữ dữ liệu (false).
     * - Khác tài khoản hoặc không rõ chủ dữ liệu cũ: xoá (true).
     */
    public static boolean shouldClearLocalDataOnLogin(@Nullable String previousOwnerUid,
                                                      @Nullable String newLoginUid) {
        if (newLoginUid == null || newLoginUid.trim().isEmpty()) {
            return true;
        }
        if (previousOwnerUid == null || previousOwnerUid.trim().isEmpty()) {
            return true;
        }
        return !previousOwnerUid.trim().equals(newLoginUid.trim());
    }

    /**
     * Quyết định xoá dữ liệu khi đăng xuất theo đúng công tắc cài đặt.
     */
    public static boolean shouldClearLocalDataOnLogout(boolean clearDataOnLogoutEnabled) {
        return clearDataOnLogoutEnabled;
    }
}
