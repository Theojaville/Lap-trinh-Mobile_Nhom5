package com.prosumerchat.app.ui.chatdetail;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MessageReactionEditPolicyTest {

    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void nextReaction_tapSameRemoves_tapOtherReplaces() {
        assertNull(MessageReactionPolicy.nextReaction("👍", "👍"));
        assertEquals("❤️", MessageReactionPolicy.nextReaction("👍", "❤️"));
        assertEquals("😂", MessageReactionPolicy.nextReaction(null, "😂"));
    }

    @Test
    public void apply_onePerUser() {
        Map<String, String> map = MessageReactionPolicy.apply(null, "a", "👍");
        map = MessageReactionPolicy.apply(map, "a", "❤️");
        map = MessageReactionPolicy.apply(map, "b", "❤️");
        assertEquals(2, map.size());
        assertEquals("❤️", map.get("a"));
        map = MessageReactionPolicy.apply(map, "a", null);
        assertEquals(1, map.size());
        assertNull(MessageReactionPolicy.myReaction(map, "a"));
    }

    @Test
    public void summarize_sortsByCountThenBarOrder() {
        Map<String, String> map = new HashMap<>();
        map.put("a", "😂");
        map.put("b", "❤️");
        map.put("c", "😂");
        map.put("d", "👍");
        List<MessageReactionPolicy.Count> list = MessageReactionPolicy.summarize(map);
        assertEquals("😂", list.get(0).emoji);
        assertEquals(2, list.get(0).count);
        assertEquals("👍", list.get(1).emoji);
        assertEquals("❤️", list.get(2).emoji);
        assertEquals("😂 2 👍 ❤️", MessageReactionPolicy.formatSummary(map));
        assertEquals("", MessageReactionPolicy.formatSummary(null));
    }

    @Test
    public void encodeDecode_roundTrip_andTolerateGarbage() {
        Map<String, String> map = new HashMap<>();
        map.put("uid\"1", "👍");
        map.put("uid2", "🙏");
        Map<String, String> back = MessageReactionPolicy.decode(MessageReactionPolicy.encode(map));
        assertEquals(map, back);
        assertNull(MessageReactionPolicy.encode(new HashMap<>()));
        assertTrue(MessageReactionPolicy.decode("{\"a\":").isEmpty());
        assertTrue(MessageReactionPolicy.decode("not json").isEmpty());
        assertTrue(MessageReactionPolicy.decode(null).isEmpty());
    }

    @Test
    public void sanitize_keepsOnlyStringPairs() {
        Map<String, Object> raw = new HashMap<>();
        raw.put("a", "👍");
        raw.put("b", 5L);
        raw.put("c", "");
        raw.put("d", "12345678901234567890");
        Map<String, String> clean = MessageReactionPolicy.sanitize(raw);
        assertEquals(1, clean.size());
        assertEquals("👍", clean.get("a"));
        assertTrue(MessageReactionPolicy.sanitize("x").isEmpty());
    }

    @Test
    public void canReact_onlySyncedUserMessages() {
        assertTrue(MessageReactionPolicy.canReact("IMAGE", "SEEN", false));
        assertFalse(MessageReactionPolicy.canReact("TEXT", "PENDING", false));
        assertFalse(MessageReactionPolicy.canReact("TEXT", "SENT", true));
        assertFalse(MessageReactionPolicy.canReact("CALL", "SENT", false));
    }

    @Test
    public void canEdit_ownSyncedTextWithin24h() {
        long day = MessageActionPolicy.EDIT_WINDOW_MS;
        assertTrue(MessageActionPolicy.canEdit("me", "me", "TEXT", "SENT", false, NOW - day + 1000, NOW));
        assertFalse(MessageActionPolicy.canEdit("me", "me", "TEXT", "SENT", false, NOW - day - 1000, NOW));
        assertFalse(MessageActionPolicy.canEdit("other", "me", "TEXT", "SENT", false, NOW, NOW));
        assertFalse(MessageActionPolicy.canEdit("me", "me", "IMAGE", "SENT", false, NOW, NOW));
        assertFalse(MessageActionPolicy.canEdit("me", "me", "TEXT", "PENDING", false, NOW, NOW));
        assertFalse(MessageActionPolicy.canEdit("me", "me", "TEXT", "SENT", true, NOW, NOW));
    }

    @Test
    public void validateEdit() {
        assertEquals(MessageActionPolicy.EditValidation.EMPTY, MessageActionPolicy.validateEdit("a", "   "));
        assertEquals(MessageActionPolicy.EditValidation.UNCHANGED, MessageActionPolicy.validateEdit("hi", " hi "));
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i <= MessageActionPolicy.MAX_CONTENT_LENGTH; i++) {
            longText.append('x');
        }
        assertEquals(MessageActionPolicy.EditValidation.TOO_LONG,
                MessageActionPolicy.validateEdit("hi", longText.toString()));
        assertEquals(MessageActionPolicy.EditValidation.OK, MessageActionPolicy.validateEdit("hi", "hello"));
    }
}
