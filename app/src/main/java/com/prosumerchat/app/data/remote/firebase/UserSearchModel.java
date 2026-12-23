package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * UserSearchModel — Model đại diện kết quả tìm kiếm người dùng từ Firestore (/users/{uid})
 * khớp schema thực tế của Dev A (uid, username, displayName, email, avatarUrl, bio)
 * kèm trạng thái quan hệ hiện tại với người dùng đang đăng nhập.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class UserSearchModel {

    /** Chưa có bất kỳ mối quan hệ nào với người dùng này. */
    public static final String STATUS_NONE = "NONE";

    @NonNull
    private final String uid;

    @Nullable
    private final String username;

    @NonNull
    private final String displayName;

    @Nullable
    private final String email;

    @Nullable
    private final String avatarUrl;

    @Nullable
    private final String bio;

    @NonNull
    private final String friendshipStatus;

    @NonNull
    private final String avatarVisibility;

    public UserSearchModel(
            @NonNull String uid,
            @NonNull String displayName,
            @Nullable String email,
            @Nullable String avatarUrl,
            @Nullable String bio
    ) {
        this(uid, null, displayName, email, avatarUrl, bio, STATUS_NONE);
    }

    public UserSearchModel(
            @NonNull String uid,
            @NonNull String displayName,
            @Nullable String email,
            @Nullable String avatarUrl,
            @Nullable String bio,
            @NonNull String friendshipStatus
    ) {
        this(uid, null, displayName, email, avatarUrl, bio, friendshipStatus);
    }

    public UserSearchModel(
            @NonNull String uid,
            @Nullable String username,
            @NonNull String displayName,
            @Nullable String email,
            @Nullable String avatarUrl,
            @Nullable String bio,
            @NonNull String friendshipStatus
    ) {
        this(uid, username, displayName, email, avatarUrl, bio, friendshipStatus, PublicProfileModel.PRIVACY_EVERYONE);
    }

    public UserSearchModel(
            @NonNull String uid,
            @Nullable String username,
            @NonNull String displayName,
            @Nullable String email,
            @Nullable String avatarUrl,
            @Nullable String bio,
            @NonNull String friendshipStatus,
            @NonNull String avatarVisibility
    ) {
        this.uid = uid;
        this.username = username;
        this.displayName = displayName;
        this.email = email;
        this.avatarUrl = avatarUrl;
        this.bio = bio;
        this.friendshipStatus = friendshipStatus;
        this.avatarVisibility = avatarVisibility;
    }

    @NonNull
    public String getAvatarVisibility() {
        return avatarVisibility;
    }

    /**
     * Tạo bản sao mới với trạng thái quan hệ cập nhật (bất biến để hỗ trợ DiffUtil).
     */
    @NonNull
    public UserSearchModel withFriendshipStatus(@NonNull String newStatus) {
        return new UserSearchModel(uid, username, displayName, email, avatarUrl, bio, newStatus);
    }

    @NonNull
    public String getUid() {
        return uid;
    }

    @Nullable
    public String getUsername() {
        return username;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    @Nullable
    public String getEmail() {
        return email;
    }

    @Nullable
    public String getAvatarUrl() {
        return avatarUrl;
    }

    @Nullable
    public String getBio() {
        return bio;
    }

    @NonNull
    public String getFriendshipStatus() {
        return friendshipStatus;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UserSearchModel that = (UserSearchModel) o;
        return uid.equals(that.uid)
                && Objects.equals(username, that.username)
                && displayName.equals(that.displayName)
                && Objects.equals(email, that.email)
                && Objects.equals(avatarUrl, that.avatarUrl)
                && Objects.equals(bio, that.bio)
                && friendshipStatus.equals(that.friendshipStatus);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uid, username, displayName, email, avatarUrl, bio, friendshipStatus);
    }
}
