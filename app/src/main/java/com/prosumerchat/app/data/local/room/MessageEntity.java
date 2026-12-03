package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * MessageEntity — Đại diện một tin nhắn trong cuộc trò chuyện (FR-03.02 / FR-03.03).
 *
 * Lưu ý cho nhóm (Tuần 3 - Dev C bổ sung cho Outbox Pattern):
 * - messageId           : Khóa chính (PK ổn định, trùng clientTempId / Firestore documentId).
 * - clientTempId        : Khóa nối chính thức giữa OutboxEntity và kết quả Firestore trả về.
 * - localSeq            : Thứ tự gửi tại local theo từng chatId (tránh đảo thứ tự khi nhiều tin PENDING).
 * - retryCount          : Số lần đã thử gửi lại qua OutboxWorker.
 * - lastAttemptTimestamp: Mốc thời gian (epoch ms) thử gửi gần nhất.
 * - status              : Vòng đời trạng thái PENDING -> SENT -> DELIVERED -> SEEN (hoặc FAILED).
 */
@Entity(
    tableName = "messages",
    foreignKeys = @ForeignKey(
        entity = ChatEntity.class,
        parentColumns = "chatId",
        childColumns = "chatId",
        onDelete = ForeignKey.CASCADE
    ),
    indices = {
        @Index(value = "chatId"),
        @Index(value = "timestamp")
    }
)
public class MessageEntity {

    @PrimaryKey
    @NonNull
    private String messageId;

    private String chatId;
    private String senderId;
    private String senderName;
    private String content;
    private long timestamp;
    private String status;

    // ── Dev C Tuần 3: Outbox Pattern fields ─────────────────────
    private String clientTempId;
    private long localSeq;
    private int retryCount;
    private long lastAttemptTimestamp;

    public MessageEntity() {
        this.messageId = "";
    }

    @Ignore
    public MessageEntity(@NonNull String messageId, String chatId, String senderId,
                         String senderName, String content, long timestamp, String status) {
        this(messageId, messageId, chatId, senderId, senderName, content,
                timestamp, status, 0L, 0, 0L);
    }

    public MessageEntity(@NonNull String messageId, String clientTempId, String chatId,
                         String senderId, String senderName, String content,
                         long timestamp, String status, long localSeq,
                         int retryCount, long lastAttemptTimestamp) {
        this.messageId = messageId;
        this.clientTempId = clientTempId;
        this.chatId = chatId;
        this.senderId = senderId;
        this.senderName = senderName;
        this.content = content;
        this.timestamp = timestamp;
        this.status = status;
        this.localSeq = localSeq;
        this.retryCount = retryCount;
        this.lastAttemptTimestamp = lastAttemptTimestamp;
    }

    @NonNull
    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(@NonNull String messageId) {
        this.messageId = messageId;
    }

    public String getClientTempId() {
        return clientTempId;
    }

    public void setClientTempId(String clientTempId) {
        this.clientTempId = clientTempId;
    }

    public String getChatId() {
        return chatId;
    }

    public void setChatId(String chatId) {
        this.chatId = chatId;
    }

    public String getSenderId() {
        return senderId;
    }

    public void setSenderId(String senderId) {
        this.senderId = senderId;
    }

    public String getSenderName() {
        return senderName;
    }

    public void setSenderName(String senderName) {
        this.senderName = senderName;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getLocalSeq() {
        return localSeq;
    }

    public void setLocalSeq(long localSeq) {
        this.localSeq = localSeq;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public long getLastAttemptTimestamp() {
        return lastAttemptTimestamp;
    }

    public void setLastAttemptTimestamp(long lastAttemptTimestamp) {
        this.lastAttemptTimestamp = lastAttemptTimestamp;
    }
}
