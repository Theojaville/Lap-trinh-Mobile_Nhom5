package com.prosumerchat.app.media.voice;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VoicePrefetchPolicyTest {
    private static final String URL = "https://res.cloudinary.com/demo/video/upload/v.m4a";

    @Test
    public void prefetchesOnlyAvailableVoiceMessages() {
        assertTrue(VoicePrefetchPolicy.shouldPrefetch("VOICE", false, URL, 32_000L));
        assertTrue("không rõ dung lượng vẫn tải", VoicePrefetchPolicy.shouldPrefetch("VOICE", false, URL, 0L));
        assertFalse(VoicePrefetchPolicy.shouldPrefetch("FILE", false, URL, 32_000L));
        assertFalse(VoicePrefetchPolicy.shouldPrefetch("VOICE", true, URL, 32_000L));
        assertFalse(VoicePrefetchPolicy.shouldPrefetch("VOICE", false, null, 32_000L));
        assertFalse(VoicePrefetchPolicy.shouldPrefetch("VOICE", false, "http://example.com/v.m4a", 32_000L));
    }

    @Test
    public void skipsHugeFiles() {
        assertTrue(VoicePrefetchPolicy.shouldPrefetch("VOICE", false, URL, VoicePrefetchPolicy.MAX_PREFETCH_BYTES));
        assertFalse(VoicePrefetchPolicy.shouldPrefetch("VOICE", false, URL, VoicePrefetchPolicy.MAX_PREFETCH_BYTES + 1));
    }

    @Test
    public void waitsBeforeRetryingAfterFailure() {
        assertTrue(VoicePrefetchPolicy.canRetry(null, 100L));
        assertFalse(VoicePrefetchPolicy.canRetry(1_000L, 1_000L + VoicePrefetchPolicy.RETRY_DELAY_MS - 1));
        assertTrue(VoicePrefetchPolicy.canRetry(1_000L, 1_000L + VoicePrefetchPolicy.RETRY_DELAY_MS));
    }
}
