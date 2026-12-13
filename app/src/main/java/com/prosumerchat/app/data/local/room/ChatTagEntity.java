package com.prosumerchat.app.data.local.room;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

import java.util.Objects;

/**
 * ChatTagEntity — Thực thể nhãn (Tag) phân loại hội thoại (kiểu Zalo).
 * Người dùng có thể dùng các nhãn mặc định (Công việc, Gia đình, Bạn bè) hoặc tự tạo/sửa/xóa.
 */
@Entity(tableName = "chat_tags")
public class ChatTagEntity {

    @PrimaryKey
    @NonNull
    private String tagId;

    @NonNull
    private String name;

    @ColorInt
    private int colorInt;

    private long createdAt;

    public ChatTagEntity(@NonNull String tagId, @NonNull String name, @ColorInt int colorInt, long createdAt) {
        this.tagId = tagId;
        this.name = name;
        this.colorInt = colorInt;
        this.createdAt = createdAt;
    }

    @NonNull
    public String getTagId() {
        return tagId;
    }

    public void setTagId(@NonNull String tagId) {
        this.tagId = tagId;
    }

    @NonNull
    public String getName() {
        return name;
    }

    public void setName(@NonNull String name) {
        this.name = name;
    }

    @ColorInt
    public int getColorInt() {
        return colorInt;
    }

    public void setColorInt(@ColorInt int colorInt) {
        this.colorInt = colorInt;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ChatTagEntity)) return false;
        ChatTagEntity that = (ChatTagEntity) o;
        return colorInt == that.colorInt
                && createdAt == that.createdAt
                && tagId.equals(that.tagId)
                && name.equals(that.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tagId, name, colorInt, createdAt);
    }
}
