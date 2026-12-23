package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import java.util.List;

/**
 * HiddenMessageDao — Quản lý danh sách tin nhắn đã "Gỡ ở phía tôi" (Đợt 7).
 */
@Dao
public interface HiddenMessageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void hideMessage(@NonNull HiddenMessageEntity entity);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void hideAll(@NonNull List<HiddenMessageEntity> entities);

    @Query("DELETE FROM hidden_messages WHERE messageId = :messageId")
    void unhideMessage(@NonNull String messageId);

    @Query("DELETE FROM hidden_messages WHERE chatId = :chatId")
    void deleteAllForChat(@NonNull String chatId);

    @Query("SELECT messageId FROM hidden_messages WHERE chatId = :chatId")
    List<String> getHiddenIdsForChatSync(@NonNull String chatId);

    @Query("SELECT COUNT(*) FROM hidden_messages WHERE messageId = :messageId")
    int isMessageHiddenSync(@NonNull String messageId);

    @Transaction
    default void replaceHiddenForChat(@NonNull String chatId, @NonNull List<HiddenMessageEntity> items) {
        deleteAllForChat(chatId);
        if (!items.isEmpty()) {
            hideAll(items);
        }
    }
}
