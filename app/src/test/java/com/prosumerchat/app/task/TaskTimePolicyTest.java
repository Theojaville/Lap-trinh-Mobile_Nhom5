package com.prosumerchat.app.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;

public class TaskTimePolicyTest {

    private static final TimeZone VN = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    private static final TimeZone TOKYO = TimeZone.getTimeZone("Asia/Tokyo");
    private static final TimeZone NEW_YORK = TimeZone.getTimeZone("America/New_York");
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    private static long utc(int y, int m, int d, int h, int min) {
        return TaskTimePolicy.dueAtFromLocal(y, m, d, h, min, UTC);
    }

    @Test
    public void sameInstant_showsLocalClockOnEachDevice_winter() {
        // Người giao ở Việt Nam chọn 17:00 23/12
        long due = TaskTimePolicy.dueAtFromLocal(2026, Calendar.DECEMBER, 23, 17, 0, VN);
        assertEquals(utc(2026, Calendar.DECEMBER, 23, 10, 0), due);
        long now = utc(2026, Calendar.DECEMBER, 1, 0, 0);
        assertEquals("17:00 23/12", TaskTimePolicy.formatClockAndDate(due, now, VN));
        assertEquals("19:00 23/12", TaskTimePolicy.formatClockAndDate(due, now, TOKYO));
        assertEquals("05:00 23/12", TaskTimePolicy.formatClockAndDate(due, now, NEW_YORK));
    }

    @Test
    public void sameInstant_followsDaylightSaving_summer() {
        long due = TaskTimePolicy.dueAtFromLocal(2026, Calendar.JUNE, 23, 17, 0, VN);
        long now = utc(2026, Calendar.JUNE, 1, 0, 0);
        assertEquals("19:00 23/06", TaskTimePolicy.formatClockAndDate(due, now, TOKYO));
        // New York đang giờ mùa hè (UTC-4)
        assertEquals("06:00 23/06", TaskTimePolicy.formatClockAndDate(due, now, NEW_YORK));
    }

    @Test
    public void dayLabels_useViewerCalendar_acrossMidnight() {
        // 06:00 24/12 ở Việt Nam = 23:00 23/12 UTC = 18:00 23/12 ở New York
        long due = TaskTimePolicy.dueAtFromLocal(2026, Calendar.DECEMBER, 24, 6, 0, VN);
        long now = utc(2026, Calendar.DECEMBER, 23, 12, 0); // 19:00 23/12 VN, 07:00 23/12 NY
        assertEquals(TaskTimePolicy.DueDay.TOMORROW, TaskTimePolicy.dueDay(due, now, VN));
        assertEquals(TaskTimePolicy.DueDay.TODAY, TaskTimePolicy.dueDay(due, now, NEW_YORK));
        assertEquals("Ngày mai 06:00", TaskTimePolicy.formatTaskDue(due, now, VN, true));
        assertEquals("Today 18:00", TaskTimePolicy.formatTaskDue(due, now, NEW_YORK, false));
        assertEquals("", TaskTimePolicy.formatTaskDue(0L, now, VN, true));
    }

    @Test
    public void dateOnly_meansEndOfDayInAssignerZone() {
        long due = TaskTimePolicy.endOfDay(2026, Calendar.DECEMBER, 23, VN);
        assertEquals(utc(2026, Calendar.DECEMBER, 23, 16, 59), due);
        assertEquals("23:59", TaskTimePolicy.formatClock(due, VN));
        assertEquals("01:59", TaskTimePolicy.formatClock(due, TOKYO));
    }

    @Test
    public void remaining_isIdenticalOnEveryDevice_andUsesServerClock() {
        long due = utc(2026, Calendar.DECEMBER, 23, 10, 0);
        long serverNow = utc(2026, Calendar.DECEMBER, 23, 8, 0);
        assertEquals("Còn 2 giờ", TaskTimePolicy.formatRemaining(due, serverNow, true));
        assertEquals("2 hours left", TaskTimePolicy.formatRemaining(due, serverNow, false));
        assertEquals("Còn 30 phút", TaskTimePolicy.formatRemaining(due, due - 30 * TaskTimePolicy.MINUTE_MS, true));
        assertEquals("Quá hạn 3 ngày", TaskTimePolicy.formatRemaining(due, due + 3 * TaskTimePolicy.DAY_MS, true));

        // Máy chỉnh sai giờ (chậm 3 tiếng): giờ server ước lượng vẫn cho thấy đã quá hạn
        long deviceClock = utc(2026, Calendar.DECEMBER, 23, 8, 0);
        long offset = 3 * TaskTimePolicy.HOUR_MS;
        long estimated = TaskTimePolicy.estimateServerNow(deviceClock, offset);
        assertEquals(TaskTimePolicy.DueState.OVERDUE,
                TaskTimePolicy.dueState(due, estimated, TaskStatusPolicy.IN_PROGRESS));
        assertEquals(TaskTimePolicy.DueState.DUE_SOON,
                TaskTimePolicy.dueState(due, deviceClock, TaskStatusPolicy.IN_PROGRESS));
        // Đã xong / đã huỷ / đã gửi duyệt thì không gắn nhãn quá hạn
        assertEquals(TaskTimePolicy.DueState.NONE, TaskTimePolicy.dueState(due, estimated, TaskStatusPolicy.DONE));
        assertEquals(TaskTimePolicy.DueState.NONE, TaskTimePolicy.dueState(due, estimated, TaskStatusPolicy.CANCELLED));
        assertEquals(TaskTimePolicy.DueState.UPCOMING, TaskTimePolicy.dueState(due, estimated, TaskStatusPolicy.IN_REVIEW));
    }

    @Test
    public void assignerZoneLine_onlyWhenOffsetsDiffer() {
        long due = TaskTimePolicy.dueAtFromLocal(2026, Calendar.DECEMBER, 23, 17, 0, VN);
        long now = utc(2026, Calendar.DECEMBER, 1, 0, 0);
        assertEquals("17:00 23/12 theo giờ người giao",
                TaskTimePolicy.assignerZoneLine(due, "Asia/Ho_Chi_Minh", TOKYO, now, true));
        // Cùng độ lệch (Bangkok cũng UTC+7) → không thêm dòng
        assertNull(TaskTimePolicy.assignerZoneLine(due, "Asia/Ho_Chi_Minh",
                TimeZone.getTimeZone("Asia/Bangkok"), now, true));
        assertNull(TaskTimePolicy.assignerZoneLine(due, "Not/AZone", TOKYO, now, true));
        assertNull(TaskTimePolicy.assignerZoneLine(due, null, TOKYO, now, true));
    }

    @Test
    public void reminders_oneHourBeforeAndAtDue_onlyWhileAssigneeIsWorking() {
        long due = utc(2026, Calendar.DECEMBER, 23, 10, 0);
        long now = utc(2026, Calendar.DECEMBER, 23, 7, 0);
        assertEquals(Arrays.asList(due - TaskTimePolicy.HOUR_MS, due),
                TaskTimePolicy.reminderTimes(due, now, TaskStatusPolicy.ACCEPTED));
        // Đã qua mốc "trước 1 giờ"
        List<Long> late = TaskTimePolicy.reminderTimes(due, due - 10 * TaskTimePolicy.MINUTE_MS,
                TaskStatusPolicy.IN_PROGRESS);
        assertEquals(Collections.singletonList(due), late);
        // Hạn đã qua, thẻ kết thúc, đã gửi duyệt, không có hạn → không nhắc
        assertTrue(TaskTimePolicy.reminderTimes(due, due + 1, TaskStatusPolicy.IN_PROGRESS).isEmpty());
        assertTrue(TaskTimePolicy.reminderTimes(due, now, TaskStatusPolicy.DONE).isEmpty());
        assertTrue(TaskTimePolicy.reminderTimes(due, now, TaskStatusPolicy.IN_REVIEW).isEmpty());
        assertTrue(TaskTimePolicy.reminderTimes(0L, now, TaskStatusPolicy.ASSIGNED).isEmpty());
        assertEquals(0L, TaskTimePolicy.delayUntil(now - 5, now));
        assertEquals(TaskTimePolicy.HOUR_MS, TaskTimePolicy.delayUntil(now + TaskTimePolicy.HOUR_MS, now));
    }
}
