package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * PinnedMessageEntity — Tin nhắn được ghim trong hội thoại nhóm (FR-04.02, tối đa 5 tin).
 * Khóa kép: (chat_id, message_id).
 */
@Entity(
        tableName = "pinned_messages",
        primaryKeys = {"chat_id", "message_id"},
        indices = {
                @Index(value = {"chat_id", "pinned_at"})
        }
)
public class PinnedMessageEntity {

    @NonNull
    @ColumnInfo(name = "chat_id")
    private String chatId;

    @NonNull
    @ColumnInfo(name = "message_id")
    private String messageId;

    @NonNull
    @ColumnInfo(name = "content_preview")
    private String contentPreview;

    @NonNull
    @ColumnInfo(name = "pinned_by")
    private String pinnedBy;

    @ColumnInfo(name = "pinned_at")
    private long pinnedAt;

    public PinnedMessageEntity(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull String contentPreview,
            @NonNull String pinnedBy,
            long pinnedAt
    ) {
        this.chatId = chatId;
        this.messageId = messageId;
        this.contentPreview = contentPreview;
        this.pinnedBy = pinnedBy;
        this.pinnedAt = pinnedAt;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    @NonNull
    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(@NonNull String messageId) {
        this.messageId = messageId;
    }

    @NonNull
    public String getContentPreview() {
        return contentPreview;
    }

    public void setContentPreview(@NonNull String contentPreview) {
        this.contentPreview = contentPreview;
    }

    @NonNull
    public String getPinnedBy() {
        return pinnedBy;
    }

    public void setPinnedBy(@NonNull String pinnedBy) {
        this.pinnedBy = pinnedBy;
    }

    public long getPinnedAt() {
        return pinnedAt;
    }

    public void setPinnedAt(long pinnedAt) {
        this.pinnedAt = pinnedAt;
    }
}
