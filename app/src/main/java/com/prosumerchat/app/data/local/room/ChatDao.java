package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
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
    
    @Query("UPDATE chats SET isSecureMode = :enabled, updatedAt = :updatedAt WHERE chatId = :chatId")
    void updateSecureMode(String chatId, boolean enabled, long updatedAt);

    @Query("UPDATE chats SET isNoForward = :enabled, updatedAt = :updatedAt WHERE chatId = :chatId")
    void updateNoForward(String chatId, boolean enabled, long updatedAt);

    @Query("UPDATE chats SET adminOnlyTasks = :enabled, updatedAt = :updatedAt WHERE chatId = :chatId")
    void updateAdminOnlyTasks(String chatId, boolean enabled, long updatedAt);

    @Query("UPDATE chats SET title = :title, avatarUrl = :avatarUrl WHERE chatId = :chatId AND type = 'DIRECT'")
    void updateDirectChatPeerProfile(String chatId, String title, @androidx.annotation.Nullable String avatarUrl);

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

    /**
     * Upsert an toàn không kích hoạt SQLite REPLACE (= DELETE + INSERT),
     * tránh làm ForeignKey ON DELETE CASCADE trên bảng messages xóa sạch tin nhắn của chatId.
     */
    @Transaction
    default void upsertPreservingMessages(@NonNull ChatEntity chat) {
        if (getChatByIdSync(chat.getChatId()) != null) {
            update(chat);
        } else {
            insert(chat);
        }
    }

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
     * Bật / tắt thông báo kèm mốc thời gian hết hạn (mutedUntil = 0 nghĩa là tắt vô thời hạn).
     */
    @Query("UPDATE chats SET isMuted = :isMuted, mutedUntil = :mutedUntil WHERE chatId = :chatId")
    void updateMuteWithExpiry(String chatId, boolean isMuted, long mutedUntil);

    /**
     * Tự động bật lại thông báo cho các hội thoại đã hết thời hạn tắt thông báo.
     */
    @Query("UPDATE chats SET isMuted = 0, mutedUntil = 0 WHERE isMuted = 1 AND mutedUntil > 0 AND mutedUntil <= :nowMs")
    int unmuteExpiredChats(long nowMs);

    /**
     * Xóa hội thoại cục bộ theo chatId.
     */
    @Query("DELETE FROM chats WHERE chatId = :chatId")
    void deleteById(String chatId);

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

    /**
     * Cập nhật preview cuối cùng của hội thoại nếu tin nhắn bị thu hồi là tin mới nhất.
     */
    @Query("UPDATE chats SET lastMessagePreview = :recalledPreview WHERE chatId = :chatId AND lastMessageTimestamp <= :messageTimestamp")
    void updateLastMessagePreviewIfLatest(String chatId, long messageTimestamp, String recalledPreview);

    /**
     * Lấy danh sách hội thoại đích hợp lệ để chuyển tiếp (1 câu SQL, chống N+1):
     * loại trừ chat hiện tại, chat đã lưu trữ và nhóm chỉ quản trị viên nhắn khi mình là MEMBER.
     */
    @Query("SELECT c.* FROM chats c "
            + "LEFT JOIN chat_members m ON m.chat_id = c.chatId AND m.user_id = :currentUserId "
            + "WHERE c.isArchived = 0 "
            + "AND c.chatId != :excludeChatId "
            + "AND ("
            + "  c.type != 'GROUP' "
            + "  OR c.isAnnouncementOnly = 0 "
            + "  OR COALESCE(m.role, 'MEMBER') IN ('OWNER', 'MODERATOR', 'ADMIN')"
            + ") "
            + "ORDER BY c.isPinned DESC, c.lastMessageTimestamp DESC")
    List<ChatEntity> getForwardableChatsSync(@NonNull String currentUserId, @NonNull String excludeChatId);
}
