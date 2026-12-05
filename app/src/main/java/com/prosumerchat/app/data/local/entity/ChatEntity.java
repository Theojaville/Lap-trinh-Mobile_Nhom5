package com.prosumerchat.app.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * Thực thể ChatEntity chuẩn theo SRS mục 4.3 (dùng chung với Dev A, B, C).
 * Dev D sử dụng isWorkTab (Lớp 1 pin cache) và isSecureMode (FLAG_SECURE + ẩn preview thông báo).
 */
@Entity(tableName = "chats")
public class ChatEntity {
    @PrimaryKey
    @NonNull
    public String chatId;

    @NonNull
    public String type; // DIRECT | GROUP | SAVED

    @Nullable
    public String title;

    @Nullable
    public String avatarUrl;

    @Nullable
    public String lastMessageContent;

    @Nullable
    public String lastMessageSenderName;

    public long lastMessageTime;
    public int unreadCount;
    public boolean isPinned;
    public boolean isMuted;
    public boolean isArchived;
    public boolean isWorkTab;
    public boolean isSecureMode;
    public boolean isAnnouncementOnly;
    public long updatedAt;

    public ChatEntity(@NonNull String chatId, @NonNull String type) {
        this.chatId = chatId;
        this.type = type;
    }
}
