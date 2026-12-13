package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * MutualGroupItem — Thông tin tóm tắt một nhóm chat chung (type = GROUP)
 * giữa người dùng hiện tại và người dùng đang xem hồ sơ (FR-02.03).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class MutualGroupItem {

    @NonNull
    private final String chatId;
    @NonNull
    private final String title;
    @Nullable
    private final String avatarUrl;
    private final int memberCount;

    public MutualGroupItem(
            @NonNull String chatId,
            @NonNull String title,
            @Nullable String avatarUrl,
            int memberCount
    ) {
        this.chatId = chatId;
        this.title = title;
        this.avatarUrl = avatarUrl;
        this.memberCount = Math.max(0, memberCount);
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    @NonNull
    public String getTitle() {
        return title;
    }

    @Nullable
    public String getAvatarUrl() {
        return avatarUrl;
    }

    public int getMemberCount() {
        return memberCount;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MutualGroupItem)) return false;
        MutualGroupItem that = (MutualGroupItem) o;
        return memberCount == that.memberCount
                && chatId.equals(that.chatId)
                && title.equals(that.title)
                && Objects.equals(avatarUrl, that.avatarUrl);
    }

    @Override
    public int hashCode() {
        return Objects.hash(chatId, title, avatarUrl, memberCount);
    }
}
