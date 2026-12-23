package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * ChatEntity — Đại diện một cuộc hội thoại (1-1, Nhóm hoặc Kho lưu trữ cá nhân).
 *
 * Ánh xạ với tài liệu SRS v2.4 (mục 4.3 và FR-03.01):
 * - chatId: Khóa chính (PK), khớp với Firestore document ID (/chats/{chatId})
 * - type: DIRECT (1-1), GROUP (nhóm), SAVED (kho lưu trữ cá nhân)
 * - Focus Tabs: isWorkTab để phân loại tab [Công việc] / [Tất cả]
 * - Thao tác ngữ cảnh: isPinned, isMuted, isArchived
 * - Chế độ bảo mật: isSecureMode (bảo vệ màn hình FLAG_SECURE)
 * - Quản trị: isAnnouncementOnly (chỉ Admin gửi tin)
 */
@Entity(tableName = "chats")
public class ChatEntity {

    @PrimaryKey
    @NonNull
    private String chatId;

    private String type; // DIRECT | GROUP | SAVED
    private String title;
    private String avatarUrl;
    private String lastMessagePreview;
    private String lastMessageSenderName;
    private long lastMessageTimestamp;
    private int unreadCount;
    private boolean isPinned;
    private boolean isMuted;
    private long mutedUntil;
    private boolean isArchived;
    private boolean isWorkTab;
    private boolean isSecureMode;
    private boolean isNoForward;
    /** Thẻ 7: OWNER bật "Chỉ quản trị viên được giao việc". */
    private boolean adminOnlyTasks;
    private boolean isAnnouncementOnly;
    private long updatedAt;

    public ChatEntity() {
        this.chatId = "";
    }

    public ChatEntity(@NonNull String chatId, String type, String title, String avatarUrl,
                      String lastMessagePreview, String lastMessageSenderName,
                      long lastMessageTimestamp, int unreadCount, boolean isPinned,
                      boolean isMuted, boolean isArchived, boolean isWorkTab,
                      boolean isSecureMode, boolean isAnnouncementOnly, long updatedAt) {
        this.chatId = chatId;
        this.type = type;
        this.title = title;
        this.avatarUrl = avatarUrl;
        this.lastMessagePreview = lastMessagePreview;
        this.lastMessageSenderName = lastMessageSenderName;
        this.lastMessageTimestamp = lastMessageTimestamp;
        this.unreadCount = unreadCount;
        this.isPinned = isPinned;
        this.isMuted = isMuted;
        this.mutedUntil = 0L;
        this.isArchived = isArchived;
        this.isWorkTab = isWorkTab;
        this.isSecureMode = isSecureMode;
        this.isAnnouncementOnly = isAnnouncementOnly;
        this.updatedAt = updatedAt;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    public String getLastMessagePreview() {
        return lastMessagePreview;
    }

    public void setLastMessagePreview(String lastMessagePreview) {
        this.lastMessagePreview = lastMessagePreview;
    }

    public String getLastMessageSenderName() {
        return lastMessageSenderName;
    }

    public void setLastMessageSenderName(String lastMessageSenderName) {
        this.lastMessageSenderName = lastMessageSenderName;
    }

    public long getLastMessageTimestamp() {
        return lastMessageTimestamp;
    }

    public void setLastMessageTimestamp(long lastMessageTimestamp) {
        this.lastMessageTimestamp = lastMessageTimestamp;
    }

    public int getUnreadCount() {
        return unreadCount;
    }

    public void setUnreadCount(int unreadCount) {
        this.unreadCount = unreadCount;
    }

    public boolean isPinned() {
        return isPinned;
    }

    public void setPinned(boolean pinned) {
        isPinned = pinned;
    }

    public boolean isMuted() {
        return isMuted;
    }

    public void setMuted(boolean muted) {
        isMuted = muted;
    }

    public long getMutedUntil() {
        return mutedUntil;
    }

    public void setMutedUntil(long mutedUntil) {
        this.mutedUntil = mutedUntil;
    }

    public String getMuteSchedule() {
        return muteSchedule;
    }

    public void setMuteSchedule(String muteSchedule) {
        this.muteSchedule = muteSchedule;
    }

    public boolean isEffectivelyMuted(long nowMs) {
        return isMuted && (mutedUntil <= 0L || mutedUntil > nowMs);
    }

    public boolean isArchived() {
        return isArchived;
    }

    public void setArchived(boolean archived) {
        isArchived = archived;
    }

    public boolean isWorkTab() {
        return isWorkTab;
    }

    public void setWorkTab(boolean workTab) {
        isWorkTab = workTab;
    }

    public boolean isSecureMode() {
        return isSecureMode;
    }

    public void setSecureMode(boolean secureMode) {
        isSecureMode = secureMode;
    }

    public boolean isNoForward() {
        return isNoForward;
    }

    public void setNoForward(boolean noForward) {
        isNoForward = noForward;
    }

    public boolean isAdminOnlyTasks() {
        return adminOnlyTasks;
    }

    public void setAdminOnlyTasks(boolean adminOnlyTasks) {
        this.adminOnlyTasks = adminOnlyTasks;
    }

    public boolean isAnnouncementOnly() {
        return isAnnouncementOnly;
    }

    public void setAnnouncementOnly(boolean announcementOnly) {
        isAnnouncementOnly = announcementOnly;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
