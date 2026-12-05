package com.prosumerchat.app.data.local.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Thực thể OutboxEntity chuẩn theo SRS mục 4.3 & FR-03.03 (Outbox 2 giai đoạn).
 * Khi UPLOAD thành công, mediaId và mediaUrl được lưu ngay để retry SEND không bao giờ upload lại Cloudinary.
 */
@Entity(
        tableName = "outbox",
        foreignKeys = @ForeignKey(
                entity = MessageEntity.class,
                parentColumns = "id",
                childColumns = "messageId",
                onDelete = ForeignKey.CASCADE
        ),
        indices = {
                @Index(value = {"messageId"}),
                @Index(value = {"chatId", "localSeq"})
        }
)
public class OutboxEntity {
    @PrimaryKey
    @NonNull
    public String id;

    @NonNull
    public String messageId;

    @NonNull
    public String chatId;

    public long localSeq;

    @NonNull
    public String kind; // UPLOAD | SEND

    @NonNull
    public String state; // QUEUED | UPLOADING | RETRY | FAILED

    @Nullable
    public String mediaId; // nullable — lưu ngay sau khi upload Cloudinary thành công

    @Nullable
    public String mediaUrl; // nullable

    @Nullable
    public String localFilePath;

    @Nullable
    public String mimeType;

    @NonNull
    public String resourceType; // image | raw | video

    public boolean isHdImage;

    public int retryCount;
    public long nextRetryAt;

    public OutboxEntity(@NonNull String id,
                        @NonNull String messageId,
                        @NonNull String chatId,
                        long localSeq,
                        @NonNull String kind,
                        @NonNull String state) {
        this.id = id;
        this.messageId = messageId;
        this.chatId = chatId;
        this.localSeq = localSeq;
        this.kind = kind;
        this.state = state;
        this.resourceType = "raw";
    }
}
