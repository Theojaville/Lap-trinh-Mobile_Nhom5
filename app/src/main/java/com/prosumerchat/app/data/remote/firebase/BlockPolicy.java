package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * BlockPolicy — Quy tắc thuần Java cho chặn/gỡ chặn, khoá khung chat 1-1
 * và nâng cấp trạng thái tin nhắn một chiều (SENT -> DELIVERED -> SEEN).
 */
public final class BlockPolicy {

    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_FRIEND = "FRIEND";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_PENDING_SENT = "PENDING_SENT";
    public static final String STATUS_PENDING_RECEIVED = "PENDING_RECEIVED";
    public static final String STATUS_BLOCKED = "BLOCKED";
    public static final String STATUS_BLOCKED_BY_OTHER = "BLOCKED_BY_OTHER";

    public enum UnblockAction {
        RESTORE_ACCEPTED,
        DELETE_RELATIONSHIP
    }

    public enum ChatBlockUiState {
        NORMAL,
        NOT_FRIENDS,
        BLOCKED_BY_ME,
        BLOCKED_BY_OTHER
    }

    private BlockPolicy() {
    }

    public static boolean shouldRestoreAcceptedOnUnblock(@Nullable String statusBeforeBlock) {
        return STATUS_ACCEPTED.equals(statusBeforeBlock) || STATUS_FRIEND.equals(statusBeforeBlock);
    }

    @NonNull
    public static UnblockAction resolveUnblockAction(@Nullable String statusBeforeBlock) {
        return shouldRestoreAcceptedOnUnblock(statusBeforeBlock)
                ? UnblockAction.RESTORE_ACCEPTED
                : UnblockAction.DELETE_RELATIONSHIP;
    }

    public static boolean isBlockedStatus(@Nullable String relationshipStatus) {
        return STATUS_BLOCKED.equals(relationshipStatus)
                || STATUS_BLOCKED_BY_OTHER.equals(relationshipStatus);
    }

    @NonNull
    public static ChatBlockUiState resolveDirectChatUiState(@Nullable String relationshipStatus) {
        if (STATUS_BLOCKED.equals(relationshipStatus)) {
            return ChatBlockUiState.BLOCKED_BY_ME;
        }
        if (STATUS_BLOCKED_BY_OTHER.equals(relationshipStatus)) {
            return ChatBlockUiState.BLOCKED_BY_OTHER;
        }
        if (STATUS_ACCEPTED.equals(relationshipStatus) || STATUS_FRIEND.equals(relationshipStatus)) {
            return ChatBlockUiState.NORMAL;
        }
        return ChatBlockUiState.NOT_FRIENDS;
    }

    public static int statusRank(@Nullable String status) {
        if ("SEEN".equals(status)) {
            return 3;
        }
        if ("DELIVERED".equals(status)) {
            return 2;
        }
        if ("SENT".equals(status)) {
            return 1;
        }
        return 0;
    }

    /**
     * Chỉ cho phép nâng cấp trạng thái tin nhắn một chiều (SENT -> DELIVERED -> SEEN),
     * không bao giờ lùi từ SEEN về DELIVERED hoặc SENT.
     */
    public static boolean canUpgradeMessageStatus(@Nullable String currentServerStatus,
                                                  @Nullable String targetStatus) {
        return statusRank(targetStatus) > statusRank(currentServerStatus);
    }
}
