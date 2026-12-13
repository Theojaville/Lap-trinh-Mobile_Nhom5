package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;

/**
 * ChatTagCrossRef — Bảng liên kết nhiều-nhiều (many-to-many) giữa cuộc trò chuyện (chats) và nhãn (chat_tags).
 * Một hội thoại có thể gắn nhiều nhãn, và một nhãn có thể áp dụng cho nhiều hội thoại.
 */
@Entity(
        tableName = "chat_tag_cross_ref",
        primaryKeys = {"chatId", "tagId"},
        foreignKeys = {
                @ForeignKey(
                        entity = ChatEntity.class,
                        parentColumns = "chatId",
                        childColumns = "chatId",
                        onDelete = ForeignKey.CASCADE
                ),
                @ForeignKey(
                        entity = ChatTagEntity.class,
                        parentColumns = "tagId",
                        childColumns = "tagId",
                        onDelete = ForeignKey.CASCADE
                )
        },
        indices = {
                @Index(value = {"chatId"}),
                @Index(value = {"tagId"})
        }
)
public class ChatTagCrossRef {

    @NonNull
    private String chatId;

    @NonNull
    private String tagId;

    public ChatTagCrossRef(@NonNull String chatId, @NonNull String tagId) {
        this.chatId = chatId;
        this.tagId = tagId;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    @NonNull
    public String getTagId() {
        return tagId;
    }

    public void setTagId(@NonNull String tagId) {
        this.tagId = tagId;
    }
}
