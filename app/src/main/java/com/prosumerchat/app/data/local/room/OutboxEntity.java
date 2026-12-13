package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * OutboxEntity — Hàng đợi gửi tin ngoại tuyến 2 giai đoạn (Outbox Pattern - FR-03.03).
 *
 * Dev C (Tuần 3):
 * - clientTempId        : Khóa nối duy nhất (unique) khớp MessageEntity.messageId & Firestore Doc ID.
 * - chatId + localSeq   : Đảm bảo OutboxWorker gửi tuần tự đúng thứ tự tạo tin trong từng hội thoại.
 * - kind                : SEND_TEXT (Tuần 3) hoặc UPLOAD_MEDIA (placeholder để Dev D mở rộng).
 * - status              : PENDING | IN_PROGRESS | RETRY | FAILED.
 * - retryCount          : Số lần thử lại; dùng tính exponential backoff cùng nextRetryAt.
 * - lastAttemptTimestamp: Mốc thời gian thử gửi gần nhất (epoch ms).
 */
@Entity(
    tableName = "outbox",
    indices = {
        @Index(value = "clientTempId", unique = true),
        @Index(value = {"chatId", "localSeq"})
    }
)
public class OutboxEntity {

    @PrimaryKey(autoGenerate = true)
    private long id;

    @NonNull
    private String clientTempId;

    @NonNull
    private String chatId;

    private long localSeq;
    private String kind;
    private String content;
    private String status;
    private int retryCount;
    private long lastAttemptTimestamp;
    private long nextRetryAt;

    // ── Dev D: Media upload 2-phase Outbox fields ───────────────
    @Nullable
    private String mediaId;
    @Nullable
    private String mediaUrl;
    @Nullable
    private String localFilePath;
    @Nullable
    private String mimeType;
    @Nullable
    private String resourceType; // image | raw | video
    private boolean isHdImage;

    public OutboxEntity() {
        this.clientTempId = "";
        this.chatId = "";
    }

    public OutboxEntity(@NonNull String clientTempId,
                        @NonNull String chatId,
                        long localSeq,
                        String kind,
                        String content,
                        String status,
                        int retryCount,
                        long lastAttemptTimestamp,
                        long nextRetryAt) {
        this.clientTempId = clientTempId;
        this.chatId = chatId;
        this.localSeq = localSeq;
        this.kind = kind;
        this.content = content;
        this.status = status;
        this.retryCount = retryCount;
        this.lastAttemptTimestamp = lastAttemptTimestamp;
        this.nextRetryAt = nextRetryAt;
    }

    public long getId() {
        return id;
    }

    public void setId(long id) {
        this.id = id;
    }

    @NonNull
    public String getClientTempId() {
        return clientTempId;
    }

    public void setClientTempId(@NonNull String clientTempId) {
        this.clientTempId = clientTempId;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    public long getLocalSeq() {
        return localSeq;
    }

    public void setLocalSeq(long localSeq) {
        this.localSeq = localSeq;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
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

    public long getNextRetryAt() {
        return nextRetryAt;
    }

    public void setNextRetryAt(long nextRetryAt) {
        this.nextRetryAt = nextRetryAt;
    }

    @Nullable
    public String getMediaId() {
        return mediaId;
    }

    public void setMediaId(@Nullable String mediaId) {
        this.mediaId = mediaId;
    }

    @Nullable
    public String getMediaUrl() {
        return mediaUrl;
    }

    public void setMediaUrl(@Nullable String mediaUrl) {
        this.mediaUrl = mediaUrl;
    }

    @Nullable
    public String getLocalFilePath() {
        return localFilePath;
    }

    public void setLocalFilePath(@Nullable String localFilePath) {
        this.localFilePath = localFilePath;
    }

    @Nullable
    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(@Nullable String mimeType) {
        this.mimeType = mimeType;
    }

    @Nullable
    public String getResourceType() {
        return resourceType;
    }

    public void setResourceType(@Nullable String resourceType) {
        this.resourceType = resourceType;
    }

    public boolean isHdImage() {
        return isHdImage;
    }

    public void setHdImage(boolean hdImage) {
        isHdImage = hdImage;
    }
}
