package com.prosumerchat.app.data.local.room;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

/**
 * ReceiptEntity — Trạng thái nhận và đọc tin nhắn (FR-03.03 / MessageReceiptEntity).
 *
 * TODO: Dev C Tuần 3 sẽ hoàn thiện Receipt đầy đủ (deliveredAt, seenAt cho hội thoại nhóm).
 */
@Entity(tableName = "receipts")
public class ReceiptEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;

    private String messageId;
    private String userId;
    private String status;

    public ReceiptEntity() {
    }

    public ReceiptEntity(String messageId, String userId, String status) {
        this.messageId = messageId;
        this.userId = userId;
        this.status = status;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
