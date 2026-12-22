package com.prosumerchat.app.util;

import androidx.annotation.NonNull;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * TimeZoneAwareDateFormatter — Định dạng thời gian lưu theo UTC epoch ms
 * sang đúng múi giờ & quy tắc DST (giờ mùa hè/mùa đông) hiện hành của thiết bị.
 *
 * Không giữ SimpleDateFormat/Calendar cố định TimeZone trong ThreadLocal để luôn
 * phản hồi tức thì khi người dùng đổi múi giờ hoặc qua mốc DST.
 */
public final class TimeZoneAwareDateFormatter {

    private TimeZoneAwareDateFormatter() {
    }

    @NonNull
    public static String formatMessageTime(long timestampMs, long nowMs,
                                           @NonNull TimeZone timeZone, @NonNull Locale locale) {
        if (timestampMs <= 0L) {
            return "";
        }
        String pattern = isSameDay(timestampMs, nowMs, timeZone) ? "HH:mm" : "dd/MM HH:mm";
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, locale);
        fmt.setTimeZone(timeZone);
        return fmt.format(new Date(timestampMs));
    }

    @NonNull
    public static String formatMessageTime(long timestampMs) {
        return formatMessageTime(
                timestampMs,
                System.currentTimeMillis(),
                TimeZone.getDefault(),
                Locale.getDefault()
        );
    }

    @NonNull
    public static String formatFullDate(long timestampMs,
                                          @NonNull TimeZone timeZone, @NonNull Locale locale) {
        if (timestampMs <= 0L) {
            return "";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy", locale);
        fmt.setTimeZone(timeZone);
        return fmt.format(new Date(timestampMs));
    }

    @NonNull
    public static String formatChatListTimestamp(long timestampMs, long nowMs,
                                                   @NonNull TimeZone timeZone, @NonNull Locale locale) {
        if (timestampMs <= 0L) {
            return "";
        }
        if (isSameDay(timestampMs, nowMs, timeZone)) {
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", locale);
            fmt.setTimeZone(timeZone);
            return fmt.format(new Date(timestampMs));
        }
        if (isYesterday(timestampMs, nowMs, timeZone)) {
            return locale.getLanguage().startsWith("vi") ? "Hôm qua" : "Yesterday";
        }
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM", locale);
        fmt.setTimeZone(timeZone);
        return fmt.format(new Date(timestampMs));
    }

    public static boolean isSameDay(long tsA, long tsB, @NonNull TimeZone timeZone) {
        Calendar calA = Calendar.getInstance(timeZone);
        calA.setTimeInMillis(tsA);
        Calendar calB = Calendar.getInstance(timeZone);
        calB.setTimeInMillis(tsB);
        return calA.get(Calendar.YEAR) == calB.get(Calendar.YEAR)
                && calA.get(Calendar.DAY_OF_YEAR) == calB.get(Calendar.DAY_OF_YEAR);
    }

    public static boolean isYesterday(long timestampMs, long nowMs, @NonNull TimeZone timeZone) {
        Calendar yesterday = Calendar.getInstance(timeZone);
        yesterday.setTimeInMillis(nowMs);
        yesterday.add(Calendar.DAY_OF_YEAR, -1);

        Calendar target = Calendar.getInstance(timeZone);
        target.setTimeInMillis(timestampMs);
        return yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR)
                && yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR);
    }

    public static int getDayKey(long timestampMs, @NonNull TimeZone timeZone) {
        Calendar cal = Calendar.getInstance(timeZone);
        cal.setTimeInMillis(timestampMs);
        return cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR);
    }

    /** Thẻ 7: hạn chót thẻ việc theo múi giờ máy người xem ("Hôm nay 17:00", "Ngày mai 09:30", "17:00 23/12"). */
    @NonNull
    public static String formatTaskDue(long dueAtMs, long nowMs, @NonNull TimeZone viewerZone, boolean isVi) {
        return com.prosumerchat.app.task.TaskTimePolicy.formatTaskDue(dueAtMs, nowMs, viewerZone, isVi);
    }
}
