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
    }
}
