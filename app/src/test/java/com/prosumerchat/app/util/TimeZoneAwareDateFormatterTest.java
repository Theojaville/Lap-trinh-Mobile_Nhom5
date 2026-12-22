package com.prosumerchat.app.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

public class TimeZoneAwareDateFormatterTest {

    @Test
    public void sameUtcTimestamp_formatsCorrectlyForVietnamAndNewYorkAcrossDst() {
        // 2026-01-15 12:00:00 UTC -> VN (UTC+7): 19:00; NY (EST, UTC-5): 07:00
        Calendar winterUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        winterUtc.set(2026, Calendar.JANUARY, 15, 12, 0, 0);
        winterUtc.set(Calendar.MILLISECOND, 0);
        long winterTs = winterUtc.getTimeInMillis();

        TimeZone vnTz = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
        TimeZone nyTz = TimeZone.getTimeZone("America/New_York");

        assertEquals("19:00", TimeZoneAwareDateFormatter.formatMessageTime(winterTs, winterTs, vnTz, Locale.US));
        assertEquals("07:00", TimeZoneAwareDateFormatter.formatMessageTime(winterTs, winterTs, nyTz, Locale.US));

        // 2026-07-15 12:00:00 UTC -> VN (UTC+7): 19:00; NY (EDT, UTC-4): 08:00 (DST active!)
        Calendar summerUtc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        summerUtc.set(2026, Calendar.JULY, 15, 12, 0, 0);
        summerUtc.set(Calendar.MILLISECOND, 0);
        long summerTs = summerUtc.getTimeInMillis();

        assertEquals("19:00", TimeZoneAwareDateFormatter.formatMessageTime(summerTs, summerTs, vnTz, Locale.US));
        assertEquals("08:00", TimeZoneAwareDateFormatter.formatMessageTime(summerTs, summerTs, nyTz, Locale.US));
    }

    @Test
    public void isYesterday_handlesDst23HourDayTransition() {
        TimeZone nyTz = TimeZone.getTimeZone("America/New_York");
        // 2026-03-08 là ngày Spring Forward (23 giờ) ở New York
        Calendar march8 = Calendar.getInstance(nyTz);
        march8.set(2026, Calendar.MARCH, 8, 10, 0, 0);
        Calendar march9 = Calendar.getInstance(nyTz);
        march9.set(2026, Calendar.MARCH, 9, 10, 0, 0);

        assertTrue(TimeZoneAwareDateFormatter.isYesterday(march8.getTimeInMillis(), march9.getTimeInMillis(), nyTz));
        assertFalse(TimeZoneAwareDateFormatter.isSameDay(march8.getTimeInMillis(), march9.getTimeInMillis(), nyTz));
    }
}
