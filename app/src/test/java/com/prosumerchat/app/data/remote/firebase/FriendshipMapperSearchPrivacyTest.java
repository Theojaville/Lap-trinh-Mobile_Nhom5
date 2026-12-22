package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class FriendshipMapperSearchPrivacyTest {

    @Test
    public void strangerSearch_hidesEmailMatchesAndTightensFuzzy() {
        UserSearchModel minh = new UserSearchModel(
                "u1", "minhnguyen", "Minh Nguyễn", "minh@gmail.com", null, null, UserSearchModel.STATUS_NONE);
        UserSearchModel lan = new UserSearchModel(
                "u2", "lantran", "Lan Trần", "lan@gmail.com", null, null, UserSearchModel.STATUS_NONE);

        List<UserSearchModel> pool = Arrays.asList(minh, lan);

        // Gõ "gmail" không được trả về các tài khoản chỉ trùng đuôi email
        assertEquals(0, FriendshipMapper.filterAndRankUsers(pool, "gmail", null, 20).size());

        // Gõ "ming" vẫn tìm thấy "Minh Nguyễn" (cùng chữ đầu 'm', khoảng cách 1)
        List<UserSearchModel> mingHits = FriendshipMapper.filterAndRankUsers(pool, "ming", null, 20);
        assertEquals(1, mingHits.size());
        assertEquals("u1", mingHits.get(0).getUid());

        // Gõ "ding" (khác chữ đầu 'm') không match "Minh"
        assertEquals(0, FriendshipMapper.filterAndRankUsers(pool, "ding", null, 20).size());

        assertTrue(FriendshipMapper.isValidExactEmail("minh@gmail.com"));
        assertFalse(FriendshipMapper.isValidExactEmail("minh@gmail"));
        assertFalse(FriendshipMapper.isValidExactEmail("@minh"));
    }

    @Test
    public void twoCharSubstringAndDiacritics_findsMiddleAndPrefixMatches() {
        UserSearchModel psyx = new UserSearchModel(
                "u_psy", "psyx", "PSyx", "psy@mail.com", null, null, UserSearchModel.STATUS_NONE);
        UserSearchModel phu = new UserSearchModel(
                "u_phu", "phu", "Phú Trần", "phu@mail.com", null, null, UserSearchModel.STATUS_NONE);
        UserSearchModel thuy = new UserSearchModel(
                "u_thuy", "thuy", "Thuý An", "thuy@mail.com", null, null, UserSearchModel.STATUS_NONE);

        List<UserSearchModel> pool = Arrays.asList(psyx, phu, thuy);

        List<UserSearchModel> syHits = FriendshipMapper.filterAndRankUsers(pool, "sy", null, 20);
        assertEquals(1, syHits.size());
        assertEquals("u_psy", syHits.get(0).getUid());

        List<UserSearchModel> syUpperHits = FriendshipMapper.filterAndRankUsers(pool, "Sy", null, 20);
        assertEquals(1, syUpperHits.size());
        assertEquals("u_psy", syUpperHits.get(0).getUid());

        List<UserSearchModel> phHits = FriendshipMapper.filterAndRankUsers(pool, "ph", null, 20);
        assertEquals(1, phHits.size());
        assertEquals("u_phu", phHits.get(0).getUid());

        List<UserSearchModel> thuyHits = FriendshipMapper.filterAndRankUsers(pool, "thuy", null, 20);
        assertEquals(1, thuyHits.size());
        assertEquals("u_thuy", thuyHits.get(0).getUid());
    }
}
