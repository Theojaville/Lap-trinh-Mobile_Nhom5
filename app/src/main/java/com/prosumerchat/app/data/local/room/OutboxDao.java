package com.prosumerchat.app.data.local.room;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * OutboxDao — Hàng đợi gửi tin ngoại tuyến (Outbox Pattern - FR-03.03).
 *
 * Dev C (Tuần 3): Truy vấn tuần tự theo (chatId, localSeq) cho OutboxWorker.
 */
@Dao
public interface OutboxDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(OutboxEntity outbox);

    @Query("SELECT * FROM outbox")
    List<OutboxEntity> getAll();

    /**
     * Lấy danh sách bản ghi đang chờ gửi / chờ retry theo đúng thứ tự (chatId, localSeq ASC).
     */
    @Query("SELECT * FROM outbox WHERE status IN ('PENDING', 'RETRY', 'IN_PROGRESS') "
            + "ORDER BY chatId ASC, localSeq ASC")
    List<OutboxEntity> getRunnableItemsOrderedSync();

    @Query("SELECT * FROM outbox WHERE clientTempId = :clientTempId LIMIT 1")
    OutboxEntity getByClientTempIdSync(String clientTempId);

    @Query("SELECT COALESCE(MAX(localSeq), 0) FROM outbox WHERE chatId = :chatId")
    long getMaxLocalSeqSync(String chatId);

    @Query("UPDATE outbox SET status = :status, retryCount = :retryCount, "
            + "lastAttemptTimestamp = :lastAttemptTimestamp, nextRetryAt = :nextRetryAt "
            + "WHERE clientTempId = :clientTempId")
    void updateAttemptState(String clientTempId,
                            String status,
                            int retryCount,
                            long lastAttemptTimestamp,
                            long nextRetryAt);

    @Query("DELETE FROM outbox WHERE clientTempId = :clientTempId")
    void deleteByClientTempId(String clientTempId);

    @Query("SELECT COUNT(*) FROM outbox WHERE status IN ('PENDING', 'RETRY', 'IN_PROGRESS')")
    int getPendingCountSync();

    @Delete
    void delete(OutboxEntity outbox);

    @Query("DELETE FROM outbox WHERE id = :id")
    void deleteById(long id);
}
