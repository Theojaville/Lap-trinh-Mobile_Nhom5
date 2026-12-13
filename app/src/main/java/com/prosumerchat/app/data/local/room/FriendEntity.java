package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import java.util.Objects;

/**
 * FriendEntity — Bảng Room lưu trữ danh bạ bạn bè và lời mời kết bạn (Offline-First cache).
 *
 * Phụ trách: Dev B (Friends & Search).
 *
 * Lưu ý tích hợp vào AppDatabase (Tuần 2, sau khi Dev A khởi tạo AppDatabase v1):
 *   1. Thêm FriendEntity.class vào @Database(entities = {..., FriendEntity.class})
 *   2. Khai báo: public abstract FriendDao friendDao();
 */
@Entity(
        tableName = "friends",
        indices = {
                @Index(value = {"current_user_id", "friend_user_id"}, unique = true),
                @Index(value = {"current_user_id", "status"}),
                @Index(value = {"friend_display_name"})
        }
)
public class FriendEntity {

    // ── Hằng số trạng thái quan hệ (Friendship Status) ──────────────────
    /** Người dùng hiện tại đã gửi lời mời kết bạn, đang chờ đối phương phản hồi. */
    public static final String STATUS_PENDING_SENT = "PENDING_SENT";

    /** Đối phương gửi lời mời kết bạn cho người dùng hiện tại, chờ Chấp nhận / Từ chối. */
    public static final String STATUS_PENDING_RECEIVED = "PENDING_RECEIVED";

    /** Đã trở thành bạn bè chính thức. */
    public static final String STATUS_ACCEPTED = "ACCEPTED";

    /** Người dùng hiện tại đã chặn người dùng này (có quyền bỏ chặn). */
    public static final String STATUS_BLOCKED = "BLOCKED";

    /** Người dùng hiện tại bị đối phương chặn (không hiển thị trong danh sách tự chặn). */
    public static final String STATUS_BLOCKED_BY_OTHER = "BLOCKED_BY_OTHER";

    // ── Các cột trong bảng "friends" ────────────────────────────────────
    @PrimaryKey
    @NonNull
    @ColumnInfo(name = "friendship_id")
    private String friendshipId;

    @NonNull
    @ColumnInfo(name = "current_user_id")
    private String currentUserId;

    @NonNull
    @ColumnInfo(name = "friend_user_id")
    private String friendUserId;

    @NonNull
    @ColumnInfo(name = "friend_display_name")
    private String friendDisplayName;

    @Nullable
    @ColumnInfo(name = "friend_email")
    private String friendEmail;

    @Nullable
    @ColumnInfo(name = "friend_avatar_url")
    private String friendAvatarUrl;

    @Nullable
    @ColumnInfo(name = "friend_bio")
    private String friendBio;

    @NonNull
    @ColumnInfo(name = "status")
    private String status;

    @ColumnInfo(name = "created_at")
    private long createdAt;

    @ColumnInfo(name = "updated_at")
    private long updatedAt;

    /**
     * Constructor chính cho Room sử dụng khi đọc/ghi dữ liệu.
     */
    public FriendEntity(
            @NonNull String friendshipId,
            @NonNull String currentUserId,
            @NonNull String friendUserId,
            @NonNull String friendDisplayName,
            @Nullable String friendEmail,
            @Nullable String friendAvatarUrl,
            @Nullable String friendBio,
            @NonNull String status,
            long createdAt,
            long updatedAt
    ) {
        this.friendshipId = friendshipId;
        this.currentUserId = currentUserId;
        this.friendUserId = friendUserId;
        this.friendDisplayName = friendDisplayName;
        this.friendEmail = friendEmail;
        this.friendAvatarUrl = friendAvatarUrl;
        this.friendBio = friendBio;
        this.status = status;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Constructor tiện ích tự động tạo friendshipId từ currentUserId và friendUserId.
     */
    @Ignore
    public FriendEntity(
            @NonNull String currentUserId,
            @NonNull String friendUserId,
            @NonNull String friendDisplayName,
            @Nullable String friendEmail,
            @Nullable String friendAvatarUrl,
            @NonNull String status
    ) {
        long now = System.currentTimeMillis();
        this.friendshipId = buildFriendshipId(currentUserId, friendUserId);
        this.currentUserId = currentUserId;
        this.friendUserId = friendUserId;
        this.friendDisplayName = friendDisplayName;
        this.friendEmail = friendEmail;
        this.friendAvatarUrl = friendAvatarUrl;
        this.friendBio = null;
        this.status = status;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /**
     * Tạo khóa định danh duy nhất cho bản ghi quan hệ bạn bè theo góc nhìn của currentUserId.
     */
    @NonNull
    public static String buildFriendshipId(@NonNull String currentUserId, @NonNull String friendUserId) {
        return currentUserId + "_" + friendUserId;
    }

    // ── Getters & Setters ───────────────────────────────────────────────

    @NonNull
    public String getFriendshipId() {
        return friendshipId;
    }

    public void setFriendshipId(@NonNull String friendshipId) {
        this.friendshipId = friendshipId;
    }

    @NonNull
    public String getCurrentUserId() {
        return currentUserId;
    }

    public void setCurrentUserId(@NonNull String currentUserId) {
        this.currentUserId = currentUserId;
    }

    @NonNull
    public String getFriendUserId() {
        return friendUserId;
    }

    public void setFriendUserId(@NonNull String friendUserId) {
        this.friendUserId = friendUserId;
    }

    @NonNull
    public String getFriendDisplayName() {
        return friendDisplayName;
    }

    public void setFriendDisplayName(@NonNull String friendDisplayName) {
        this.friendDisplayName = friendDisplayName;
    }

    @Nullable
    public String getFriendEmail() {
        return friendEmail;
    }

    public void setFriendEmail(@Nullable String friendEmail) {
        this.friendEmail = friendEmail;
    }

    @Nullable
    public String getFriendAvatarUrl() {
        return friendAvatarUrl;
    }

    public void setFriendAvatarUrl(@Nullable String friendAvatarUrl) {
        this.friendAvatarUrl = friendAvatarUrl;
    }

    @Nullable
    public String getFriendBio() {
        return friendBio;
    }

    public void setFriendBio(@Nullable String friendBio) {
        this.friendBio = friendBio;
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    public void setStatus(@NonNull String status) {
        this.status = status;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    // ── Helper kiểm tra nhanh trạng thái ────────────────────────────────

    public boolean isAccepted() {
        return STATUS_ACCEPTED.equals(status);
    }

    public boolean isPendingReceived() {
        return STATUS_PENDING_RECEIVED.equals(status);
    }

    public boolean isPendingSent() {
        return STATUS_PENDING_SENT.equals(status);
    }

    public boolean isBlocked() {
        return STATUS_BLOCKED.equals(status);
    }

    public boolean isBlockedByOther() {
        return STATUS_BLOCKED_BY_OTHER.equals(status);
    }

    public boolean isAnyBlocked() {
        return STATUS_BLOCKED.equals(status) || STATUS_BLOCKED_BY_OTHER.equals(status);
    }

    // ── equals & hashCode (hỗ trợ DiffUtil trong RecyclerView ListAdapter) ──

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        FriendEntity that = (FriendEntity) o;
        return createdAt == that.createdAt
                && updatedAt == that.updatedAt
                && friendshipId.equals(that.friendshipId)
                && currentUserId.equals(that.currentUserId)
                && friendUserId.equals(that.friendUserId)
                && friendDisplayName.equals(that.friendDisplayName)
                && Objects.equals(friendEmail, that.friendEmail)
                && Objects.equals(friendAvatarUrl, that.friendAvatarUrl)
                && Objects.equals(friendBio, that.friendBio)
                && status.equals(that.status);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                friendshipId,
                currentUserId,
                friendUserId,
                friendDisplayName,
                friendEmail,
                friendAvatarUrl,
                friendBio,
                status,
                createdAt,
                updatedAt
        );
    }
}
