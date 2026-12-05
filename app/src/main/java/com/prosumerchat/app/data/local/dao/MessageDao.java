package com.prosumerchat.app.data.local.dao;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.paging.PagingSource;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.prosumerchat.app.data.local.entity.MessageEntity;

import java.util.List;

/**
 * MessageDao dùng chung giữa Dev C (Paging 3 + ChatDetail) và Dev D (Media Upload, Shared Media 4 Tab, Recall).
 * Toàn bộ truy vấn đều sử dụng Parameterized Queries chống SQL Injection (SRS mục 5.2).
 */
@Dao
public interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull MessageEntity message);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(@NonNull List<MessageEntity> messages);

    @Query("SELECT * FROM messages WHERE id = :messageId LIMIT 1")
    MessageEntity getByIdSync(@NonNull String messageId);

    @Query("SELECT COALESCE(MAX(localSeq), 0) FROM messages WHERE chatId = :chatId")
    long getMaxLocalSeq(@NonNull String chatId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestamp ASC, localSeq ASC")
    LiveData<List<MessageEntity>> observeMessagesByChat(@NonNull String chatId);

    /**
     * PagingSource cho Paging 3 (chuẩn SRS FR-03.02 dùng với paging-guava PagingLiveData).
     */
    @Query("SELECT * FROM messages WHERE chatId = :chatId ORDER BY timestamp DESC, localSeq DESC")
    PagingSource<Integer, MessageEntity> pagingSourceByChat(@NonNull String chatId);

    @Query("UPDATE messages SET status = :status WHERE id = :messageId")
    void updateStatus(@NonNull String messageId, @NonNull String status);

    @Query("UPDATE messages SET mediaId = :mediaId, mediaUrl = :mediaUrl, localCachePath = :localCachePath WHERE id = :messageId")
    void updateUploadedMedia(@NonNull String messageId,
                             @NonNull String mediaId,
                             @NonNull String mediaUrl,
                             String localCachePath);

    @Query("UPDATE messages SET localCachePath = :localCachePath WHERE id = :messageId")
    void updateLocalCachePath(@NonNull String messageId, String localCachePath);

    @Query("UPDATE messages SET isRecalled = 1, content = '', mediaId = NULL, mediaUrl = NULL, thumbnailBase64 = NULL, localCachePath = NULL WHERE id = :messageId")
    void markRecalled(@NonNull String messageId);

    // --- Shared Media 4 Tab (FR-05.04) ---
    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = :type AND isRecalled = 0 ORDER BY timestamp DESC")
    LiveData<List<MessageEntity>> observeSharedMediaByType(@NonNull String chatId, @NonNull String type);

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = 'TEXT' AND isRecalled = 0 AND (content LIKE :likePattern1 ESCAPE '\\' OR content LIKE :likePattern2 ESCAPE '\\') ORDER BY timestamp DESC")
    LiveData<List<MessageEntity>> observeTextMessagesWithLinks(@NonNull String chatId,
                                                             @NonNull String likePattern1,
                                                             @NonNull String likePattern2);

    @Query("SELECT COUNT(*) FROM messages WHERE mediaId = :mediaId AND isRecalled = 0")
    int countActiveReferencesByMediaId(@NonNull String mediaId);
}
