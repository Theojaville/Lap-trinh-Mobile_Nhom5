package com.prosumerchat.app.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.task.TaskStatusPolicy.Action;
import com.prosumerchat.app.task.TaskStatusPolicy.Actor;
import com.prosumerchat.app.task.TaskStatusPolicy.Label;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static com.prosumerchat.app.task.TaskStatusPolicy.*;

public class TaskStatusPolicyTest {

    private static boolean can(String from, String to, Actor actor) {
        return canTransition(from, to, actor, from);
    }

    @Test
    public void assignee_followsOwnArrowsOnly() {
        assertTrue(can(ASSIGNED, ACCEPTED, Actor.ASSIGNEE));
        assertTrue(can(ASSIGNED, DECLINED, Actor.ASSIGNEE));
        assertTrue(can(ACCEPTED, IN_PROGRESS, Actor.ASSIGNEE));
        assertTrue(can(IN_PROGRESS, IN_REVIEW, Actor.ASSIGNEE));
        assertTrue(can(REVISING, IN_REVIEW, Actor.ASSIGNEE));
        // Không được tự duyệt, tự huỷ hay nhảy bước
        assertFalse(can(IN_REVIEW, DONE, Actor.ASSIGNEE));
        assertFalse(can(ASSIGNED, CANCELLED, Actor.ASSIGNEE));
        assertFalse(can(ASSIGNED, IN_PROGRESS, Actor.ASSIGNEE));
        assertFalse(can(ACCEPTED, DECLINED, Actor.ASSIGNEE));
    }

    @Test
    public void assigner_reviewsCancelsAndReassigns() {
        assertTrue(can(IN_REVIEW, DONE, Actor.ASSIGNER));
        assertTrue(can(IN_REVIEW, REVISING, Actor.ASSIGNER));
        for (String open : Arrays.asList(ASSIGNED, ACCEPTED, IN_PROGRESS, IN_REVIEW, REVISING, DECLINED, NEEDS_REASSIGN)) {
            assertTrue(open, can(open, CANCELLED, Actor.ASSIGNER));
        }
        assertTrue(can(DECLINED, ASSIGNED, Actor.ASSIGNER));
        assertTrue(can(NEEDS_REASSIGN, ASSIGNED, Actor.ASSIGNER));
        assertFalse(can(ASSIGNED, ACCEPTED, Actor.ASSIGNER));
        assertFalse(can(IN_PROGRESS, IN_REVIEW, Actor.ASSIGNER));
        assertFalse(can(IN_PROGRESS, DONE, Actor.ASSIGNER));
    }

    @Test
    public void terminalStates_neverChange() {
        for (String to : ALL_STATUSES) {
            for (Actor a : Actor.values()) {
                assertFalse(can(DONE, to, a));
                assertFalse(can(CANCELLED, to, a));
            }
        }
        assertTrue(isTerminal(DONE));
        assertTrue(isTerminal(CANCELLED));
        assertFalse(isTerminal(DECLINED));
        assertTrue(actionsFor(DONE, Actor.ASSIGNER).isEmpty());
    }

    @Test
    public void staleFromStatus_isRejected() {
        // Hai người cùng bấm khi offline: người thứ hai gửi fromStatus cũ
        assertFalse(canTransition(IN_REVIEW, DONE, Actor.ASSIGNER, IN_PROGRESS));
        assertFalse(canTransition(ASSIGNED, ACCEPTED, Actor.ASSIGNEE, null));
        assertFalse(canTransition(ASSIGNED, ASSIGNED, Actor.ASSIGNER, ASSIGNED));
        assertFalse(canTransition("WHATEVER", DONE, Actor.ASSIGNER, "WHATEVER"));
    }

    @Test
    public void needsReassign_onlyForOpenTasks_byAssigneeOrAdmin() {
        assertTrue(can(IN_PROGRESS, NEEDS_REASSIGN, Actor.CHAT_ADMIN));
        assertTrue(can(ASSIGNED, NEEDS_REASSIGN, Actor.ASSIGNEE));
        assertFalse(can(DECLINED, NEEDS_REASSIGN, Actor.CHAT_ADMIN));
        assertFalse(can(IN_PROGRESS, CANCELLED, Actor.CHAT_ADMIN));
        assertFalse(can(IN_PROGRESS, NEEDS_REASSIGN, Actor.OTHER));
        assertFalse(can(ASSIGNED, ACCEPTED, Actor.OTHER));
    }

    @Test
    public void actionsAndLabels_dependOnViewer() {
        assertEquals(Arrays.asList(Action.ACCEPT, Action.DECLINE), actionsFor(ASSIGNED, Actor.ASSIGNEE));
        assertEquals(Collections.singletonList(Action.CANCEL), actionsFor(ASSIGNED, Actor.ASSIGNER));
        assertEquals(Arrays.asList(Action.APPROVE, Action.REQUEST_CHANGES, Action.CANCEL),
                actionsFor(IN_REVIEW, Actor.ASSIGNER));
        assertEquals(Arrays.asList(Action.REASSIGN, Action.CANCEL), actionsFor(DECLINED, Actor.ASSIGNER));
        assertTrue(actionsFor(IN_REVIEW, Actor.ASSIGNEE).isEmpty());
        assertTrue(actionsFor(IN_PROGRESS, Actor.OTHER).isEmpty());

        assertEquals(Label.REVIEW_FOR_ASSIGNER, labelFor(IN_REVIEW, Actor.ASSIGNER));
        assertEquals(Label.REVIEW_FOR_ASSIGNEE, labelFor(IN_REVIEW, Actor.ASSIGNEE));
        assertEquals(Label.REVIEW_FOR_OTHER, labelFor(IN_REVIEW, Actor.OTHER));
        assertEquals("Chờ phản hồi từ bạn", TaskTextFormatter.statusLabel(Label.REVIEW_FOR_ASSIGNER, true));
        assertEquals("Đang chờ duyệt", TaskTextFormatter.statusLabel(Label.REVIEW_FOR_ASSIGNEE, true));
        // Mọi hành động khớp đúng một mũi tên hợp lệ
        for (String s : ALL_STATUSES) {
            for (Actor a : Actor.values()) {
                for (Action act : actionsFor(s, a)) {
                    assertTrue(s + ">" + act, can(s, act.toStatus, a));
                }
            }
        }
    }

    @Test
    public void actorOf_andBatchProgress() {
        assertEquals(Actor.ASSIGNER, actorOf("a", "a", "b", false));
        assertEquals(Actor.ASSIGNEE, actorOf("b", "a", "b", true));
        assertEquals(Actor.CHAT_ADMIN, actorOf("c", "a", "b", true));
        assertEquals(Actor.OTHER, actorOf("c", "a", "b", false));
        assertEquals(Actor.OTHER, actorOf(null, "a", "b", true));

        int[] p = batchProgress(Arrays.asList(DONE, IN_PROGRESS, DONE));
        assertEquals(2, p[0]);
        assertEquals(3, p[1]);
        int[] withCancelled = batchProgress(Arrays.asList(DONE, CANCELLED, ASSIGNED));
        assertEquals(1, withCancelled[0]);
        assertEquals(2, withCancelled[1]);
        assertEquals("2/3 hoàn thành", TaskTextFormatter.batchSummary(2, 3, true));
    }

    @Test
    public void textCleaning_andSpamLimit() {
        assertEquals("Chuẩn bị slide", cleanTitle("  Chuẩn bị\n  slide  "));
        assertEquals(null, cleanTitle("   "));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append('x');
        }
        assertEquals(MAX_TITLE_LENGTH, cleanTitle(sb.toString()).length());
        assertTrue(canCreateMore(19));
        assertFalse(canCreateMore(20));
        assertTrue(isOpen(REVISING));
        assertFalse(isOpen(DECLINED));
        assertFalse(isOpen(NEEDS_REASSIGN));
    }
}
