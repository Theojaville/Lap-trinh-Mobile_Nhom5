package com.prosumerchat.app.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Thực thể MessageEntity chuẩn theo SRS mục 4.3.
 * Khóa chính id sử dụng thống nhất clientTempId (UUID) để chống trùng lặp khi đồng bộ Outbox/Firestore.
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
                @Index(value = {"chatId"}),
                @Index(value = {"chatId", "timestamp"}),
                @Index(value = {"mediaId"})
        }
)
public class MessageEntity {
    @PrimaryKey
    @NonNull
    public String id; // clientTempId (UUID)

    @NonNull
    public String chatId;

    public long localSeq;

    @NonNull
    public String senderId;

    @Nullable
    public String senderName;

    @NonNull
    public String type; // TEXT | IMAGE | FILE | VOICE | SYSTEM

    @Nullable
    public String content;

    @Nullable
    public String mediaId; // SHA-256 hash của tệp (FR-05.02)

    @Nullable
    public String mediaUrl; // Cloudinary secure_url

    @Nullable
    public String thumbnailBase64; // Micro-thumbnail inline <= 2KB (FR-05.01)

    @Nullable
    public String localCachePath; // Đường dẫn tệp cục bộ (trước upload hoặc cache tải về)

    @Nullable
    public String fileName;

    public long fileSize;

    @Nullable
    public String mimeType;

    /**
     * Thời lượng Voice Note tính bằng mili-giây (FR-05.03).
     */
    public long voiceDurationMs;

    /**
     * Chuỗi biên độ waveform phân tách dấu phẩy (ví dụ "12,45,88,30...") cho Voice Note.
     */
    @Nullable
    public String waveformData;

    @Nullable
    public String replyToMessageId;

    @Nullable
    public String reactionsJson;

    @NonNull
    public String status; // PENDING | UPLOADING | SENT | DELIVERED | SEEN | FAILED

    public boolean isEdited;
    public boolean isRecalled;
    public long timestamp;

    public MessageEntity(@NonNull String id,
                         @NonNull String chatId,
                         @NonNull String senderId,
                         @NonNull String type,
                         @NonNull String status) {
        this.id = id;
        this.chatId = chatId;
        this.senderId = senderId;
        this.type = type;
        this.status = status;
    }
}
