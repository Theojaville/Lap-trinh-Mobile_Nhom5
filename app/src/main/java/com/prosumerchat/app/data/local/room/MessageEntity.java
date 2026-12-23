package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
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
        @Index(value = "timestamp"),
        @Index(value = "mediaId"),
        @Index(value = {"chatId", "timestamp"})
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

    // ── Dev D / SRS 4.3: Media, Voice, Reply, Reaction, Edit/Recall fields ──
    @NonNull
    @ColumnInfo(defaultValue = "'TEXT'")
    private String type = "TEXT"; // TEXT | IMAGE | FILE | VOICE | SYSTEM | CALL
    @Nullable
    private String mediaId;
    @Nullable
    private String mediaUrl;
    @Nullable
    private String thumbnailBase64;
    @Nullable
    private String localCachePath;
    @Nullable
    private String fileName;
    private long fileSize;
    @Nullable
    private String mimeType;
    private long voiceDurationMs;
    @Nullable
    private String waveformData;
    @Nullable
    private String replyToMessageId;
    @Nullable
    private String replyToSenderName;
    @Nullable
    private String replyToPreview;
    private boolean isForwarded;
    @Nullable
    private String reactionsJson;
    private boolean isEdited;
    private boolean isRecalled;
    @Nullable
    private String albumId;
    private int albumIndex;
    private int albumCount;
    private int mediaWidth;
    private int mediaHeight;
    /** Thẻ 5: tài liệu được OWNER / MODERATOR ghim lên đầu Kho file (đồng bộ trường Firestore docPinned). */
    private boolean isDocPinned;
    /** Thẻ 7: tin loại TASK / TASK_EVENT trỏ tới /chats/{chatId}/tasks/{taskId}. */
    @Nullable
    private String taskId;
    /** Thẻ 7: tin TASK của một lần giao hàng loạt (nhiều người nhận). */
    @Nullable
    private String taskBatchId;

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

    @NonNull
    public String getType() {
        return type;
    }

    public void setType(@NonNull String type) {
        this.type = type != null ? type : "TEXT";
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
    public String getThumbnailBase64() {
        return thumbnailBase64;
    }

    public void setThumbnailBase64(@Nullable String thumbnailBase64) {
        this.thumbnailBase64 = thumbnailBase64;
    }

    @Nullable
    public String getLocalCachePath() {
        return localCachePath;
    }

    public void setLocalCachePath(@Nullable String localCachePath) {
        this.localCachePath = localCachePath;
    }

    @Nullable
    public String getFileName() {
        return fileName;
    }

    public void setFileName(@Nullable String fileName) {
        this.fileName = fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    @Nullable
    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(@Nullable String mimeType) {
        this.mimeType = mimeType;
    }

    public long getVoiceDurationMs() {
        return voiceDurationMs;
    }

    public void setVoiceDurationMs(long voiceDurationMs) {
        this.voiceDurationMs = voiceDurationMs;
    }

    @Nullable
    public String getWaveformData() {
        return waveformData;
    }

    public void setWaveformData(@Nullable String waveformData) {
        this.waveformData = waveformData;
    }

    @Nullable
    public String getReplyToMessageId() {
        return replyToMessageId;
    }

    public void setReplyToMessageId(@Nullable String replyToMessageId) {
        this.replyToMessageId = replyToMessageId;
    }

    @Nullable
    public String getReplyToSenderName() {
        return replyToSenderName;
    }

    public void setReplyToSenderName(@Nullable String replyToSenderName) {
        this.replyToSenderName = replyToSenderName;
    }

    @Nullable
    public String getReplyToPreview() {
        return replyToPreview;
    }

    public void setReplyToPreview(@Nullable String replyToPreview) {
        this.replyToPreview = replyToPreview;
    }

    public boolean isForwarded() {
        return isForwarded;
    }

    public void setForwarded(boolean forwarded) {
        isForwarded = forwarded;
    }

    @Nullable
    public String getReactionsJson() {
        return reactionsJson;
    }

    public void setReactionsJson(@Nullable String reactionsJson) {
        this.reactionsJson = reactionsJson;
    }

    public boolean isEdited() {
        return isEdited;
    }

    public void setEdited(boolean edited) {
        isEdited = edited;
    }

    public boolean isRecalled() {
        return isRecalled;
    }

    public void setRecalled(boolean recalled) {
        isRecalled = recalled;
    }

    @Nullable
    public String getAlbumId() {
        return albumId;
    }

    public void setAlbumId(@Nullable String albumId) {
        this.albumId = albumId;
    }

    public int getAlbumIndex() {
        return albumIndex;
    }

    public void setAlbumIndex(int albumIndex) {
        this.albumIndex = albumIndex;
    }

    public int getAlbumCount() {
        return albumCount;
    }

    public void setAlbumCount(int albumCount) {
        this.albumCount = albumCount;
    }

    public int getMediaWidth() {
        return mediaWidth;
    }

    public void setMediaWidth(int mediaWidth) {
        this.mediaWidth = mediaWidth;
    }

    public int getMediaHeight() {
        return mediaHeight;
    }

    public void setMediaHeight(int mediaHeight) {
        this.mediaHeight = mediaHeight;
    }

    public boolean isDocPinned() {
        return isDocPinned;
    }

    public void setDocPinned(boolean docPinned) {
        isDocPinned = docPinned;
    }

    @Nullable
    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(@Nullable String taskId) {
        this.taskId = taskId;
    }

    @Nullable
    public String getTaskBatchId() {
        return taskBatchId;
    }

    public void setTaskBatchId(@Nullable String taskBatchId) {
        this.taskBatchId = taskBatchId;
    }
}
