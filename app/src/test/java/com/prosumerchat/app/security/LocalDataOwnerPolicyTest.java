package com.prosumerchat.app.security;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LocalDataOwnerPolicyTest {

    @Test
    public void shouldClearLocalDataOnLogin_keepsDataOnlyForSameOwner() {
        assertFalse(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin("uid_a", "uid_a"));
        assertFalse(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin(" uid_a ", "uid_a"));
    }

    @Test
    public void shouldClearLocalDataOnLogin_clearsForDifferentOrUnknownOwner() {
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin("uid_a", "uid_b"));
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin(null, "uid_a"));
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin("", "uid_a"));
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin("uid_a", null));
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogin("uid_a", "  "));
    }

    @Test
    public void shouldClearLocalDataOnLogout_mirrorsSwitch() {
        assertTrue(LocalDataOwnerPolicy.shouldClearLocalDataOnLogout(true));
        assertFalse(LocalDataOwnerPolicy.shouldClearLocalDataOnLogout(false));
    }
}
