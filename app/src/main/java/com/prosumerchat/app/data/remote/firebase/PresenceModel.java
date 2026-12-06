package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;

import java.util.Objects;

/**
 * PresenceModel — Model bất biến biểu diễn trạng thái hoạt động realtime (Online / Last seen)
 * của một người dùng đọc từ Firebase Realtime Database (/presence/{uid}).
 *
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public final class PresenceModel {

    @NonNull
    private final String uid;

    private final boolean online;

    private final long lastSeen;

    public PresenceModel(@NonNull String uid, boolean online, long lastSeen) {
        this.uid = uid;
        this.online = online;
        this.lastSeen = lastSeen;
    }

    @NonNull
    public static PresenceModel offline(@NonNull String uid) {
        return new PresenceModel(uid, false, 0L);
    }

    @NonNull
    public String getUid() {
        return uid;
    }

    public boolean isOnline() {
        return online;
    }

    public long getLastSeen() {
        return lastSeen;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PresenceModel that = (PresenceModel) o;
        return online == that.online
                && lastSeen == that.lastSeen
                && uid.equals(that.uid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(uid, online, lastSeen);
    }
}
