package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * ChatMemberDao — Truy vấn thành viên và vai trò RBAC trong nhóm chat (FR-04.01).
 */
@Dao
public interface ChatMemberDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(@NonNull List<ChatMemberEntity> members);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertOrUpdate(@NonNull ChatMemberEntity member);

    @Query("SELECT * FROM chat_members WHERE chat_id = :chatId "
            + "ORDER BY CASE role "
            + "WHEN 'OWNER' THEN 0 "
            + "WHEN 'MODERATOR' THEN 1 "
            + "ELSE 2 END ASC, display_name COLLATE NOCASE ASC")
    LiveData<List<ChatMemberEntity>> observeMembersForChat(@NonNull String chatId);

    @Query("SELECT * FROM chat_members WHERE chat_id = :chatId")
    List<ChatMemberEntity> getMembersForChatSync(@NonNull String chatId);

    @Query("SELECT role FROM chat_members WHERE chat_id = :chatId AND user_id = :userId LIMIT 1")
    LiveData<String> observeUserRole(@NonNull String chatId, @NonNull String userId);

    @Query("UPDATE chat_members SET role = :newRole WHERE chat_id = :chatId AND user_id = :userId")
    int updateMemberRole(@NonNull String chatId, @NonNull String userId, @NonNull String newRole);

    @Query("DELETE FROM chat_members WHERE chat_id = :chatId AND user_id = :userId")
    int deleteMember(@NonNull String chatId, @NonNull String userId);

    @Query("DELETE FROM chat_members WHERE chat_id = :chatId")
    void deleteAllForChat(@NonNull String chatId);
}
