package com.prosumerchat.app.data.local.dao;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.prosumerchat.app.data.local.entity.OutboxEntity;

import java.util.List;

@Dao
public interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull OutboxEntity item);

    @Query("SELECT * FROM outbox WHERE state IN ('QUEUED', 'RETRY') ORDER BY chatId ASC, localSeq ASC")
    List<OutboxEntity> getPendingOutboxSequential();

    @Query("SELECT * FROM outbox WHERE chatId = :chatId AND state IN ('QUEUED', 'RETRY', 'UPLOADING') ORDER BY localSeq ASC")
    List<OutboxEntity> getPendingByChatSequential(@NonNull String chatId);

    @Query("SELECT * FROM outbox WHERE messageId = :messageId LIMIT 1")
    OutboxEntity getByMessageIdSync(@NonNull String messageId);

    @Query("SELECT COUNT(*) FROM outbox WHERE state IN ('QUEUED', 'RETRY', 'UPLOADING')")
    LiveData<Integer> observePendingCount();

    @Query("UPDATE outbox SET state = :state WHERE id = :outboxId")
    void updateState(@NonNull String outboxId, @NonNull String state);

    /**
     * Lưu ngay mediaId & mediaUrl sau Giai đoạn 1 (UPLOAD) để nếu Giai đoạn 2 (SEND) rớt mạng,
     * lần retry tiếp theo bỏ qua Cloudinary upload (chống re-upload theo SRS FR-03.03).
     */
    @Query("UPDATE outbox SET kind = 'SEND', state = 'QUEUED', mediaId = :mediaId, mediaUrl = :mediaUrl WHERE id = :outboxId")
    void markUploadCompleted(@NonNull String outboxId,
                             @NonNull String mediaId,
                             @NonNull String mediaUrl);

    @Query("UPDATE outbox SET state = :state, retryCount = :retryCount, nextRetryAt = :nextRetryAt WHERE id = :outboxId")
    void updateRetry(@NonNull String outboxId, @NonNull String state, int retryCount, long nextRetryAt);

    @Query("DELETE FROM outbox WHERE id = :outboxId")
    void deleteById(@NonNull String outboxId);
}
