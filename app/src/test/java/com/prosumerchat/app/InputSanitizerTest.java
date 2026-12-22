package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;

import com.prosumerchat.app.domain.InputSanitizer;

import org.junit.Test;

public class InputSanitizerTest {

    @Test
    public void sanitizeLikeQuery_escapesWildcardsAndBackslash() {
        assertEquals("%100\\%\\_test\\\\path%", InputSanitizer.sanitizeLikeQuery("100%_test\\path"));
    }

    @Test
    public void sanitizeLikeQuery_sqlInjectionPayload_staysLiteralPattern() {
        assertEquals("%' OR '1'='1%", InputSanitizer.sanitizeLikeQuery("' OR '1'='1"));
        assertEquals("100\\%\\_test\\\\path", com.prosumerchat.app.util.SqlSanitizer.sanitizeLikeQuery("100%_test\\path"));
    }

    @Test
    public void sanitizeChatMessage_stripsControlCharsAndCapsAt4000WithoutSplittingEmoji() {
        assertEquals("Hello\nWorld", InputSanitizer.stripControlChars("He\u0000llo\u0007\nWorld"));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3999; i++) {
            sb.append('a');
        }
        sb.append("😀"); // 2 UTF-16 chars -> total 4001 -> must trim to 3999 without orphan high surrogate
        String result = InputSanitizer.sanitizeChatMessage(sb.toString());
        assertEquals(3999, result.length());
    }
}
