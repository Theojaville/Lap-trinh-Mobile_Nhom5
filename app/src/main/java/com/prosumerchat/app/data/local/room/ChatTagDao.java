package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import java.util.List;

/**
 * ChatTagDao — Quản lý nhãn (chat_tags) và liên kết hội thoại ↔ nhãn (chat_tag_cross_ref).
 */
@Dao
public interface ChatTagDao {

    @Query("SELECT * FROM chat_tags ORDER BY createdAt ASC, name ASC")
    LiveData<List<ChatTagEntity>> observeAllTags();

    @Query("SELECT * FROM chat_tags ORDER BY createdAt ASC, name ASC")
    List<ChatTagEntity> getAllTagsSync();

    @Query("SELECT COUNT(*) FROM chat_tags")
    int countTagsSync();

    @Query("SELECT * FROM chat_tags WHERE tagId = :tagId LIMIT 1")
    ChatTagEntity getTagByIdSync(String tagId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertTag(ChatTagEntity tag);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertTagsIfMissing(List<ChatTagEntity> tags);

    @Update
    void updateTag(ChatTagEntity tag);

    /**
     * Upsert tag an toàn không kích hoạt DELETE+INSERT của REPLACE để tránh CASCADE mất liên kết chat_tag_cross_ref.
     */
    @Transaction
    default void upsertTagPreservingRefs(@NonNull ChatTagEntity tag) {
        if (getTagByIdSync(tag.getTagId()) != null) {
            updateTag(tag);
        } else {
            insertTag(tag);
        }
    }

    @Query("DELETE FROM chat_tags WHERE tagId = :tagId")
    void deleteTagById(String tagId);

    @Query("SELECT * FROM chat_tag_cross_ref")
    LiveData<List<ChatTagCrossRef>> observeAllCrossRefs();

    @Query("SELECT tagId FROM chat_tag_cross_ref WHERE chatId = :chatId")
    List<String> getTagIdsForChatSync(String chatId);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    void insertCrossRef(ChatTagCrossRef ref);

    @Query("DELETE FROM chat_tag_cross_ref WHERE chatId = :chatId")
    void clearTagsForChat(String chatId);

    @Transaction
    default void replaceTagsForChat(@NonNull String chatId, @NonNull List<String> tagIds) {
        clearTagsForChat(chatId);
        for (String tagId : tagIds) {
            if (tagId != null && !tagId.isEmpty()) {
                insertCrossRef(new ChatTagCrossRef(chatId, tagId));
            }
        }
    }
}
