package com.prosumerchat.app.task;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TaskTextFormatterTest {

    @Test
    public void changeSentence_quotesTitle_orHidesItInSecureChat() {
        assertEquals("Bình đã nhận việc “Chuẩn bị slide”",
                TaskTextFormatter.changeSentence("Bình", "Chuẩn bị slide", TaskStatusPolicy.ACCEPTED, true));
        assertEquals("Bình đã nhận một việc",
                TaskTextFormatter.changeSentence("Bình", null, TaskStatusPolicy.ACCEPTED, true));
        assertEquals("Một việc cần giao lại",
                TaskTextFormatter.changeSentence("An", null, TaskStatusPolicy.NEEDS_REASSIGN, true));
    }

    @Test
    public void historyAndNotes() {
        assertEquals("An đã gửi duyệt", TaskTextFormatter.historySentence("An", TaskStatusPolicy.IN_REVIEW, true));
        assertEquals("An approved", TaskTextFormatter.historySentence("An", TaskStatusPolicy.DONE, false));
        assertEquals(" — lý do: Bận", TaskTextFormatter.noteSuffix(TaskStatusPolicy.DECLINED, " Bận ", true));
        assertEquals(" cho Bình", TaskTextFormatter.noteSuffix(TaskStatusPolicy.ASSIGNED, "Bình", true));
        assertEquals("", TaskTextFormatter.noteSuffix(TaskStatusPolicy.DONE, null, true));
        assertEquals("Đang làm", TaskTextFormatter.neutralStatus(TaskStatusPolicy.IN_PROGRESS, true));
        assertEquals("1/2 done", TaskTextFormatter.batchSummary(1, 2, false));
    }
}
