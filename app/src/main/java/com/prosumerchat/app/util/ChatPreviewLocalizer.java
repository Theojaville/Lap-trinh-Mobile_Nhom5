package com.prosumerchat.app.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * ChatPreviewLocalizer — Dòng xem trước tin nhắn được lưu sẵn thành chữ theo ngôn ngữ máy người gửi
 * (ví dụ "Tin nhắn này đã bị thu hồi", "[Hình ảnh]", "An đã tạo nhóm"). Khi hiển thị, nhận ra các chữ
 * cố định này (bản Việt lẫn Anh) và đổi sang ngôn ngữ đang chọn. Chữ người dùng tự gõ giữ nguyên.
 * Cách này đúng cả với dữ liệu cũ và với máy đang chạy bản app cũ.
 */
public final class ChatPreviewLocalizer {

    static final String RECALLED_VI = "Tin nhắn này đã bị thu hồi";
    static final String RECALLED_EN = "This message was recalled";
    private static final Set<String> RECALLED = new HashSet<>(Arrays.asList(
            RECALLED_VI, RECALLED_EN, "Tin nhắn đã thu hồi", "Tin nhắn đã bị thu hồi"));

    private static final String[][] EXACT = {
            {"[Hình ảnh]", "[Photo]"},
            {"[Ảnh HD]", "[HD photo]"},
            {"[Tin nhắn thoại]", "[Voice message]"},
            {"[Tin nhắn]", "[Message]"},
            {"[Tệp] Tài liệu", "[File] Document"},
            {"[Việc]", "[Task]"},
    };
    private static final String[][] PREFIX = {
            {"[Tệp] ", "[File] "},
            {"[Việc] ", "[Task] "},
    };
    private static final String[][] SUFFIX = {
            {" đã tạo nhóm", " created the group"},
    };

    private static final String SAVED_VI = "Kho lưu trữ cá nhân";
    private static final Set<String> SAVED_TITLES = new HashSet<>(Arrays.asList(
            "Saved Messages", "Saved messages", SAVED_VI, ""));

    private ChatPreviewLocalizer() {
    }

    @Nullable
    public static String localize(@Nullable String raw, boolean isVietnamese) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.isEmpty()) {
            return raw;
        }
        if (RECALLED.contains(text)) {
            return isVietnamese ? RECALLED_VI : RECALLED_EN;
        }
        int target = isVietnamese ? 0 : 1;
        for (String[] pair : EXACT) {
            if (text.equals(pair[0]) || text.equals(pair[1])) {
                return pair[target];
            }
        }
        for (String[] pair : PREFIX) {
            for (String p : pair) {
                if (text.startsWith(p) && text.length() > p.length()) {
                    return pair[target] + text.substring(p.length());
                }
            }
        }
        for (String[] pair : SUFFIX) {
            for (String s : pair) {
                if (text.endsWith(s) && text.length() > s.length()) {
                    return text.substring(0, text.length() - s.length()) + pair[target];
                }
            }
        }
        return raw;
    }

    /** Chat "Lưu trữ cá nhân" (type SAVED) luôn hiện tên theo ngôn ngữ đang chọn. */
    @NonNull
    public static String savedChatTitle(@Nullable String chatType,
                                        @Nullable String storedTitle,
                                        @NonNull String localizedLabel) {
        if ("SAVED".equals(chatType)
                && (storedTitle == null || SAVED_TITLES.contains(storedTitle.trim())
                || storedTitle.startsWith("saved_"))) {
            return localizedLabel;
        }
        return storedTitle != null ? storedTitle : "";
    }
}
