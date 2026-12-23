package com.prosumerchat.app.ui.chatdetail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * MessageReactionPolicy — Quy tắc thuần Java cho thả cảm xúc (FR-03.04):
 * mỗi người tối đa 1 cảm xúc trên một tin; chọn lại đúng cảm xúc đó thì gỡ.
 * Firestore lưu {@code reactions: {uid: emoji}}; Room lưu chuỗi JSON của map này ở cột reactionsJson.
 */
public final class MessageReactionPolicy {

    /** Bộ cảm xúc hiển thị trên thanh chọn nhanh, theo thứ tự. */
    public static final List<String> EMOJIS = Collections.unmodifiableList(Arrays.asList(
            "👍", "❤️", "😂", "😮", "😢", "🙏"));

    /** Giới hạn độ dài một emoji (khớp firestore.rules). */
    public static final int MAX_EMOJI_LENGTH = 16;

    /** Một nhóm cảm xúc và số người đã thả. */
    public static final class Count {
        @NonNull public final String emoji;
        public final int count;

        Count(@NonNull String emoji, int count) {
            this.emoji = emoji;
            this.count = count;
        }
    }

    private MessageReactionPolicy() {
    }

    /**
     * Cảm xúc mới của người dùng sau khi chạm {@code tapped}: trả {@code null} nghĩa là gỡ cảm xúc.
     */
    @Nullable
    public static String nextReaction(@Nullable String currentMine, @NonNull String tapped) {
        if (tapped.equals(currentMine)) {
            return null;
        }
        return tapped;
    }

    public static boolean isAllowedEmoji(@Nullable String emoji) {
        return emoji != null && EMOJIS.contains(emoji);
    }

    public static boolean canReact(@Nullable String type,
                                   @Nullable String status,
                                   boolean isRecalled) {
        if (isRecalled) {
            return false;
        }
        boolean synced = "SENT".equals(status) || "DELIVERED".equals(status) || "SEEN".equals(status);
        boolean userType = "TEXT".equals(type) || "IMAGE".equals(type) || "VIDEO".equals(type)
                || "VOICE".equals(type) || "FILE".equals(type);
        return synced && userType;
    }

    @Nullable
    public static String myReaction(@Nullable Map<String, String> reactions, @Nullable String uid) {
        if (reactions == null || uid == null) {
            return null;
        }
        return reactions.get(uid);
    }

    /** Áp thay đổi của một người lên map (trả map mới, không sửa map cũ). */
    @NonNull
    public static Map<String, String> apply(@Nullable Map<String, String> reactions,
                                            @NonNull String uid,
                                            @Nullable String emoji) {
        Map<String, String> result = new TreeMap<>();
        if (reactions != null) {
            result.putAll(reactions);
        }
        if (emoji == null) {
            result.remove(uid);
        } else {
            result.put(uid, emoji);
        }
        return result;
    }

    /** Chỉ giữ cặp uid → emoji hợp lệ từ dữ liệu Firestore (Map&lt;String, Object&gt;). */
    @NonNull
    public static Map<String, String> sanitize(@Nullable Object raw) {
        Map<String, String> result = new TreeMap<>();
        if (!(raw instanceof Map<?, ?>)) {
            return result;
        }
        for (Map.Entry<?, ?> e : ((Map<?, ?>) raw).entrySet()) {
            Object k = e.getKey();
            Object v = e.getValue();
            if (k instanceof String && v instanceof String
                    && !((String) k).isEmpty()
                    && !((String) v).isEmpty()
                    && ((String) v).length() <= MAX_EMOJI_LENGTH) {
                result.put((String) k, (String) v);
            }
        }
        return result;
    }

    /** Gom theo emoji: nhiều người nhất lên trước, hoà thì theo thứ tự thanh chọn. */
    @NonNull
    public static List<Count> summarize(@Nullable Map<String, String> reactions) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (reactions != null) {
            for (String emoji : reactions.values()) {
                if (emoji == null || emoji.isEmpty()) {
                    continue;
                }
                Integer c = counts.get(emoji);
                counts.put(emoji, c == null ? 1 : c + 1);
            }
        }
        List<Count> list = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            list.add(new Count(e.getKey(), e.getValue()));
        }
        Collections.sort(list, (a, b) -> {
            if (a.count != b.count) {
                return Integer.compare(b.count, a.count);
            }
            return Integer.compare(order(a.emoji), order(b.emoji));
        });
        return list;
    }

    /** Ví dụ "👍 2 ❤️"; chuỗi rỗng khi không có cảm xúc nào. */
    @NonNull
    public static String formatSummary(@Nullable Map<String, String> reactions) {
        StringBuilder sb = new StringBuilder();
        for (Count c : summarize(reactions)) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(c.emoji);
            if (c.count > 1) {
                sb.append(' ').append(c.count);
            }
        }
        return sb.toString();
    }

    // ── Mã hoá JSON tối giản cho cột reactionsJson (chỉ chuỗi → chuỗi) ─────────

    @Nullable
    public static String encode(@Nullable Map<String, String> reactions) {
        if (reactions == null || reactions.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> e : new TreeMap<>(reactions).entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            appendQuoted(sb, e.getKey());
            sb.append(':');
            appendQuoted(sb, e.getValue());
        }
        return sb.append('}').toString();
    }

    @NonNull
    public static Map<String, String> decode(@Nullable String json) {
        Map<String, String> result = new TreeMap<>();
        if (json == null) {
            return result;
        }
        String s = json.trim();
        if (s.length() < 2 || s.charAt(0) != '{' || s.charAt(s.length() - 1) != '}') {
            return result;
        }
        int[] pos = {1};
        try {
            while (true) {
                skipSpaces(s, pos);
                if (pos[0] >= s.length() - 1) {
                    break;
                }
                String key = readQuoted(s, pos);
                skipSpaces(s, pos);
                expect(s, pos, ':');
                skipSpaces(s, pos);
                String value = readQuoted(s, pos);
                result.put(key, value);
                skipSpaces(s, pos);
                if (s.charAt(pos[0]) == ',') {
                    pos[0]++;
                } else {
                    break;
                }
            }
        } catch (RuntimeException malformed) {
            return new TreeMap<>();
        }
        return result;
    }

    private static int order(@NonNull String emoji) {
        int i = EMOJIS.indexOf(emoji);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    private static void appendQuoted(@NonNull StringBuilder sb, @NonNull String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        sb.append('"');
    }

    @NonNull
    private static String readQuoted(@NonNull String s, @NonNull int[] pos) {
        expect(s, pos, '"');
        StringBuilder sb = new StringBuilder();
        while (true) {
            char c = s.charAt(pos[0]++);
            if (c == '"') {
                return sb.toString();
            }
            if (c == '\\') {
                c = s.charAt(pos[0]++);
            }
            sb.append(c);
        }
    }

    private static void expect(@NonNull String s, @NonNull int[] pos, char c) {
        if (s.charAt(pos[0]) != c) {
            throw new IllegalArgumentException("Expected " + c);
        }
        pos[0]++;
    }

    private static void skipSpaces(@NonNull String s, @NonNull int[] pos) {
        while (pos[0] < s.length() && Character.isWhitespace(s.charAt(pos[0]))) {
            pos[0]++;
        }
    }
}
