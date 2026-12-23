package com.prosumerchat.app.task;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Thẻ 7 — Thời gian & múi giờ của thẻ việc.
 *
 * <p>Nguyên tắc: mọi máy lưu cùng một thời điểm (epoch ms UTC / Firestore Timestamp), mỗi máy tự đổi ra
 * giờ địa phương khi hiển thị. Dùng mã vùng (America/New_York) để đúng giờ mùa hè. minSdk 25 nên dùng
 * {@link Calendar} / {@link TimeZone}, không dùng java.time.</p>
 */
public final class TaskTimePolicy {

    public static final long MINUTE_MS = 60_000L;
    public static final long HOUR_MS = 60L * MINUTE_MS;
    public static final long DAY_MS = 24L * HOUR_MS;
    /** Nhắc trước hạn 1 giờ và đúng hạn. */
    public static final long REMIND_BEFORE_MS = HOUR_MS;

    public enum DueState { NONE, UPCOMING, DUE_SOON, OVERDUE }

    public enum DueDay { TODAY, TOMORROW, YESTERDAY, OTHER }

    private TaskTimePolicy() {
    }

    /**
     * Đổi ngày giờ người giao chọn (theo múi giờ của họ) ra thời điểm chung.
     *
     * @param month 0–11 như {@link Calendar#MONTH}
     */
    public static long dueAtFromLocal(int year, int month, int day, int hour, int minute,
                                      @NonNull TimeZone assignerZone) {
        Calendar cal = Calendar.getInstance(assignerZone);
        cal.clear();
        cal.set(year, month, day, hour, minute, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** Chỉ chọn ngày → 23:59 theo giờ người giao. */
    public static long endOfDay(int year, int month, int day, @NonNull TimeZone assignerZone) {
        return dueAtFromLocal(year, month, day, 23, 59, assignerZone);
    }

    /** Hôm nay / Ngày mai / Hôm qua tính theo ngày trên máy người xem. */
    @NonNull
    public static DueDay dueDay(long dueAtMs, long nowMs, @NonNull TimeZone viewerZone) {
        int dueKey = dayKey(dueAtMs, viewerZone);
        if (dueKey == dayKey(nowMs, viewerZone)) {
            return DueDay.TODAY;
        }
        Calendar cal = Calendar.getInstance(viewerZone);
        cal.setTimeInMillis(nowMs);
        cal.add(Calendar.DAY_OF_YEAR, 1);
        if (dueKey == dayKey(cal.getTimeInMillis(), viewerZone)) {
            return DueDay.TOMORROW;
        }
        cal.setTimeInMillis(nowMs);
        cal.add(Calendar.DAY_OF_YEAR, -1);
        if (dueKey == dayKey(cal.getTimeInMillis(), viewerZone)) {
            return DueDay.YESTERDAY;
        }
        return DueDay.OTHER;
    }

    static int dayKey(long ms, @NonNull TimeZone zone) {
        Calendar cal = Calendar.getInstance(zone);
        cal.setTimeInMillis(ms);
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR);
    }

    /** "HH:mm" theo múi giờ cho trước. */
    @NonNull
    public static String formatClock(long ms, @NonNull TimeZone zone) {
        SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.ROOT);
        fmt.setTimeZone(zone);
        return fmt.format(new Date(ms));
    }

    /** "HH:mm dd/MM" (thêm năm nếu khác năm hiện tại của người xem). */
    @NonNull
    public static String formatClockAndDate(long ms, long nowMs, @NonNull TimeZone zone) {
        Calendar a = Calendar.getInstance(zone);
        a.setTimeInMillis(ms);
        Calendar b = Calendar.getInstance(zone);
        b.setTimeInMillis(nowMs);
        String pattern = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) ? "HH:mm dd/MM" : "HH:mm dd/MM/yyyy";
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.ROOT);
        fmt.setTimeZone(zone);
        return fmt.format(new Date(ms));
    }

    /**
     * Hạn chót theo giờ máy người xem: "Hôm nay 17:00", "Ngày mai 09:30", "17:00 23/12".
     */
    @NonNull
    public static String formatTaskDue(long dueAtMs, long nowMs, @NonNull TimeZone viewerZone, boolean isVi) {
        if (dueAtMs <= 0L) {
            return "";
        }
        String clock = formatClock(dueAtMs, viewerZone);
        switch (dueDay(dueAtMs, nowMs, viewerZone)) {
            case TODAY:
                return (isVi ? "Hôm nay " : "Today ") + clock;
            case TOMORROW:
                return (isVi ? "Ngày mai " : "Tomorrow ") + clock;
            case YESTERDAY:
                return (isVi ? "Hôm qua " : "Yesterday ") + clock;
            case OTHER:
            default:
                return formatClockAndDate(dueAtMs, nowMs, viewerZone);
        }
    }

    /**
     * Quá hạn / sắp tới hạn so với giờ server ước lượng (máy chỉnh sai giờ vẫn đúng).
     * Quá hạn là nhãn tính khi hiển thị, không lưu trên server; thẻ đã kết thúc không bị coi là quá hạn.
     */
    @NonNull
    public static DueState dueState(long dueAtMs, long serverNowMs, @Nullable String status) {
        if (dueAtMs <= 0L || TaskStatusPolicy.isTerminal(status)
                || TaskStatusPolicy.DECLINED.equals(status)) {
            return DueState.NONE;
        }
        if (TaskStatusPolicy.IN_REVIEW.equals(status)) {
            // Đã gửi duyệt: phần việc của người nhận đã xong, không gắn nhãn quá hạn
            return DueState.UPCOMING;
        }
        long left = dueAtMs - serverNowMs;
        if (left < 0L) {
            return DueState.OVERDUE;
        }
        return left <= DAY_MS ? DueState.DUE_SOON : DueState.UPCOMING;
    }

    /** "Còn 2 giờ" / "Quá hạn 3 ngày": giống nhau trên mọi máy vì chỉ phụ thuộc khoảng cách thời điểm. */
    @NonNull
    public static String formatRemaining(long dueAtMs, long serverNowMs, boolean isVi) {
        if (dueAtMs <= 0L) {
            return "";
        }
        long diff = dueAtMs - serverNowMs;
        boolean overdue = diff < 0L;
        long abs = Math.abs(diff);
        String amount;
        if (abs < HOUR_MS) {
            long minutes = Math.max(1L, abs / MINUTE_MS);
            amount = minutes + (isVi ? " phút" : (minutes == 1 ? " minute" : " minutes"));
        } else if (abs < DAY_MS) {
            long hours = abs / HOUR_MS;
            amount = hours + (isVi ? " giờ" : (hours == 1 ? " hour" : " hours"));
        } else {
            long days = abs / DAY_MS;
            amount = days + (isVi ? " ngày" : (days == 1 ? " day" : " days"));
        }
        if (overdue) {
            return isVi ? "Quá hạn " + amount : "Overdue by " + amount;
        }
        return isVi ? "Còn " + amount : amount + " left";
    }

    /** Múi giờ hợp lệ hay không (TimeZone.getTimeZone trả GMT khi mã lạ). */
    @Nullable
    public static TimeZone zoneOrNull(@Nullable String zoneId) {
        if (zoneId == null || zoneId.trim().isEmpty()) {
            return null;
        }
        TimeZone tz = TimeZone.getTimeZone(zoneId.trim());
        if ("GMT".equals(tz.getID()) && !"GMT".equalsIgnoreCase(zoneId.trim())) {
            return null;
        }
        return tz;
    }

    /**
     * Dòng phụ ở màn chi tiết khi giờ hai nơi lệch nhau tại đúng thời điểm hạn chót:
     * "17:00 23/12 theo giờ người giao". Trả null nếu cùng độ lệch (kể cả khác mã vùng).
     */
    @Nullable
    public static String assignerZoneLine(long dueAtMs, @Nullable String dueZoneId, @NonNull TimeZone viewerZone,
                                          long nowMs, boolean isVi) {
        if (dueAtMs <= 0L) {
            return null;
        }
        TimeZone assignerZone = zoneOrNull(dueZoneId);
        if (assignerZone == null || assignerZone.getOffset(dueAtMs) == viewerZone.getOffset(dueAtMs)) {
            return null;
        }
        String local = formatClockAndDate(dueAtMs, nowMs, assignerZone);
        return isVi ? local + " theo giờ người giao" : local + " in the assigner's time zone";
    }

    /**
     * Các thời điểm nhắc (giờ server): trước hạn 1 giờ và đúng hạn, chỉ lấy mốc còn ở tương lai.
     * Thẻ không còn chờ người nhận làm (gửi duyệt / kết thúc / từ chối) thì không nhắc.
     */
    @NonNull
    public static List<Long> reminderTimes(long dueAtMs, long serverNowMs, @Nullable String status) {
        List<Long> out = new ArrayList<>();
        if (dueAtMs <= 0L || !TaskStatusPolicy.isAwaitingAssignee(status)) {
            return out;
        }
        long before = dueAtMs - REMIND_BEFORE_MS;
        if (before > serverNowMs) {
            out.add(before);
        }
        if (dueAtMs > serverNowMs) {
            out.add(dueAtMs);
        }
        return out;
    }

    /** Giờ server ước lượng từ giờ máy + .info/serverTimeOffset. */
    public static long estimateServerNow(long localNowMs, long serverOffsetMs) {
        return localNowMs + serverOffsetMs;
    }

    /** Độ trễ (theo đồng hồ máy) để WorkManager chạy đúng thời điểm server {@code triggerServerMs}. */
    public static long delayUntil(long triggerServerMs, long serverNowMs) {
        return Math.max(0L, triggerServerMs - serverNowMs);
    }
}
