package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.ChatMemberEntity;

import java.util.Locale;

/**
 * GroupRbacPolicy — Quy tắc phân quyền RBAC 3 cấp (OWNER / MODERATOR / MEMBER),
 * Announcement Mode và Ghim tin nhắn cho Phân hệ 4 (FR-04.01, FR-04.02).
 *
 * Thiết kế thuần Java để chạy JVM Unit Test trực tiếp.
 */
public final class GroupRbacPolicy {

    public static final int MIN_OTHER_MEMBERS_FOR_CREATE = 2;
    public static final int MAX_GROUP_TITLE_LENGTH = 60;
    public static final int MAX_PINNED_MESSAGES = 5;
    public static final int MAX_PIN_PREVIEW_LENGTH = 120;

    private GroupRbacPolicy() {
        // Utility class
    }

    @NonNull
    public static String normalizeRole(@Nullable String rawRole) {
        if (rawRole == null || rawRole.trim().isEmpty()) {
            return ChatMemberEntity.ROLE_MEMBER;
        }
        String upper = rawRole.trim().toUpperCase(Locale.ROOT);
        if (ChatMemberEntity.ROLE_OWNER.equals(upper)) {
            return ChatMemberEntity.ROLE_OWNER;
        }
        if (ChatMemberEntity.ROLE_MODERATOR.equals(upper) || "ADMIN".equals(upper)) {
            return ChatMemberEntity.ROLE_MODERATOR;
        }
        return ChatMemberEntity.ROLE_MEMBER;
    }

    @NonNull
    public static String normalizeGroupTitle(@Nullable String rawTitle) {
        if (rawTitle == null) {
            return "";
        }
        String trimmed = rawTitle.trim();
        if (trimmed.length() > MAX_GROUP_TITLE_LENGTH) {
            return trimmed.substring(0, MAX_GROUP_TITLE_LENGTH).trim();
        }
        return trimmed;
    }

    public static boolean isValidGroupTitle(@Nullable String rawTitle) {
        return !normalizeGroupTitle(rawTitle).isEmpty();
    }

    public static boolean canCreateGroup(@Nullable String rawTitle, int selectedOtherMembersCount) {
        return isValidGroupTitle(rawTitle) && selectedOtherMembersCount >= MIN_OTHER_MEMBERS_FOR_CREATE;
    }

    public static boolean isOwner(@Nullable String role) {
        return ChatMemberEntity.ROLE_OWNER.equals(normalizeRole(role));
    }

    public static boolean isOwnerOrModerator(@Nullable String role) {
        String r = normalizeRole(role);
        return ChatMemberEntity.ROLE_OWNER.equals(r) || ChatMemberEntity.ROLE_MODERATOR.equals(r);
    }

    /**
     * FR-04.02: Khi nhóm bật Announcement Mode, chỉ OWNER và MODERATOR được gửi tin nhắn.
     */
    public static boolean canSendMessage(boolean isAnnouncementOnly, @Nullable String role) {
        if (!isAnnouncementOnly) {
            return true;
        }
        return isOwnerOrModerator(role);
    }

    /**
     * FR-04.01: OWNER và MODERATOR được thêm thành viên mới.
     */
    public static boolean canAddMembers(@Nullable String actorRole) {
        return isOwnerOrModerator(actorRole);
    }

    /**
     * FR-04.01:
     * - OWNER được xóa MODERATOR và MEMBER (không tự xóa mình qua luồng kick).
     * - MODERATOR chỉ được xóa MEMBER.
     */
    public static boolean canRemoveMember(
            @Nullable String actorRole,
            @Nullable String targetRole,
            boolean isSameUser
    ) {
        if (isSameUser) {
            return false;
        }
        String actor = normalizeRole(actorRole);
        String target = normalizeRole(targetRole);
        if (ChatMemberEntity.ROLE_OWNER.equals(actor)) {
            return !ChatMemberEntity.ROLE_OWNER.equals(target);
        }
        if (ChatMemberEntity.ROLE_MODERATOR.equals(actor)) {
            return ChatMemberEntity.ROLE_MEMBER.equals(target);
        }
        return false;
    }

    /**
     * Chỉ OWNER được bổ nhiệm / bãi nhiệm MODERATOR.
     */
    public static boolean canAssignModerator(@Nullable String actorRole, @Nullable String targetRole, boolean isSameUser) {
        return !isSameUser && isOwner(actorRole) && !isOwner(targetRole);
    }

    /**
     * Chỉ OWNER được bật / tắt Announcement Mode và đổi tên nhóm.
     */
    public static boolean canToggleAnnouncementMode(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /**
     * Thẻ 2: Chỉ OWNER được bật / tắt Chế độ bảo mật nhóm (FLAG_SECURE + ẩn preview).
     */
    public static boolean canToggleSecureGroup(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /**
     * Thẻ 2: Chỉ OWNER được bật / tắt Chặn sao chép & chuyển tiếp trong nhóm.
     */
    public static boolean canToggleNoForward(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /**
     * Thẻ 2: Khi nhóm bật isNoForward, chỉ OWNER và MODERATOR được sao chép/chuyển tiếp; MEMBER bị chặn.
     */
    public static boolean canCopyOrForward(boolean isNoForward, @Nullable String actorRole) {
        if (!isNoForward) {
            return true;
        }
        return isOwnerOrModerator(actorRole);
    }

    public static boolean canEditGroupInfo(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /**
     * Chỉ OWNER được giải tán nhóm (FR-04.01).
     */
    public static boolean canDisbandGroup(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /**
     * OWNER và MODERATOR được xóa/thu hồi tin nhắn vi phạm trong nhóm (FR-04.01).
     */
    public static boolean canDeleteViolatingMessage(@Nullable String actorRole) {
        return isOwnerOrModerator(actorRole);
    }

    /**
     * FR-04.02: Hội thoại nhóm luôn là văn bản thường (không áp dụng E2EE Phase 2).
     */
    public static boolean isEncryptionAllowed(@Nullable String chatType) {
        return chatType == null || !"GROUP".equalsIgnoreCase(chatType.trim());
    }

    /**
     * Chỉ OWNER được chuyển quyền Trưởng nhóm cho thành viên khác.
     */
    public static boolean canTransferOwnership(@Nullable String actorRole, boolean isSameUser) {
        return !isSameUser && isOwner(actorRole);
    }

    /**
     * FR-04.01: OWNER chỉ được rời nhóm trực tiếp nếu nhóm chỉ còn 1 mình (khi đó giải tán nhóm);
     * nếu còn thành viên khác thì phải chuyển quyền OWNER trước.
     */
    public static boolean canLeaveGroupDirectly(@Nullable String actorRole, int totalMemberCount) {
        if (!isOwner(actorRole)) {
            return true;
        }
        return totalMemberCount <= 1;
    }

    /**
     * FR-04.02: Chỉ OWNER và MODERATOR được ghim / bỏ ghim tin nhắn.
     */
    /**
     * Thẻ 7: ai được giao việc trong nhóm. Mặc định mọi thành viên; nhóm bật chế độ chỉ quản trị viên nhắn
     * hoặc OWNER bật "Chỉ quản trị viên được giao việc" thì chỉ OWNER / MODERATOR.
     */
    public static boolean canAssignTask(@Nullable String actorRole, boolean isAnnouncementOnly, boolean adminOnlyTasks) {
        if (actorRole == null || actorRole.trim().isEmpty()) {
            return false;
        }
        if (isAnnouncementOnly || adminOnlyTasks) {
            return isOwnerOrModerator(actorRole);
        }
        return true;
    }

    /** Thẻ 7: chỉ OWNER bật / tắt công tắc "Chỉ quản trị viên được giao việc". */
    public static boolean canToggleAdminOnlyTasks(@Nullable String actorRole) {
        return isOwner(actorRole);
    }

    /** Thẻ 5: chỉ OWNER và MODERATOR ghim tài liệu trong Kho file nhóm. */
    public static boolean canPinDocument(@Nullable String actorRole) {
        return isOwnerOrModerator(actorRole);
    }

    /** Thẻ 4: chỉ OWNER và MODERATOR xem Nhật ký quản trị. */
    public static boolean canViewAuditLog(@Nullable String actorRole) {
        return isOwnerOrModerator(actorRole);
    }

    public static boolean canPinMessages(@Nullable String actorRole) {
        return isOwnerOrModerator(actorRole);
    }

    public static boolean canPinMore(int currentPinnedCount) {
        return currentPinnedCount < MAX_PINNED_MESSAGES;
    }

    @NonNull
    public static String buildPinPreview(@Nullable String rawContent) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            return "[Tin nhắn]";
        }
        String trimmed = rawContent.trim().replace('\n', ' ');
        if (trimmed.length() > MAX_PIN_PREVIEW_LENGTH) {
            return trimmed.substring(0, MAX_PIN_PREVIEW_LENGTH).trim() + "…";
        }
        return trimmed;
    }
}
