package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * HiddenMessageEntity — Danh sách tin nhắn đã được người dùng "Gỡ ở phía tôi" (Đợt 7, Room v11).
 * Tách thành bảng riêng để đồng bộ tin nhắn từ Firestore không ghi đè làm tin hiện lại.
 */
@Entity(
        tableName = "hidden_messages",
        indices = {@Index(value = {"chatId"})}
)
public class HiddenMessageEntity {

    @PrimaryKey
    @NonNull
    private String messageId;

    @NonNull
    private String chatId;

    private long hiddenAt;

    public HiddenMessageEntity(@NonNull String messageId, @NonNull String chatId, long hiddenAt) {
        this.messageId = messageId;
        this.chatId = chatId;
        this.hiddenAt = hiddenAt;
    }

    @NonNull
    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(@NonNull String messageId) {
        this.messageId = messageId;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    public long getHiddenAt() {
        return hiddenAt;
    }

    public void setHiddenAt(long hiddenAt) {
        this.hiddenAt = hiddenAt;
    }
}
