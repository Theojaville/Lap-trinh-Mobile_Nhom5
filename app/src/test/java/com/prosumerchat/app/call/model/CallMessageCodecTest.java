package com.prosumerchat.app.call.model;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CallMessageCodecTest {

    @Test
    public void encodeAndDecode_roundTrip() {
        String encoded = CallMessageCodec.encode(CallType.VIDEO, CallStatus.ENDED, 192L);
        assertEquals("CALL|VIDEO|ENDED|192", encoded);
        assertTrue(CallMessageCodec.isEncodedCallContent(encoded));

        CallMessageCodec.DecodedCall decoded = CallMessageCodec.decode(encoded);
        assertTrue(decoded.valid);
        assertEquals(CallType.VIDEO, decoded.callType);
        assertEquals(CallStatus.ENDED, decoded.outcomeStatus);
        assertEquals(192L, decoded.durationSec);
        assertTrue(decoded.isVideo());
        assertFalse(decoded.isMissedOrDeclined());
    }

    @Test
    public void encode_missedForcesZeroDurationAndFailedPreservesDuration() {
        String encoded = CallMessageCodec.encode(CallType.VOICE, CallStatus.MISSED, 99L);
        assertEquals("CALL|VOICE|MISSED|0", encoded);
        CallMessageCodec.DecodedCall decoded = CallMessageCodec.decode(encoded);
        assertTrue(decoded.isMissedOrDeclined());
        assertEquals(0L, decoded.durationSec);

        String failed = CallMessageCodec.encode(CallType.VOICE, CallStatus.FAILED, 42L);
        assertEquals("CALL|VOICE|FAILED|42", failed);
        assertEquals(42L, CallMessageCodec.decode(failed).durationSec);
    }

    @Test
    public void decode_malformedReturnsSafeFallback() {
        CallMessageCodec.DecodedCall empty = CallMessageCodec.decode("");
        assertFalse(empty.valid);
        assertEquals(CallType.VOICE, empty.callType);
        assertEquals(CallStatus.ENDED, empty.outcomeStatus);

        CallMessageCodec.DecodedCall garbage = CallMessageCodec.decode("hello|world");
        assertFalse(garbage.valid);
        assertEquals(0L, garbage.durationSec);
    }

    @Test
    public void formatDurationAndSummary_viAndEn() {
        assertEquals("03:12", CallMessageCodec.formatDurationClock(192L));
        assertEquals("1:05:02", CallMessageCodec.formatDurationClock(3902L));
        assertEquals("3 phút 12 giây", CallMessageCodec.formatDurationWords(192L, true));
        assertEquals("3m 12s", CallMessageCodec.formatDurationWords(192L, false));

        assertEquals(
                "Cuộc gọi thoại · 03:12",
                CallMessageCodec.formatSummary("CALL|VOICE|ENDED|192", true, true)
        );
        assertEquals(
                "Video call · 03:12",
                CallMessageCodec.formatSummary("CALL|VIDEO|ENDED|192", false, false)
        );
        assertEquals(
                "Cuộc gọi nhỡ",
                CallMessageCodec.formatSummary("CALL|VOICE|MISSED|0", false, true)
        );
        assertEquals(
                "Unanswered video call",
                CallMessageCodec.formatSummary("CALL|VIDEO|MISSED|0", true, false)
        );
        assertEquals(
                "Cuộc gọi thoại · 03:12 · Mất kết nối",
                CallMessageCodec.formatSummary("CALL|VOICE|FAILED|192", true, true)
        );
        assertEquals(
                "Voice call · 03:12 · Connection lost",
                CallMessageCodec.formatSummary("CALL|VOICE|FAILED|192", true, false)
        );
        assertEquals(
                "Cuộc gọi thất bại",
                CallMessageCodec.formatSummary("CALL|VOICE|FAILED|0", true, true)
        );
    }
}
