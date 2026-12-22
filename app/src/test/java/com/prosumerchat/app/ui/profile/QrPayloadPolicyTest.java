package com.prosumerchat.app.ui.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class QrPayloadPolicyTest {

    @Test
    public void buildAndParse_acceptsValidPayload() {
        String payload = QrPayloadPolicy.buildPayload("uid_12345");
        assertEquals("otter://user/uid_12345", payload);

        QrPayloadPolicy.ParseResult res = QrPayloadPolicy.parseUid(payload, "my_uid");
        assertEquals(QrPayloadPolicy.Status.VALID, res.status);
        assertEquals("uid_12345", res.uid);
    }

    @Test
    public void parse_detectsSelfQr() {
        QrPayloadPolicy.ParseResult res = QrPayloadPolicy.parseUid("otter://user/my_uid", "my_uid");
        assertEquals(QrPayloadPolicy.Status.SELF, res.status);
        assertEquals("my_uid", res.uid);
    }

    @Test
    public void parse_rejectsInvalidPayloads() {
        assertEquals(QrPayloadPolicy.Status.INVALID, QrPayloadPolicy.parseUid(null, "me").status);
        assertEquals(QrPayloadPolicy.Status.INVALID, QrPayloadPolicy.parseUid("", "me").status);
        assertEquals(QrPayloadPolicy.Status.INVALID, QrPayloadPolicy.parseUid("https://google.com", "me").status);
        assertEquals(QrPayloadPolicy.Status.INVALID, QrPayloadPolicy.parseUid("otter://user/", "me").status);
        assertEquals(QrPayloadPolicy.Status.INVALID, QrPayloadPolicy.parseUid("otter://user/a/b", "me").status);
        assertNull(QrPayloadPolicy.parseUid("otter://group/g1", "me").uid);
    }
}
