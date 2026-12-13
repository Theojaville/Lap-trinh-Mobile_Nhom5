package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Index;

/**
 * ChatMemberEntity — Thành viên và vai trò RBAC trong nhóm chat (FR-04.01, SRS mục 4.3).
 * Khóa kép: (chat_id, user_id).
 */
@Entity(
        tableName = "chat_members",
        primaryKeys = {"chat_id", "user_id"},
        indices = {
                @Index(value = {"chat_id"}),
                @Index(value = {"user_id"})
        }
)
public class ChatMemberEntity {

    public static final String ROLE_OWNER = "OWNER";
    public static final String ROLE_MODERATOR = "MODERATOR";
    public static final String ROLE_MEMBER = "MEMBER";

    @NonNull
    @ColumnInfo(name = "chat_id")
    private String chatId;

    @NonNull
    @ColumnInfo(name = "user_id")
    private String userId;

    @NonNull
    @ColumnInfo(name = "display_name")
    private String displayName;

    @Nullable
    @ColumnInfo(name = "avatar_url")
    private String avatarUrl;

    @NonNull
    @ColumnInfo(name = "role")
    private String role;

    @ColumnInfo(name = "joined_at")
    private long joinedAt;

    public ChatMemberEntity(
            @NonNull String chatId,
            @NonNull String userId,
            @NonNull String displayName,
            @Nullable String avatarUrl,
            @NonNull String role,
            long joinedAt
    ) {
        this.chatId = chatId;
        this.userId = userId;
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
        this.role = role;
        this.joinedAt = joinedAt;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    @NonNull
    public String getUserId() {
        return userId;
    }

    public void setUserId(@NonNull String userId) {
        this.userId = userId;
    }

    @NonNull
    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(@NonNull String displayName) {
        this.displayName = displayName;
    }

    @Nullable
    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(@Nullable String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }

    @NonNull
    public String getRole() {
        return role;
    }

    public void setRole(@NonNull String role) {
        this.role = role;
    }

    public long getJoinedAt() {
        return joinedAt;
    }

    public void setJoinedAt(long joinedAt) {
        this.joinedAt = joinedAt;
    }
}
