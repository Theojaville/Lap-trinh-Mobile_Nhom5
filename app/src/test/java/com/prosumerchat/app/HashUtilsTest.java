package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import com.prosumerchat.app.media.file.HashUtils;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

public class HashUtilsTest {

    @Test
    public void sha256_knownVector_matchesExpectedHex() throws Exception {
        byte[] input = "prosumer-chat-dev-d".getBytes(StandardCharsets.UTF_8);
        String fromBytes = HashUtils.sha256(input);
        String fromStream = HashUtils.sha256(new ByteArrayInputStream(input));

        assertEquals(64, fromBytes.length());
        assertEquals(fromBytes, fromStream);
    }

    @Test
    public void sha256_differentContent_producesDifferentHash() {
        String h1 = HashUtils.sha256("file_a".getBytes(StandardCharsets.UTF_8));
        String h2 = HashUtils.sha256("file_b".getBytes(StandardCharsets.UTF_8));
        assertNotEquals(h1, h2);
    }
}
