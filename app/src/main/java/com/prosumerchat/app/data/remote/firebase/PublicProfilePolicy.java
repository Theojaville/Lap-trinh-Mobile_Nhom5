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

    public static final class ResolvedDirectIdentity {
        @NonNull
        public final String title;
        @Nullable
        public final String avatarUrl;

        public ResolvedDirectIdentity(@NonNull String title, @Nullable String avatarUrl) {
            this.title = title;
            this.avatarUrl = avatarUrl;
        }
    }

    /**
     * Xác định tên & avatar chuẩn cho hội thoại 1-1 (DIRECT):
     * Không bao giờ dùng trường title/avatarUrl chung của document /chats/{chatId}.
     * Thứ tự ưu tiên: /users/{peerUid} -> Room friends -> memberProfiles[peerUid] -> fallbackChatId.
     * Nếu có biệt danh cục bộ thì ưu tiên làm tên hiển thị; tôn trọng avatarVisibility.
     */
    @NonNull
    public static ResolvedDirectIdentity resolveDirectPeerIdentity(
            @Nullable String localNickname,
            @Nullable String userDocName,
            @Nullable String userDocAvatar,
            @Nullable String userAvatarVisibility,
            @Nullable String friendName,
            @Nullable String friendAvatar,
            @Nullable String memberProfileName,
            @Nullable String memberProfileAvatar,
            boolean isFriend,
            @NonNull String fallbackChatId
    ) {
        String cleanNickname = normalizeNickname(localNickname);
        String resolvedTitle;
        if (!cleanNickname.isEmpty()) {
            resolvedTitle = cleanNickname;
        } else if (userDocName != null && !userDocName.trim().isEmpty()) {
            resolvedTitle = userDocName.trim();
        } else if (friendName != null && !friendName.trim().isEmpty()) {
            resolvedTitle = friendName.trim();
        } else if (memberProfileName != null && !memberProfileName.trim().isEmpty()) {
            resolvedTitle = memberProfileName.trim();
        } else {
            resolvedTitle = fallbackChatId;
        }

        boolean hasUserDoc = userDocName != null || userDocAvatar != null || userAvatarVisibility != null;
        String rawAvatar;
        if (hasUserDoc) {
            // /users/{uid} là nguồn chân lý duy nhất: nếu rỗng thì phải trả null để xóa ảnh cũ sai
            rawAvatar = userDocAvatar;
        } else if (friendName != null || friendAvatar != null) {
            rawAvatar = friendAvatar;
        } else {
            rawAvatar = memberProfileAvatar;
        }

        String normalizedVis = normalizePrivacyLevel(userAvatarVisibility);
        boolean avatarAllowed = PublicProfileModel.PRIVACY_EVERYONE.equals(normalizedVis)
                || (PublicProfileModel.PRIVACY_FRIENDS.equals(normalizedVis) && isFriend);
        String cleanAvatar = (avatarAllowed && rawAvatar != null && !rawAvatar.trim().isEmpty())
                ? rawAvatar.trim()
                : null;

        return new ResolvedDirectIdentity(resolvedTitle, cleanAvatar);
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
     * EVERYONE | FRIENDS | NOBODY.
     * Hỗ trợ cả enum tiếng Anh (EVERYONE/FRIENDS/NOBODY) và nhãn tiếng Việt
     * ("Mọi người" / "Chỉ bạn bè" / "Không ai cả"). Mặc định EVERYONE nếu thiếu/không hợp lệ.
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
        if (PublicProfileModel.PRIVACY_EVERYONE.equals(upper) || "ALL".equals(upper)) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }

        String folded = FriendshipMapper.stripVietnameseDiacritics(raw);
        if ("khong ai ca".equals(folded) || "khong ai".equals(folded)) {
            return PublicProfileModel.PRIVACY_NOBODY;
        }
        if ("chi ban be".equals(folded) || "ban be".equals(folded)) {
            return PublicProfileModel.PRIVACY_FRIENDS;
        }
        if ("moi nguoi".equals(folded)) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }
        return PublicProfileModel.PRIVACY_EVERYONE;
    }

    /**
     * Đọc và chuẩn hóa trường privacy.lastSeen / privacy.lastSeenVisibility từ Map trường privacy của /users/{uid}.
     */
    @NonNull
    public static String extractLastSeenPrivacy(@Nullable java.util.Map<?, ?> privacyMap) {
        if (privacyMap == null) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }
        Object raw = privacyMap.get("lastSeen");
        if (!(raw instanceof String) || ((String) raw).trim().isEmpty()) {
            raw = privacyMap.get("lastSeenVisibility");
        }
        return normalizePrivacyLevel(raw instanceof String ? (String) raw : null);
    }

    /**
     * Đọc và chuẩn hóa trường privacy.avatarVisibility / privacy.avatar từ Map trường privacy của /users/{uid}.
     */
    @NonNull
    public static String extractAvatarPrivacy(@Nullable java.util.Map<?, ?> privacyMap) {
        if (privacyMap == null) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }
        Object raw = privacyMap.get("avatarVisibility");
        if (!(raw instanceof String) || ((String) raw).trim().isEmpty()) {
            raw = privacyMap.get("avatar");
        }
        return normalizePrivacyLevel(raw instanceof String ? (String) raw : null);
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
     * Trả về avatarUrl hợp lệ nếu người xem được phép nhìn thấy theo privacy.avatarVisibility.
     */
    @Nullable
    public static String resolveVisibleAvatarUrl(@Nullable String rawAvatarUrl,
                                                 @Nullable String avatarVisibility,
                                                 boolean isFriend) {
        if (rawAvatarUrl == null || rawAvatarUrl.trim().isEmpty()) {
            return null;
        }
        return canViewByPrivacy(avatarVisibility, isFriend) ? rawAvatarUrl.trim() : null;
    }

    /**
     * Hàm dùng chung cho FriendAdapter, ChatListAdapter, ChatDetailFragment và PublicProfileActivity
     * kiểm tra quyền xem trạng thái Online / Last seen theo quy tắc đối xứng FR-07.04:
     * - Nếu bản thân người xem đặt privacy.lastSeen = NOBODY ("Không ai cả") -> không xem được của bất kỳ ai.
     * - Ngược lại áp dụng mức quyền riêng tư của đối phương (EVERYONE / FRIENDS / NOBODY) theo quan hệ bạn bè.
     */
    public static boolean canViewPresence(
            @Nullable String viewerLastSeenVisibility,
            @Nullable String targetLastSeenVisibility,
            boolean isFriend
    ) {
        if (PublicProfileModel.PRIVACY_NOBODY.equals(normalizePrivacyLevel(viewerLastSeenVisibility))) {
            return false;
        }
        return canViewByPrivacy(targetLastSeenVisibility, isFriend);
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

    /**
     * Trích xuất UID của đối phương từ chatId chuẩn 1-1 (minUid_maxUid).
     * Trả về null nếu chatId không khớp quy ước hoặc không chứa currentUid.
     */
    @Nullable
    public static String extractDirectChatPeerUid(@Nullable String chatId, @Nullable String currentUid) {
        if (chatId == null || currentUid == null) {
            return null;
        }
        String cleanChatId = chatId.trim();
        String cleanMyUid = currentUid.trim();
        if (cleanChatId.isEmpty() || cleanMyUid.isEmpty()) {
            return null;
        }
        if (cleanChatId.startsWith("saved_") || cleanChatId.startsWith("grp_")) {
            return null;
        }
        String prefix = cleanMyUid + "_";
        if (cleanChatId.startsWith(prefix)) {
            String peer = cleanChatId.substring(prefix.length());
            if (!peer.isEmpty() && !peer.equals(cleanMyUid)
                    && buildDirectChatId(cleanMyUid, peer).equals(cleanChatId)) {
                return peer;
            }
        }
        String suffix = "_" + cleanMyUid;
        if (cleanChatId.endsWith(suffix)) {
            String peer = cleanChatId.substring(0, cleanChatId.length() - suffix.length());
            if (!peer.isEmpty() && !peer.equals(cleanMyUid)
                    && buildDirectChatId(cleanMyUid, peer).equals(cleanChatId)) {
                return peer;
            }
        }
        return null;
    }
}
