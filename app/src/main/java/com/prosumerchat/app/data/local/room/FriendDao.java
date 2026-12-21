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
 * FriendDao — Data Access Object truy vấn bảng "friends" trong Room Database.
 *
 * Phụ trách: Dev B (Friends & Search).
 * Lưu ý:
 *   - Các hàm trả về LiveData tự động chạy bất đồng bộ trên background thread của Room.
 *   - Các hàm ghi (insert/update/delete) hoặc truy vấn đồng bộ (*Sync) PHẢI được gọi từ
 *     ExecutorService / background thread trong FriendRepository.
 */
@Dao
public interface FriendDao {

    // ── Ghi dữ liệu (Write Operations — gọi trên Background Thread) ─────

    /**
     * Thêm mới hoặc cập nhật một bản ghi bạn bè / lời mời kết bạn.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertOrUpdate(FriendEntity friend);

    /**
     * Thêm hoặc cập nhật hàng loạt bản ghi khi đồng bộ từ Firestore về Room.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<FriendEntity> friends);

    /**
     * Cập nhật thông tin một bản ghi bạn bè.
     */
    @Update
    void update(FriendEntity friend);

    /**
     * Xóa một bản ghi bạn bè.
     */
    @Delete
    void delete(FriendEntity friend);

    /**
     * Cập nhật nhanh trạng thái quan hệ (ví dụ: từ PENDING_RECEIVED -> ACCEPTED).
     */
    @Query("UPDATE friends SET status = :newStatus, updated_at = :updatedAt WHERE friendship_id = :friendshipId")
    int updateFriendshipStatus(String friendshipId, String newStatus, long updatedAt);

    @Query("UPDATE friends SET friend_display_name = :displayName, friend_avatar_url = :avatarUrl "
            + "WHERE current_user_id = :currentUid AND friend_user_id = :peerUid")
    int updatePeerProfile(String currentUid, String peerUid, String displayName, @androidx.annotation.Nullable String avatarUrl);

    /**
     * Xóa bản ghi theo khóa chính friendshipId (ví dụ khi hủy kết bạn hoặc từ chối lời mời).
     */
    @Query("DELETE FROM friends WHERE friendship_id = :friendshipId")
    int deleteByFriendshipId(String friendshipId);

    /**
     * Xóa quan hệ giữa người dùng hiện tại và một user khác.
     */
    @Query("DELETE FROM friends WHERE current_user_id = :currentUserId AND friend_user_id = :friendUserId")
    int deleteFriendshipBetween(String currentUserId, String friendUserId);

    /**
     * Xóa toàn bộ danh bạ cache của người dùng hiện tại (gọi khi đăng xuất).
     */
    @Query("DELETE FROM friends WHERE current_user_id = :currentUserId")
    void clearAllForUser(String currentUserId);

    // ── Đọc dữ liệu (Read Operations — Reactive LiveData cho UI/ViewModel) ──

    /**
     * Lấy danh sách bạn bè chính thức (status = 'ACCEPTED'), sắp xếp theo tên A-Z.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND status = 'ACCEPTED' "
            + "ORDER BY friend_display_name COLLATE NOCASE ASC")
    LiveData<List<FriendEntity>> getAcceptedFriends(String currentUserId);

    /**
     * Lấy danh sách lời mời kết bạn nhận được (status = 'PENDING_RECEIVED'), mới nhất lên đầu.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND status = 'PENDING_RECEIVED' "
            + "ORDER BY updated_at DESC")
    LiveData<List<FriendEntity>> getIncomingRequests(String currentUserId);

    /**
     * Lấy danh sách lời mời kết bạn đã gửi đi (status = 'PENDING_SENT'), mới nhất lên đầu.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND status = 'PENDING_SENT' "
            + "ORDER BY updated_at DESC")
    LiveData<List<FriendEntity>> getOutgoingRequests(String currentUserId);

    /**
     * Lấy danh sách người dùng đã bị người dùng hiện tại chặn (status = 'BLOCKED'), mới nhất lên đầu.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND status = 'BLOCKED' "
            + "ORDER BY updated_at DESC")
    LiveData<List<FriendEntity>> getBlockedUsers(String currentUserId);

    /**
     * Đếm số lượng lời mời kết bạn đang chờ duyệt (hiển thị badge trên tab Bạn bè).
     */
    @Query("SELECT COUNT(*) FROM friends "
            + "WHERE current_user_id = :currentUserId AND status = 'PENDING_RECEIVED'")
    LiveData<Integer> getIncomingRequestCount(String currentUserId);

    /**
     * Tìm kiếm bạn bè đã kết bạn trong danh bạ cục bộ (Offline Search) theo tên hoặc email.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId "
            + "AND status = 'ACCEPTED' "
            + "AND (friend_display_name LIKE '%' || :keyword || '%' ESCAPE '\\' COLLATE NOCASE "
            + "     OR friend_email LIKE '%' || :keyword || '%' ESCAPE '\\' COLLATE NOCASE) "
            + "ORDER BY friend_display_name COLLATE NOCASE ASC")
    LiveData<List<FriendEntity>> searchAcceptedFriends(String currentUserId, String keyword);

    /**
     * Lấy toàn bộ các mối quan hệ (bạn bè + lời mời đã gửi + lời mời nhận được) của user hiện tại.
     * Hữu ích cho màn hình Search để đối chiếu trạng thái nút "Kết bạn" / "Đã gửi" / "Bạn bè".
     */
    @Query("SELECT * FROM friends WHERE current_user_id = :currentUserId")
    LiveData<List<FriendEntity>> getAllRelationships(String currentUserId);

    /**
     * Quan sát trạng thái quan hệ giữa user hiện tại và một user mục tiêu.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND friend_user_id = :targetUserId "
            + "LIMIT 1")
    LiveData<FriendEntity> observeFriendshipWithUser(String currentUserId, String targetUserId);

    /**
     * Truy vấn đồng bộ (gọi trên background thread) để kiểm tra quan hệ với một user cụ thể.
     */
    @Query("SELECT * FROM friends "
            + "WHERE current_user_id = :currentUserId AND friend_user_id = :targetUserId "
            + "LIMIT 1")
    FriendEntity getFriendshipWithUserSync(String currentUserId, String targetUserId);
}
