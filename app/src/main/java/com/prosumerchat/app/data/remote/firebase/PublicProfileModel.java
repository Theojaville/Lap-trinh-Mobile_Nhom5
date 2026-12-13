package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * PublicProfileModel — Dữ liệu tổng hợp hiển thị trên PublicProfileActivity (FR-02.03):
 * hồ sơ từ /users/{uid}, biệt danh từ /users/{myUid}/contacts/{uid}, trạng thái kết bạn,
 * cài đặt quyền riêng tư (FR-07.04) và danh sách nhóm chat chung (Mutual Groups).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class PublicProfileModel {

    public static final String PRIVACY_EVERYONE = "EVERYONE";
    public static final String PRIVACY_FRIENDS = "FRIENDS";
    public static final String PRIVACY_NOBODY = "NOBODY";

    public static final String RELATION_NONE = "NONE";
    public static final String RELATION_ACCEPTED = "ACCEPTED";
    public static final String RELATION_PENDING_IN = "PENDING_IN";
    public static final String RELATION_PENDING_OUT = "PENDING_OUT";
    public static final String RELATION_BLOCKED = "BLOCKED";

    @NonNull
    private final String uid;
    @Nullable
    private final String username;
    @NonNull
    private final String displayName;
    @Nullable
    private final String nickname;
    @Nullable
    private final String email;
    @Nullable
    private final String avatarUrl;
    @Nullable
    private final String bio;
    @NonNull
    private final String avatarVisibility;
    @NonNull
    private final String lastSeenVisibility;
    @NonNull
    private final String relationStatus;
    @NonNull
    private final List<MutualGroupItem> mutualGroups;

    public PublicProfileModel(
            @NonNull String uid,
            @Nullable String username,
            @NonNull String displayName,
            @Nullable String nickname,
            @Nullable String email,
            @Nullable String avatarUrl,
            @Nullable String bio,
            @NonNull String avatarVisibility,
            @NonNull String lastSeenVisibility,
            @NonNull String relationStatus,
            @NonNull List<MutualGroupItem> mutualGroups
    ) {
        this.uid = uid;
        this.username = username;
        this.displayName = displayName;
        this.nickname = nickname;
        this.email = email;
        this.avatarUrl = avatarUrl;
        this.bio = bio;
        this.avatarVisibility = avatarVisibility;
        this.lastSeenVisibility = lastSeenVisibility;
        this.relationStatus = relationStatus;
        this.mutualGroups = Collections.unmodifiableList(new ArrayList<>(mutualGroups));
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
    public String getNickname() {
        return nickname;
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
    public String getAvatarVisibility() {
        return avatarVisibility;
    }

    @NonNull
    public String getLastSeenVisibility() {
        return lastSeenVisibility;
    }

    @NonNull
    public String getRelationStatus() {
        return relationStatus;
    }

    @NonNull
    public List<MutualGroupItem> getMutualGroups() {
        return mutualGroups;
    }

    public boolean isFriend() {
        return RELATION_ACCEPTED.equals(relationStatus);
    }

    public boolean isBlocked() {
        return RELATION_BLOCKED.equals(relationStatus);
    }

    @NonNull
    public PublicProfileModel withNickname(@Nullable String updatedNickname) {
        return new PublicProfileModel(
                uid,
                username,
                displayName,
                updatedNickname,
                email,
                avatarUrl,
                bio,
                avatarVisibility,
                lastSeenVisibility,
                relationStatus,
                mutualGroups
        );
    }

    @NonNull
    public PublicProfileModel withRelationStatus(@NonNull String updatedRelationStatus) {
        return new PublicProfileModel(
                uid,
                username,
                displayName,
                nickname,
                email,
                avatarUrl,
                bio,
                avatarVisibility,
                lastSeenVisibility,
                updatedRelationStatus,
                mutualGroups
        );
    }
}
