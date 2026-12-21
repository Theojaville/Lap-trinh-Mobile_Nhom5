package com.prosumerchat.app.ui.chatdetail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * MessageActionPolicy — Luật nghiệp vụ thuần Java cho thao tác tin nhắn (Thẻ 1: Copy, Reply, Forward)
 * và sẵn cổng tương thích cho Thẻ 2 (isNoForward qua tham số allowCopyAndForwardInChat).
 */
public final class MessageActionPolicy {

    public static final int MAX_PREVIEW_LENGTH = 100;
    public static final long RECALL_WINDOW_MS = 24L * 60L * 60L * 1000L;

    private MessageActionPolicy() {
    }

    public static boolean canRecall(@Nullable String senderId,
                                    @Nullable String currentUserId,
                                    @Nullable String type,
                                    @Nullable String status,
                                    boolean isRecalled,
                                    long timestampMs,
                                    long nowMs) {
        if (isRecalled || isBlank(currentUserId) || !currentUserId.equals(senderId)) {
            return false;
        }
        if (!isUserMessageType(type) || !isSyncedStatus(status) || timestampMs <= 0L) {
            return false;
        }
        return (nowMs - timestampMs) <= RECALL_WINDOW_MS;
    }

    public static boolean canCopy(@Nullable String type,
                                  @Nullable String content,
                                  boolean isRecalled,
                                  boolean allowCopyAndForwardInChat) {
        if (isRecalled || !allowCopyAndForwardInChat) {
            return false;
        }
        return "TEXT".equals(type) && !isBlank(content);
    }

    public static boolean canReply(@Nullable String type,
                                   @Nullable String status,
                                   boolean isRecalled,
                                   boolean canSendInCurrentChat) {
        if (isRecalled || !canSendInCurrentChat) {
            return false;
        }
        return isSyncedStatus(status) && isUserMessageType(type);
    }

    public static boolean canForward(@Nullable String type,
                                     @Nullable String status,
                                     @Nullable String content,
                                     @Nullable String mediaUrl,
                                     long fileSize,
                                     boolean isRecalled,
                                     boolean allowCopyAndForwardInChat) {
        if (isRecalled || !allowCopyAndForwardInChat || !isSyncedStatus(status)) {
            return false;
        }
        if ("TEXT".equals(type)) {
            return !isBlank(content);
        }
        if ("IMAGE".equals(type) || "VIDEO".equals(type) || "VOICE".equals(type) || "FILE".equals(type)) {
            return isValidCloudinaryUrl(mediaUrl) && fileSize > 0L;
        }
        return false;
    }

    @NonNull
    public static String buildReplyPreview(@Nullable String type,
                                           @Nullable String content,
                                           @Nullable String fileName,
                                           boolean isVietnamese) {
        if ("IMAGE".equals(type)) {
            return isVietnamese ? "Ảnh" : "Photo";
        }
        if ("VIDEO".equals(type)) {
            return "Video";
        }
        if ("VOICE".equals(type)) {
            return isVietnamese ? "Tin nhắn thoại" : "Voice message";
        }
        if ("FILE".equals(type)) {
            String base = isVietnamese ? "Tệp" : "File";
            if (isBlank(fileName)) {
                return base;
            }
            return base + ": " + truncate(normalizeSingleLine(fileName), 60);
        }
        return truncate(normalizeSingleLine(content), MAX_PREVIEW_LENGTH);
    }

    public static boolean isEligibleForwardTarget(@Nullable String candidateChatId,
                                                  @Nullable String sourceChatId,
                                                  @Nullable String chatType,
                                                  boolean isArchived,
                                                  boolean isAnnouncementOnly,
                                                  @Nullable String myRoleInGroup,
                                                  @Nullable String peerFriendshipStatus) {
        if (isBlank(candidateChatId) || candidateChatId.equals(sourceChatId) || isArchived) {
            return false;
        }
        if ("GROUP".equals(chatType)) {
            if (!isAnnouncementOnly) {
                return true;
            }
            return "OWNER".equals(myRoleInGroup)
                    || "MODERATOR".equals(myRoleInGroup)
                    || "ADMIN".equals(myRoleInGroup);
        }
        if ("DIRECT".equals(chatType)) {
            return !"BLOCKED".equals(peerFriendshipStatus)
                    && !"BLOCKED_BY_OTHER".equals(peerFriendshipStatus);
        }
        return "SAVED".equals(chatType);
    }

    private static boolean isSyncedStatus(@Nullable String status) {
        return "SENT".equals(status) || "DELIVERED".equals(status) || "SEEN".equals(status);
    }

    private static boolean isUserMessageType(@Nullable String type) {
        return "TEXT".equals(type)
                || "IMAGE".equals(type)
                || "VIDEO".equals(type)
                || "VOICE".equals(type)
                || "FILE".equals(type);
    }

    private static boolean isValidCloudinaryUrl(@Nullable String url) {
        return url != null && url.startsWith("https://res.cloudinary.com/");
    }

    @NonNull
    static String normalizeSingleLine(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace('\r', ' ').replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    @NonNull
    static String truncate(@NonNull String text, int maxLen) {
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, Math.max(0, maxLen - 1)).trim() + "…";
    }

    private static boolean isBlank(@Nullable String s) {
        return s == null || s.trim().isEmpty();
    }
}
