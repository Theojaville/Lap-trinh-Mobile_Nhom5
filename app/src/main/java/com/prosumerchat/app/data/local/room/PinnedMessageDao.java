package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * PinnedMessageDao — Quản lý danh sách tin nhắn ghim trong Room DB (FR-04.02).
 */
@Dao
public interface PinnedMessageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(@NonNull List<PinnedMessageEntity> pins);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertOrUpdate(@NonNull PinnedMessageEntity pin);

    @Query("SELECT * FROM pinned_messages WHERE chat_id = :chatId ORDER BY pinned_at DESC")
    LiveData<List<PinnedMessageEntity>> observePinsForChat(@NonNull String chatId);

    @Query("SELECT COUNT(*) FROM pinned_messages WHERE chat_id = :chatId")
    int countPinsSync(@NonNull String chatId);

    @Query("DELETE FROM pinned_messages WHERE chat_id = :chatId AND message_id = :messageId")
    int deletePin(@NonNull String chatId, @NonNull String messageId);

    @Query("DELETE FROM pinned_messages WHERE chat_id = :chatId")
    void deleteAllForChat(@NonNull String chatId);

    @Query("UPDATE pinned_messages SET content_preview = :recalledPreview WHERE chat_id = :chatId AND message_id = :messageId")
    void updatePreviewForRecalledMessage(@NonNull String chatId, @NonNull String messageId, @NonNull String recalledPreview);
}
