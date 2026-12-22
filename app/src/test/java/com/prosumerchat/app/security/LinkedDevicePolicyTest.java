package com.prosumerchat.app.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.security.LinkedDevicePolicy.LastActive;
import com.prosumerchat.app.security.LinkedDevicePolicy.LastActiveUnit;
import com.prosumerchat.app.security.LinkedDevicePolicy.LinkedDevice;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class LinkedDevicePolicyTest {

    private static final long NOW = 1_800_000_000_000L;

    private static LinkedDevice device(String id, long lastActive, boolean revoked, boolean current) {
        return new LinkedDevice(id, "Pixel " + id, "Android 15", lastActive, revoked, current);
    }

    @Test
    public void sort_putsCurrentFirstThenMostRecent_andDropsRevoked() {
        List<LinkedDevice> sorted = LinkedDevicePolicy.sortForDisplay(Arrays.asList(
                device("old", NOW - 5 * LinkedDevicePolicy.DAY_MS, false, false),
                device("revoked", NOW, true, false),
                device("recent", NOW - LinkedDevicePolicy.MINUTE_MS, false, false),
                device("me", NOW - LinkedDevicePolicy.HOUR_MS, false, true)
        ));
        assertEquals(3, sorted.size());
        assertEquals("me", sorted.get(0).sessionId);
        assertEquals("recent", sorted.get(1).sessionId);
        assertEquals("old", sorted.get(2).sessionId);
    }

    @Test
    public void sort_handlesNullAndEmpty() {
        assertTrue(LinkedDevicePolicy.sortForDisplay(null).isEmpty());
        assertEquals(0, LinkedDevicePolicy.countOtherActive(null));
    }

    @Test
    public void countOtherActive_ignoresCurrentAndRevoked() {
        assertEquals(1, LinkedDevicePolicy.countOtherActive(Arrays.asList(
                device("me", NOW, false, true),
                device("b", NOW, false, false),
                device("c", NOW, true, false)
        )));
    }

    @Test
    public void canRevoke_onlyOtherActiveDevices() {
        assertFalse(LinkedDevicePolicy.canRevoke(device("me", NOW, false, true)));
        assertFalse(LinkedDevicePolicy.canRevoke(device("x", NOW, true, false)));
        assertFalse(LinkedDevicePolicy.canRevoke(null));
        assertTrue(LinkedDevicePolicy.canRevoke(device("b", NOW, false, false)));
    }

    @Test
    public void describeLastActive_buckets() {
        assertEquals(LastActiveUnit.JUST_NOW, LinkedDevicePolicy.describeLastActive(NOW, NOW - 30_000L).unit);
        LastActive minutes = LinkedDevicePolicy.describeLastActive(NOW, NOW - 5 * LinkedDevicePolicy.MINUTE_MS);
        assertEquals(LastActiveUnit.MINUTES, minutes.unit);
        assertEquals(5, minutes.amount);
        LastActive hours = LinkedDevicePolicy.describeLastActive(NOW, NOW - 3 * LinkedDevicePolicy.HOUR_MS - 1);
        assertEquals(LastActiveUnit.HOURS, hours.unit);
        assertEquals(3, hours.amount);
        LastActive days = LinkedDevicePolicy.describeLastActive(NOW, NOW - 2 * LinkedDevicePolicy.DAY_MS);
        assertEquals(LastActiveUnit.DAYS, days.unit);
        assertEquals(2, days.amount);
        assertEquals(LastActiveUnit.DATE,
                LinkedDevicePolicy.describeLastActive(NOW, NOW - 8 * LinkedDevicePolicy.DAY_MS).unit);
    }

    @Test
    public void describeLastActive_unknownAndClockSkew() {
        assertEquals(LastActiveUnit.UNKNOWN, LinkedDevicePolicy.describeLastActive(NOW, 0L).unit);
        assertEquals(LastActiveUnit.JUST_NOW,
                LinkedDevicePolicy.describeLastActive(NOW, NOW + 10 * LinkedDevicePolicy.MINUTE_MS).unit);
    }
}
