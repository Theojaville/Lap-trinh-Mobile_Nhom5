package com.prosumerchat.app.data.local.room;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

/**
 * ChatDao — Quản lý truy vấn danh sách cuộc hội thoại trong Room DB (SSOT - FR-03.01).
 *
 * Tiêu chí sắp xếp:
 * - Ưu tiên hội thoại ghim (isPinned = 1) lên đầu.
 * - Sau đó sắp xếp theo lastMessageTimestamp giảm dần.
 * - Mặc định loại trừ các cuộc hội thoại đã lưu trữ (isArchived = 1).
 */
@Dao
public interface ChatDao {

    /**
     * Lấy toàn bộ hội thoại chưa lưu trữ, phân loại Focus Tab [Tất cả].
     */
    @Query("SELECT * FROM chats WHERE isArchived = 0 ORDER BY isPinned DESC, lastMessageTimestamp DESC")
    LiveData<List<ChatEntity>> getAllActiveChats();

    /**
     * Lấy danh sách hội thoại thuộc Focus Tab [Công việc] (FR-03.01).
     */
    @Query("SELECT * FROM chats WHERE isArchived = 0 AND isWorkTab = 1 ORDER BY isPinned DESC, lastMessageTimestamp DESC")
    LiveData<List<ChatEntity>> getWorkChats();

    /**
     * Lấy danh sách hội thoại có tin chưa đọc (unreadCount > 0).
     */
    @Query("SELECT * FROM chats WHERE isArchived = 0 AND unreadCount > 0 ORDER BY isPinned DESC, lastMessageTimestamp DESC")
    LiveData<List<ChatEntity>> getUnreadChats();

    /**
     * Lấy danh sách hội thoại đã lưu trữ (Archive).
     */
    @Query("SELECT * FROM chats WHERE isArchived = 1 ORDER BY lastMessageTimestamp DESC")
    LiveData<List<ChatEntity>> getArchivedChats();

    /**
     * Quan sát chi tiết một cuộc hội thoại theo ID.
     */
    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    LiveData<ChatEntity> getChatById(String chatId);

    /**
     * Lấy đồng bộ một cuộc hội thoại theo ID (dùng cho worker hoặc background task).
     */
    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    ChatEntity getChatByIdSync(String chatId);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(ChatEntity chat);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<ChatEntity> chats);

    @Update
    void update(ChatEntity chat);

    @Delete
    void delete(ChatEntity chat);

    /**
     * Hành động ghim / bỏ ghim cuộc hội thoại (FR-03.01).
     */
    @Query("UPDATE chats SET isPinned = :isPinned WHERE chatId = :chatId")
    void updatePinStatus(String chatId, boolean isPinned);

    /**
     * Hành động bật / tắt thông báo (Mute/Unmute).
     */
    @Query("UPDATE chats SET isMuted = :isMuted WHERE chatId = :chatId")
    void updateMuteStatus(String chatId, boolean isMuted);

    /**
     * Hành động lưu trữ / bỏ lưu trữ (Archive/Unarchive).
     */
    @Query("UPDATE chats SET isArchived = :isArchived WHERE chatId = :chatId")
    void updateArchiveStatus(String chatId, boolean isArchived);

    /**
     * Gắn / gỡ nhãn Focus Tab [Công việc] (FR-03.01).
     */
    @Query("UPDATE chats SET isWorkTab = :isWorkTab WHERE chatId = :chatId")
    void updateWorkTabStatus(String chatId, boolean isWorkTab);

    /**
     * Cập nhật số tin chưa đọc.
     */
    @Query("UPDATE chats SET unreadCount = :unreadCount WHERE chatId = :chatId")
    void updateUnreadCount(String chatId, int unreadCount);
}
