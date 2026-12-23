package com.prosumerchat.app.ui.sharedmedia;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.MessageEntity;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Thẻ 5 — Kho file nâng cao: tìm kiếm, lọc loại tài liệu / người gửi, sắp xếp, tài liệu ghim lên đầu.
 * Lọc trên danh sách đã nạp từ Room (không ghép từ khoá vào SQL), thuần Java để unit test.
 */
public final class SharedMediaFilterPolicy {

    public static final int MAX_PINNED_DOCS = 10;
    public static final int MAX_QUERY_LENGTH = 100;
    public static final long SEARCH_DEBOUNCE_MS = 300L;

    public enum DocType { ALL, PDF, WORD, EXCEL, POWERPOINT, ZIP, OTHER }

    public enum SortOrder { NEWEST, OLDEST, NAME, SIZE }

    /** Bộ lọc đang chọn (bất biến). */
    public static final class FilterState {
        @NonNull
        public final String query;
        @NonNull
        public final DocType docType;
        @Nullable
        public final String senderId;
        @NonNull
        public final SortOrder sort;

        public FilterState(@Nullable String query, @NonNull DocType docType,
                           @Nullable String senderId, @NonNull SortOrder sort) {
            this.query = normalizeQuery(query);
            this.docType = docType;
            this.senderId = senderId != null && !senderId.trim().isEmpty() ? senderId : null;
            this.sort = sort;
        }

        @NonNull
        public static FilterState initial() {
            return new FilterState("", DocType.ALL, null, SortOrder.NEWEST);
        }

        public boolean isFiltering() {
            return !query.isEmpty() || docType != DocType.ALL || senderId != null;
        }

        @NonNull
        public FilterState withQuery(@Nullable String q) {
            return new FilterState(q, docType, senderId, sort);
        }

        @NonNull
        public FilterState withDocType(@NonNull DocType t) {
            return new FilterState(query, t, senderId, sort);
        }

        @NonNull
        public FilterState withSender(@Nullable String uid) {
            return new FilterState(query, docType, uid, sort);
        }

        @NonNull
        public FilterState withSort(@NonNull SortOrder s) {
            return new FilterState(query, docType, senderId, s);
        }

        @NonNull
        public FilterState cleared() {
            return new FilterState("", DocType.ALL, null, sort);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof FilterState)) {
                return false;
            }
            FilterState that = (FilterState) o;
            return query.equals(that.query) && docType == that.docType
                    && Objects.equals(senderId, that.senderId) && sort == that.sort;
        }

        @Override
        public int hashCode() {
            return Objects.hash(query, docType, senderId, sort);
        }
    }

    /** Kết quả tab Tài liệu: mục "Đã ghim" tách riêng ở đầu. */
    public static final class DocResult {
        @NonNull
        public final List<MessageEntity> pinned;
        @NonNull
        public final List<MessageEntity> others;

        DocResult(@NonNull List<MessageEntity> pinned, @NonNull List<MessageEntity> others) {
            this.pinned = pinned;
            this.others = others;
        }

        public boolean isEmpty() {
            return pinned.isEmpty() && others.isEmpty();
        }
    }

    private SharedMediaFilterPolicy() {
    }

    /** Chữ thường, bỏ dấu tiếng Việt, gộp khoảng trắng, bỏ ký tự đại diện SQL và giới hạn độ dài. */
    @NonNull
    public static String normalizeQuery(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.replace('%', ' ').replace('_', ' ').replace('\n', ' ').trim()
                .replaceAll("\\s+", " ");
        if (cleaned.length() > MAX_QUERY_LENGTH) {
            cleaned = cleaned.substring(0, MAX_QUERY_LENGTH).trim();
        }
        return fold(cleaned);
    }

    @NonNull
    static String fold(@NonNull String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('đ', 'd');
        return Normalizer.normalize(lower, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    /** Nhận loại tài liệu từ đuôi tệp (ưu tiên) rồi tới MIME. */
    @NonNull
    public static DocType docTypeOf(@Nullable String fileName, @Nullable String mimeType) {
        String ext = extensionOf(fileName);
        switch (ext) {
            case "pdf":
                return DocType.PDF;
            case "doc":
            case "docx":
            case "odt":
            case "rtf":
                return DocType.WORD;
            case "xls":
            case "xlsx":
            case "ods":
            case "csv":
                return DocType.EXCEL;
            case "ppt":
            case "pptx":
            case "odp":
                return DocType.POWERPOINT;
            case "zip":
            case "rar":
            case "7z":
            case "tar":
            case "gz":
                return DocType.ZIP;
            default:
                break;
        }
        String mime = mimeType != null ? mimeType.toLowerCase(Locale.ROOT).trim() : "";
        if (mime.isEmpty()) {
            return DocType.OTHER;
        }
        if (mime.equals("application/pdf")) {
            return DocType.PDF;
        }
        if (mime.contains("msword") || mime.contains("wordprocessingml") || mime.contains("opendocument.text")) {
            return DocType.WORD;
        }
        if (mime.contains("ms-excel") || mime.contains("spreadsheetml") || mime.equals("text/csv")) {
            return DocType.EXCEL;
        }
        if (mime.contains("ms-powerpoint") || mime.contains("presentationml")) {
            return DocType.POWERPOINT;
        }
        if (mime.contains("zip") || mime.contains("rar") || mime.contains("7z") || mime.contains("x-tar")
                || mime.contains("gzip")) {
            return DocType.ZIP;
        }
        return DocType.OTHER;
    }

    @NonNull
    static String extensionOf(@Nullable String fileName) {
        if (fileName == null) {
            return "";
        }
        String name = fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Tên miền của link (bỏ "www."), rỗng nếu không đọc được. */
    @NonNull
    public static String domainOf(@Nullable String url) {
        if (url == null) {
            return "";
        }
        String s = url.trim().toLowerCase(Locale.ROOT);
        int scheme = s.indexOf("://");
        if (scheme >= 0) {
            s = s.substring(scheme + 3);
        }
        int end = s.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = s.indexOf(c);
            if (i >= 0 && i < end) {
                end = i;
            }
        }
        s = s.substring(0, end);
        int at = s.lastIndexOf('@');
        if (at >= 0) {
            s = s.substring(at + 1);
        }
        return s.startsWith("www.") ? s.substring(4) : s;
    }

    /** Có chứa từ khoá (đã chuẩn hoá) trong bất kỳ trường nào không. Từ khoá rỗng = khớp. */
    public static boolean matchesQuery(@NonNull String normalizedQuery, @Nullable String... fields) {
        if (normalizedQuery.isEmpty()) {
            return true;
        }
        if (fields == null) {
            return false;
        }
        for (String f : fields) {
            if (f != null && fold(f).contains(normalizedQuery)) {
                return true;
            }
        }
        return false;
    }

    /** Ảnh / âm thanh: lọc theo người gửi và từ khoá (tên người gửi, tên tệp), giữ thứ tự mới nhất trước. */
    @NonNull
    public static List<MessageEntity> filterMedia(@Nullable List<MessageEntity> source, @NonNull FilterState state) {
        List<MessageEntity> out = new ArrayList<>();
        if (source == null) {
            return out;
        }
        for (MessageEntity m : source) {
            if (state.senderId != null && !state.senderId.equals(m.getSenderId())) {
                continue;
            }
            if (!matchesQuery(state.query, m.getFileName(), m.getSenderName())) {
                continue;
            }
            out.add(m);
        }
        sort(out, state.sort);
        return out;
    }

    /** Tài liệu: lọc loại, người gửi, từ khoá; sắp xếp; tách tệp ghim (tối đa {@link #MAX_PINNED_DOCS}) lên đầu. */
    @NonNull
    public static DocResult filterDocuments(@Nullable List<MessageEntity> source, @NonNull FilterState state) {
        List<MessageEntity> pinned = new ArrayList<>();
        List<MessageEntity> others = new ArrayList<>();
        if (source == null) {
            return new DocResult(pinned, others);
        }
        List<MessageEntity> matched = new ArrayList<>();
        for (MessageEntity m : source) {
            if (state.docType != DocType.ALL && docTypeOf(m.getFileName(), m.getMimeType()) != state.docType) {
                continue;
            }
            if (state.senderId != null && !state.senderId.equals(m.getSenderId())) {
                continue;
            }
            if (!matchesQuery(state.query, m.getFileName(), m.getSenderName())) {
                continue;
            }
            matched.add(m);
        }
        // Hạn mức 10 tệp ghim lấy theo tệp mới nhất, không phụ thuộc thứ tự nguồn
        sort(matched, SortOrder.NEWEST);
        for (MessageEntity m : matched) {
            if (m.isDocPinned() && pinned.size() < MAX_PINNED_DOCS) {
                pinned.add(m);
            } else {
                others.add(m);
            }
        }
        sort(pinned, state.sort);
        sort(others, state.sort);
        return new DocResult(pinned, others);
    }

    /** Một link trong tab Liên kết. */
    public static final class LinkItem {
        @NonNull
        public final String url;
        @Nullable
        public final String senderId;
        @NonNull
        public final String senderName;
        public final long timestampMs;

        public LinkItem(@NonNull String url, @Nullable String senderId, @NonNull String senderName, long timestampMs) {
            this.url = url;
            this.senderId = senderId;
            this.senderName = senderName;
            this.timestampMs = timestampMs;
        }
    }

    /** Liên kết: tìm theo URL, tên miền hoặc người gửi; lọc người gửi; mới / cũ trước. */
    @NonNull
    public static List<LinkItem> filterLinks(@Nullable List<LinkItem> source, @NonNull FilterState state) {
        List<LinkItem> out = new ArrayList<>();
        if (source == null) {
            return out;
        }
        for (LinkItem link : source) {
            if (state.senderId != null && !state.senderId.equals(link.senderId)) {
                continue;
            }
            if (!matchesQuery(state.query, link.url, domainOf(link.url), link.senderName)) {
                continue;
            }
            out.add(link);
        }
        Comparator<LinkItem> byTime = (a, b) -> Long.compare(b.timestampMs, a.timestampMs);
        switch (state.sort) {
            case OLDEST:
                Collections.sort(out, (a, b) -> Long.compare(a.timestampMs, b.timestampMs));
                break;
            case NAME:
                Collections.sort(out, (a, b) -> domainOf(a.url).compareTo(domainOf(b.url)));
                break;
            case NEWEST:
            case SIZE:
            default:
                Collections.sort(out, byTime);
                break;
        }
        return out;
    }

    static void sort(@NonNull List<MessageEntity> list, @NonNull SortOrder order) {
        Comparator<MessageEntity> newest = (a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp());
        switch (order) {
            case OLDEST:
                Collections.sort(list, (a, b) -> Long.compare(a.getTimestamp(), b.getTimestamp()));
                break;
            case NAME:
                Collections.sort(list, (a, b) -> {
                    int c = fold(nameOf(a)).compareTo(fold(nameOf(b)));
                    return c != 0 ? c : newest.compare(a, b);
                });
                break;
            case SIZE:
                Collections.sort(list, (a, b) -> {
                    int c = Long.compare(b.getFileSize(), a.getFileSize());
                    return c != 0 ? c : newest.compare(a, b);
                });
                break;
            case NEWEST:
            default:
                Collections.sort(list, newest);
                break;
        }
    }

    @NonNull
    private static String nameOf(@NonNull MessageEntity m) {
        return m.getFileName() != null ? m.getFileName() : "";
    }

    /** Danh sách người gửi duy nhất (uid -> tên) theo thứ tự xuất hiện, cho hộp chọn "Người gửi". */
    @NonNull
    public static Map<String, String> sendersOf(@Nullable List<MessageEntity> source) {
        Map<String, String> senders = new LinkedHashMap<>();
        if (source == null) {
            return senders;
        }
        for (MessageEntity m : source) {
            String uid = m.getSenderId();
            if (uid == null || uid.isEmpty() || senders.containsKey(uid)) {
                continue;
            }
            String name = m.getSenderName() != null && !m.getSenderName().trim().isEmpty()
                    ? m.getSenderName().trim() : uid;
            senders.put(uid, name);
        }
        return senders;
    }

    public static boolean canPinMore(int currentPinnedCount) {
        return currentPinnedCount < MAX_PINNED_DOCS;
    }
}
