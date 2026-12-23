package com.prosumerchat.app.security;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * LinkedDevicePolicy — Quy tắc thuần Java cho màn "Thiết bị đang hoạt động" (Thẻ 8):
 * lọc phiên đã thu hồi, đưa máy hiện tại lên đầu và chia mốc "hoạt động lần cuối".
 */
public final class LinkedDevicePolicy {

    public static final long MINUTE_MS = 60_000L;
    public static final long HOUR_MS = 60L * MINUTE_MS;
    public static final long DAY_MS = 24L * HOUR_MS;
    /** Quá 7 ngày thì hiện ngày tháng thay vì "x ngày trước". */
    public static final int MAX_RELATIVE_DAYS = 7;

    /** Một phiên đăng nhập, đọc từ /users/{uid}/sessions/{sessionId}. */
    public static final class LinkedDevice {
        @NonNull public final String sessionId;
        @NonNull public final String deviceName;
        @NonNull public final String osVersion;
        public final long lastActiveMs;
        public final boolean revoked;
        public final boolean current;

        public LinkedDevice(@NonNull String sessionId,
                            @Nullable String deviceName,
                            @Nullable String osVersion,
                            long lastActiveMs,
                            boolean revoked,
                            boolean current) {
            this.sessionId = sessionId;
            this.deviceName = deviceName != null ? deviceName.trim() : "";
            this.osVersion = osVersion != null ? osVersion.trim() : "";
            this.lastActiveMs = lastActiveMs;
            this.revoked = revoked;
            this.current = current;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof LinkedDevice)) return false;
            LinkedDevice that = (LinkedDevice) o;
            return lastActiveMs == that.lastActiveMs
                    && revoked == that.revoked
                    && current == that.current
                    && sessionId.equals(that.sessionId)
                    && deviceName.equals(that.deviceName)
                    && osVersion.equals(that.osVersion);
        }

        @Override
        public int hashCode() {
            return Objects.hash(sessionId, deviceName, osVersion, lastActiveMs, revoked, current);
        }
    }

    public enum LastActiveUnit {
        JUST_NOW,
        MINUTES,
        HOURS,
        DAYS,
        DATE,
        UNKNOWN
    }

    /** Kết quả chia mốc; {@code amount} chỉ có nghĩa với MINUTES / HOURS / DAYS. */
    public static final class LastActive {
        @NonNull public final LastActiveUnit unit;
        public final long amount;

        LastActive(@NonNull LastActiveUnit unit, long amount) {
            this.unit = unit;
            this.amount = amount;
        }
    }

    private LinkedDevicePolicy() {
    }

    /**
     * Bỏ phiên đã thu hồi, máy hiện tại lên đầu, còn lại theo lần hoạt động gần nhất.
     */
    @NonNull
    public static List<LinkedDevice> sortForDisplay(@Nullable List<LinkedDevice> devices) {
        List<LinkedDevice> result = new ArrayList<>();
        if (devices == null) {
            return result;
        }
        for (LinkedDevice d : devices) {
            if (d != null && !d.revoked) {
                result.add(d);
            }
        }
        Collections.sort(result, (a, b) -> {
            if (a.current != b.current) {
                return a.current ? -1 : 1;
            }
            int byTime = Long.compare(b.lastActiveMs, a.lastActiveMs);
            return byTime != 0 ? byTime : a.sessionId.compareTo(b.sessionId);
        });
        return result;
    }

    /** Số máy khác (không tính máy hiện tại) còn đăng nhập. */
    public static int countOtherActive(@Nullable List<LinkedDevice> devices) {
        int count = 0;
        for (LinkedDevice d : sortForDisplay(devices)) {
            if (!d.current) {
                count++;
            }
        }
        return count;
    }

    /** Chỉ cho đăng xuất từ xa máy khác và chưa bị thu hồi. */
    public static boolean canRevoke(@Nullable LinkedDevice device) {
        return device != null && !device.current && !device.revoked;
    }

    @NonNull
    public static LastActive describeLastActive(long nowMs, long lastActiveMs) {
        if (lastActiveMs <= 0L) {
            return new LastActive(LastActiveUnit.UNKNOWN, 0);
        }
        long diff = Math.max(0L, nowMs - lastActiveMs); // đồng hồ máy lệch về trước: coi như vừa xong
        if (diff < MINUTE_MS) {
            return new LastActive(LastActiveUnit.JUST_NOW, 0);
        }
        if (diff < HOUR_MS) {
            return new LastActive(LastActiveUnit.MINUTES, diff / MINUTE_MS);
        }
        if (diff < DAY_MS) {
            return new LastActive(LastActiveUnit.HOURS, diff / HOUR_MS);
        }
        long days = diff / DAY_MS;
        if (days <= MAX_RELATIVE_DAYS) {
            return new LastActive(LastActiveUnit.DAYS, days);
        }
        return new LastActive(LastActiveUnit.DATE, 0);
    }
}
