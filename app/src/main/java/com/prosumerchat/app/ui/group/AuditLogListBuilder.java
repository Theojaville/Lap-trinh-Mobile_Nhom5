package com.prosumerchat.app.ui.group;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.data.remote.firebase.AuditLogEntry;
import com.prosumerchat.app.util.TimeZoneAwareDateFormatter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;

/**
 * Thẻ 4 — Dựng danh sách hiển thị Nhật ký quản trị: lọc theo nhóm chip, bỏ dòng trùng, chèn tiêu đề ngày
 * (theo múi giờ của máy). Thuần Java để unit test.
 */
public final class AuditLogListBuilder {

    public static final class Row {
        public static final int TYPE_HEADER = 0;
        public static final int TYPE_ENTRY = 1;

        public final int type;
        /** Giờ của dòng (với tiêu đề: giờ dòng đầu tiên trong ngày). */
        public final long timestampMs;
        @Nullable
        public final AuditLogEntry entry;

        private Row(int type, long timestampMs, @Nullable AuditLogEntry entry) {
            this.type = type;
            this.timestampMs = timestampMs;
            this.entry = entry;
        }

        @NonNull
        public String stableKey() {
            return type == TYPE_HEADER ? "h_" + timestampMs : "e_" + (entry != null ? entry.getLogId() : "");
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Row)) {
                return false;
            }
            Row row = (Row) o;
            return type == row.type && timestampMs == row.timestampMs && Objects.equals(entry, row.entry);
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, timestampMs, entry);
        }
    }

    private AuditLogListBuilder() {
    }

    /**
     * @param entries các dòng đã tải, mới nhất trước (đúng thứ tự Firestore trả về)
     */
    @NonNull
    public static List<Row> build(@NonNull List<AuditLogEntry> entries,
                                  @NonNull AuditLogAction.Category filter,
                                  @NonNull TimeZone timeZone) {
        List<Row> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int lastDayKey = Integer.MIN_VALUE;
        for (AuditLogEntry entry : entries) {
            if (!seen.add(entry.getLogId()) || !AuditLogAction.matches(filter, entry.getAction())) {
                continue;
            }
            int dayKey = TimeZoneAwareDateFormatter.getDayKey(entry.getTimestampMs(), timeZone);
            if (dayKey != lastDayKey) {
                rows.add(new Row(Row.TYPE_HEADER, entry.getTimestampMs(), null));
                lastDayKey = dayKey;
            }
            rows.add(new Row(Row.TYPE_ENTRY, entry.getTimestampMs(), entry));
        }
        return rows;
    }

    /** Số dòng nhật ký (không tính tiêu đề) sau khi lọc. */
    public static int countEntries(@NonNull List<Row> rows) {
        int count = 0;
        for (Row row : rows) {
            if (row.type == Row.TYPE_ENTRY) {
                count++;
            }
        }
        return count;
    }
}
