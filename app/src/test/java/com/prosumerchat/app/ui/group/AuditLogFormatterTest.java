package com.prosumerchat.app.ui.group;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.data.remote.firebase.AuditLogEntry;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

public class AuditLogFormatterTest {

    private static AuditLogEntry entry(String id, String action, String target, String targetName, String extra, long ts) {
        return new AuditLogEntry(id, "uA", "An", action, target, targetName, extra, ts);
    }

    private static String vi(AuditLogEntry e, Map<String, String> names) {
        return AuditLogFormatter.plain(AuditLogFormatter.format(e, names, true));
    }

    private static String en(AuditLogEntry e) {
        return AuditLogFormatter.plain(AuditLogFormatter.format(e, null, false));
    }

    @Test
    public void everyActionHasOwnSentence_vi() {
        Map<String, String> names = new HashMap<>();
        names.put("uB", "Bình");
        assertEquals("An đã thêm Bình vào nhóm", vi(entry("1", AuditLogAction.MEMBER_ADDED, "uB", null, null, 1), names));
        assertEquals("An đã xoá Bình khỏi nhóm", vi(entry("1", AuditLogAction.MEMBER_REMOVED, "uB", null, null, 1), names));
        assertEquals("An đã rời nhóm", vi(entry("1", AuditLogAction.MEMBER_LEFT, "uA", null, null, 1), names));
        assertEquals("An đã bổ nhiệm Bình làm quản trị viên",
                vi(entry("1", AuditLogAction.MODERATOR_ASSIGNED, "uB", null, null, 1), names));
        assertEquals("An đã bãi nhiệm quản trị viên Bình",
                vi(entry("1", AuditLogAction.MODERATOR_REVOKED, "uB", null, null, 1), names));
        assertEquals("An đã chuyển quyền trưởng nhóm cho Bình",
                vi(entry("1", AuditLogAction.OWNER_TRANSFERRED, "uB", null, null, 1), names));
        assertEquals("An đã đổi tên nhóm thành \"Nhóm 5\"",
                vi(entry("1", AuditLogAction.TITLE_CHANGED, null, null, "Nhóm 5", 1), names));
        assertEquals("An đã ghim tin nhắn: \"Họp 9h\"",
                vi(entry("1", AuditLogAction.MESSAGE_PINNED, null, null, "Họp 9h", 1), names));
        assertEquals("An đã xoá một tin nhắn vi phạm của Bình",
                vi(entry("1", AuditLogAction.MESSAGE_DELETED, "uB", null, null, 1), names));
        for (String action : AuditLogAction.ALL_ACTIONS) {
            String s = vi(entry("1", action, "uB", null, null, 1), names);
            assertFalse(action, s.contains("thực hiện một thao tác quản trị"));
        }
    }

    @Test
    public void englishAndToggles() {
        assertEquals("An turned on secure group", en(entry("1", AuditLogAction.SECURE_ON, null, null, null, 1)));
        assertEquals("An turned off forward blocking", en(entry("1", AuditLogAction.NO_FORWARD_OFF, null, null, null, 1)));
        assertEquals("An renamed the group", en(entry("1", AuditLogAction.TITLE_CHANGED, null, null, "  ", 1)));
        assertEquals(AuditLogAction.ANNOUNCEMENT_ON,
                AuditLogAction.toggleAction(AuditLogAction.ANNOUNCEMENT_ON, AuditLogAction.ANNOUNCEMENT_OFF, true));
    }

    @Test
    public void missingNames_fallBack() {
        AuditLogEntry noNames = new AuditLogEntry("1", "uX", null, AuditLogAction.MEMBER_REMOVED, "uY", null, null, 1);
        assertEquals("Một thành viên đã xoá Một thành viên khỏi nhóm",
                AuditLogFormatter.plain(AuditLogFormatter.format(noNames, null, true)));
        // Tên lưu lúc ghi log dùng khi người đó đã rời nhóm
        AuditLogEntry stored = new AuditLogEntry("1", "uX", "Cũ", AuditLogAction.MEMBER_REMOVED, "uY", "Dũng", null, 1);
        assertEquals("Cũ removed Dũng from the group",
                AuditLogFormatter.plain(AuditLogFormatter.format(stored, new HashMap<>(), false)));
        // Tên hiện tại được ưu tiên; tên bằng uid bị bỏ qua
        Map<String, String> names = new HashMap<>();
        names.put("uX", "Mới");
        names.put("uY", "uY");
        assertEquals("Mới removed Dũng from the group",
                AuditLogFormatter.plain(AuditLogFormatter.format(stored, names, false)));
        assertEquals("A member left the group", AuditLogFormatter.plain(AuditLogFormatter.format(
                new AuditLogEntry("1", "uX", " ", AuditLogAction.MEMBER_LEFT, "uX", null, null, 1), null, false)));
        assertTrue(AuditLogFormatter.format(stored, null, false).indexOf(AuditLogFormatter.NAME_START) == 0);
    }

    @Test
    public void unknownAction_genericSentence() {
        assertEquals("An performed an admin action", en(entry("1", "SOMETHING_NEW", null, null, null, 1)));
        assertFalse(AuditLogAction.isKnown("SOMETHING_NEW"));
        assertEquals(AuditLogAction.Category.ALL, AuditLogAction.categoryOf("SOMETHING_NEW"));
    }

    @Test
    public void listBuilder_filtersDedupsAndAddsDayHeaders() {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        long day1 = 1_766_000_000_000L; // cùng một ngày UTC
        long day0 = day1 - 86_400_000L;
        List<AuditLogEntry> entries = Arrays.asList(
                entry("a", AuditLogAction.MEMBER_ADDED, "uB", null, null, day1 + 1000),
                entry("b", AuditLogAction.SECURE_ON, null, null, null, day1),
                entry("b", AuditLogAction.SECURE_ON, null, null, null, day1),
                entry("c", AuditLogAction.MESSAGE_PINNED, null, null, null, day0));
        List<AuditLogListBuilder.Row> all = AuditLogListBuilder.build(entries, AuditLogAction.Category.ALL, utc);
        assertEquals(5, all.size()); // 2 tiêu đề + 3 dòng (bỏ trùng "b")
        assertEquals(AuditLogListBuilder.Row.TYPE_HEADER, all.get(0).type);
        assertEquals(AuditLogListBuilder.Row.TYPE_HEADER, all.get(3).type);
        assertEquals(3, AuditLogListBuilder.countEntries(all));

        List<AuditLogListBuilder.Row> settings =
                AuditLogListBuilder.build(entries, AuditLogAction.Category.SETTINGS, utc);
        assertEquals(2, settings.size());
        assertEquals("b", settings.get(1).entry.getLogId());

        assertTrue(AuditLogListBuilder.build(entries, AuditLogAction.Category.ROLES, utc).isEmpty());
    }

    @Test
    public void clip_limitsLengthAndBlank() {
        assertEquals(null, AuditLogAction.clip("   ", 10));
        assertEquals("abc", AuditLogAction.clip(" abc\n", 10));
        String clipped = AuditLogAction.clip("0123456789ABC", 10);
        assertEquals(10, clipped.length());
        assertTrue(clipped.endsWith("…"));
        Map<String, Object> fields = AuditLogEntry.draft("uA", "An", AuditLogAction.MEMBER_LEFT, "uA", null, null)
                .toFirestoreFields();
        assertEquals("uA", fields.get("actorId"));
        assertFalse(fields.containsKey("timestamp"));
    }
}
