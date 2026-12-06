package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * PublicProfilePolicy — Quy tắc nghiệp vụ thuần Java cho màn hình Hồ sơ người khác (FR-02.03)
 * và kiểm tra quyền riêng tư hiển thị Avatar / Trạng thái hoạt động (FR-07.04).
 *
 * Không phụ thuộc Android/Firebase runtime để chạy JVM Unit Test trực tiếp.
 * Phụ trách: Dev B (Friends & Search).
 */
public final class PublicProfilePolicy {

    public static final int MAX_NICKNAME_LENGTH = 50;
    public static final int MAX_REPORT_DETAILS_LENGTH = 500;

    private PublicProfilePolicy() {
        // Utility class
    }

    /**
     * Chuẩn hóa biệt danh nhập vào: cắt khoảng trắng 2 đầu, giới hạn tối đa 50 ký tự.
     * Trả về chuỗi rỗng nếu null/blank (dùng để xóa biệt danh).
     */
    @NonNull
    public static String normalizeNickname(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.length() > MAX_NICKNAME_LENGTH) {
            return trimmed.substring(0, MAX_NICKNAME_LENGTH).trim();
        }
        return trimmed;
    }

    /**
     * Xác định tên hiển thị chính trên PublicProfileActivity:
     * ưu tiên Biệt danh (nếu có) -> Tên hiển thị -> @username -> uid.
     */
    @NonNull
    public static String resolvePrimaryTitle(
            @Nullable String displayName,
            @Nullable String nickname,
            @Nullable String username,
            @NonNull String fallbackUid
    ) {
        String cleanNickname = normalizeNickname(nickname);
        if (!cleanNickname.isEmpty()) {
            return cleanNickname;
        }
        if (displayName != null && !displayName.trim().isEmpty()) {
            return displayName.trim();
        }
        if (username != null && !username.trim().isEmpty()) {
            String cleanUsername = username.trim();
            return cleanUsername.startsWith("@") ? cleanUsername : ("@" + cleanUsername);
        }
        return fallbackUid;
    }

    /**
     * Trả về true nếu người dùng đã đặt biệt danh khác với tên gốc (để hiển thị tên gốc ở dòng phụ).
     */
    public static boolean shouldShowOriginalNameSubtitle(
            @Nullable String displayName,
            @Nullable String nickname
    ) {
        String cleanNickname = normalizeNickname(nickname);
        if (cleanNickname.isEmpty()) {
            return false;
        }
        if (displayName == null || displayName.trim().isEmpty()) {
            return false;
        }
        return !cleanNickname.equalsIgnoreCase(displayName.trim());
    }

    /**
     * Chuẩn hóa chuỗi quyền riêng tư (FR-07.04) về 1 trong 3 giá trị:
     * EVERYONE | FRIENDS | NOBODY. Mặc định EVERYONE nếu thiếu/không hợp lệ.
     */
    @NonNull
    public static String normalizePrivacyLevel(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (PublicProfileModel.PRIVACY_NOBODY.equals(upper) || "NONE".equals(upper)) {
            return PublicProfileModel.PRIVACY_NOBODY;
        }
        if (PublicProfileModel.PRIVACY_FRIENDS.equals(upper) || "CONTACTS".equals(upper)) {
            return PublicProfileModel.PRIVACY_FRIENDS;
        }
        return PublicProfileModel.PRIVACY_EVERYONE;
    }

    /**
     * Kiểm tra người xem hiện tại có được phép thấy thông tin (Avatar / Trạng thái online)
     * theo cài đặt quyền riêng tư (FR-07.04) hay không.
     */
    public static boolean canViewByPrivacy(@Nullable String visibility, boolean isFriend) {
        String normalized = normalizePrivacyLevel(visibility);
        if (PublicProfileModel.PRIVACY_NOBODY.equals(normalized)) {
            return false;
        }
        if (PublicProfileModel.PRIVACY_FRIENDS.equals(normalized)) {
            return isFriend;
        }
        return true;
    }

    /**
     * Kiểm tra lý do báo cáo hợp lệ (không rỗng, tối đa 500 ký tự).
     */
    public static boolean isValidReportReason(@Nullable String reason) {
        if (reason == null) {
            return false;
        }
        String trimmed = reason.trim();
        return !trimmed.isEmpty() && trimmed.length() <= MAX_REPORT_DETAILS_LENGTH;
    }

    /**
     * Chuẩn hóa mô tả chi tiết báo cáo (cắt tối đa 500 ký tự).
     */
    @NonNull
    public static String sanitizeReportDetails(@Nullable String details) {
        if (details == null) {
            return "";
        }
        String trimmed = details.trim();
        if (trimmed.length() > MAX_REPORT_DETAILS_LENGTH) {
            return trimmed.substring(0, MAX_REPORT_DETAILS_LENGTH);
        }
        return trimmed;
    }

    /**
     * Tạo chatId đối xứng cho hội thoại 1-1 (minUid_maxUid).
     */
    @NonNull
    public static String buildDirectChatId(@NonNull String uidA, @NonNull String uidB) {
        return FriendshipMapper.buildPairId(uidA, uidB);
    }
}
