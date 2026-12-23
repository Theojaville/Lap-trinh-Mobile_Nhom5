package com.prosumerchat.app.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CurrentUserNameTest {
    @Test
    public void prefersAuthNameThenProfileNameThenFallback() {
        assertEquals("An", CurrentUserName.pick(" An ", "Bình", "User"));
        assertEquals("Bình", CurrentUserName.pick(null, " Bình ", "User"));
        assertEquals("Bình", CurrentUserName.pick("  ", "Bình", "User"));
        assertEquals("User", CurrentUserName.pick("", null, "User"));
    }
}
