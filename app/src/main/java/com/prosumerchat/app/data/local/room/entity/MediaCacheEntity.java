package com.prosumerchat.app.data.local.room.entity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Bảng quản lý metadata Bộ nhớ đệm Media 2 lớp (FR-05.04):
 * - Lớp 1 (isPinnedOffline = true hoặc thuộc tab Công việc): Không bao giờ bị dọn tự động.
 * - Lớp 2 (isPinnedOffline = false): Quản lý theo LRU (xóa lastAccessedAt cũ nhất khi vượt hạn mức 500MB/1GB/2GB).
 */
@Entity(
        tableName = "media_cache",
        indices = {
                @Index(value = {"chatId"}),
                @Index(value = {"isPinnedOffline", "lastAccessedAt"})
        }
)
public class MediaCacheEntity {
    @PrimaryKey
    @NonNull
    public String cacheKey; // messageId hoặc sha256 + "_" + variant

    @Nullable
    public String mediaId; // SHA-256

    @NonNull
    public String chatId;

    @NonNull
    public String mediaType; // IMAGE | FILE | VOICE

    @NonNull
    public String localPath;

    public long fileSize;
    public long lastAccessedAt;
    public boolean isPinnedOffline;

    public MediaCacheEntity(@NonNull String cacheKey,
                            @Nullable String mediaId,
                            @NonNull String chatId,
                            @NonNull String mediaType,
                            @NonNull String localPath,
                            long fileSize,
                            long lastAccessedAt,
                            boolean isPinnedOffline) {
        this.cacheKey = cacheKey;
        this.mediaId = mediaId;
        this.chatId = chatId;
        this.mediaType = mediaType;
        this.localPath = localPath;
        this.fileSize = fileSize;
        this.lastAccessedAt = lastAccessedAt;
        this.isPinnedOffline = isPinnedOffline;
    }
}
