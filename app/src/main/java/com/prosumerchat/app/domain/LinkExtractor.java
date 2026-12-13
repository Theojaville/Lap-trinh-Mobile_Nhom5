package com.prosumerchat.app.domain;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trích xuất URL từ nội dung tin nhắn TEXT cho Tab "Liên kết (Links)" trong Shared Media (FR-05.04).
 */
public final class LinkExtractor {
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)",
            Pattern.CASE_INSENSITIVE
    );

    private LinkExtractor() {
    }

    @NonNull
    public static List<String> extractUrls(@Nullable String text) {
        List<String> result = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) {
            return result;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = URL_PATTERN.matcher(text);
        while (matcher.find()) {
            String url = matcher.group(1);
            if (url != null) {
                url = trimTrailingPunctuation(url);
                if (!url.isEmpty() && seen.add(url)) {
                    result.add(url);
                }
            }
        }
        return result;
    }

    @NonNull
    private static String trimTrailingPunctuation(@NonNull String url) {
        int end = url.length();
        while (end > 0) {
            char c = url.charAt(end - 1);
            if (c == '.' || c == ',' || c == ')' || c == ']' || c == ';' || c == '!' || c == '?') {
                end--;
            } else {
                break;
            }
        }
        return url.substring(0, end);
    }
}
