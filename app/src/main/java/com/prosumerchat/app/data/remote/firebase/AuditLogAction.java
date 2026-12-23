package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Thẻ 4 — Mã hành động trong Nhật ký quản trị nhóm ({@code /chats/{chatId}/audit_logs}).
 * Chuỗi mã được lưu thẳng vào Firestore nên không được đổi tên sau khi phát hành.
 */
public final class AuditLogAction {

    public static final String MEMBER_ADDED = "MEMBER_ADDED";
    public static final String MEMBER_REMOVED = "MEMBER_REMOVED";
    public static final String MEMBER_LEFT = "MEMBER_LEFT";
    public static final String MODERATOR_ASSIGNED = "MODERATOR_ASSIGNED";
    public static final String MODERATOR_REVOKED = "MODERATOR_REVOKED";
    public static final String OWNER_TRANSFERRED = "OWNER_TRANSFERRED";
    public static final String ANNOUNCEMENT_ON = "ANNOUNCEMENT_ON";
    public static final String ANNOUNCEMENT_OFF = "ANNOUNCEMENT_OFF";
    public static final String SECURE_ON = "SECURE_ON";
    public static final String SECURE_OFF = "SECURE_OFF";
    public static final String NO_FORWARD_ON = "NO_FORWARD_ON";
    public static final String NO_FORWARD_OFF = "NO_FORWARD_OFF";
    /** Thẻ 7: công tắc "Chỉ quản trị viên được giao việc". */
    public static final String ADMIN_ONLY_TASKS_ON = "ADMIN_ONLY_TASKS_ON";
    public static final String ADMIN_ONLY_TASKS_OFF = "ADMIN_ONLY_TASKS_OFF";
    public static final String TITLE_CHANGED = "TITLE_CHANGED";
    public static final String AVATAR_CHANGED = "AVATAR_CHANGED";
    public static final String MESSAGE_PINNED = "MESSAGE_PINNED";
    public static final String MESSAGE_UNPINNED = "MESSAGE_UNPINNED";
    public static final String MESSAGE_DELETED = "MESSAGE_DELETED";

    /** Nhóm lọc trên màn Nhật ký quản trị. */
    public enum Category { ALL, MEMBERS, ROLES, SETTINGS, MESSAGES }

    private static final Set<String> MEMBERS = new HashSet<>(Arrays.asList(
            MEMBER_ADDED, MEMBER_REMOVED, MEMBER_LEFT));
    private static final Set<String> ROLES = new HashSet<>(Arrays.asList(
            MODERATOR_ASSIGNED, MODERATOR_REVOKED, OWNER_TRANSFERRED));
    private static final Set<String> SETTINGS = new HashSet<>(Arrays.asList(
            ANNOUNCEMENT_ON, ANNOUNCEMENT_OFF, SECURE_ON, SECURE_OFF, NO_FORWARD_ON, NO_FORWARD_OFF,
            ADMIN_ONLY_TASKS_ON, ADMIN_ONLY_TASKS_OFF,
            TITLE_CHANGED, AVATAR_CHANGED));
    private static final Set<String> MESSAGES = new HashSet<>(Arrays.asList(
            MESSAGE_PINNED, MESSAGE_UNPINNED, MESSAGE_DELETED));

    public static final Set<String> ALL_ACTIONS;

    static {
        Set<String> all = new HashSet<>();
        all.addAll(MEMBERS);
        all.addAll(ROLES);
        all.addAll(SETTINGS);
        all.addAll(MESSAGES);
        ALL_ACTIONS = Collections.unmodifiableSet(all);
    }

    /** Giới hạn độ dài khi ghi log, khớp {@code firestore.rules}. */
    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_EXTRA_LENGTH = 200;

    private AuditLogAction() {
    }

    public static boolean isKnown(@Nullable String action) {
        return action != null && ALL_ACTIONS.contains(action);
    }

    @NonNull
    public static Category categoryOf(@Nullable String action) {
        if (action == null) {
            return Category.ALL;
        }
        if (MEMBERS.contains(action)) {
            return Category.MEMBERS;
        }
        if (ROLES.contains(action)) {
            return Category.ROLES;
        }
        if (SETTINGS.contains(action)) {
            return Category.SETTINGS;
        }
        if (MESSAGES.contains(action)) {
            return Category.MESSAGES;
        }
        return Category.ALL;
    }

    public static boolean matches(@NonNull Category filter, @Nullable String action) {
        return filter == Category.ALL || categoryOf(action) == filter;
    }

    @NonNull
    public static String toggleAction(@NonNull String onAction, @NonNull String offAction, boolean enabled) {
        return enabled ? onAction : offAction;
    }

    /** Cắt chuỗi về một dòng, tối đa {@code max} ký tự; null/rỗng -> null. */
    @Nullable
    public static String clip(@Nullable String raw, int max) {
        if (raw == null) {
            return null;
        }
        String oneLine = raw.replace('\n', ' ').trim();
        if (oneLine.isEmpty()) {
            return null;
        }
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, Math.max(0, max - 1)).trim() + "…";
    }
}
