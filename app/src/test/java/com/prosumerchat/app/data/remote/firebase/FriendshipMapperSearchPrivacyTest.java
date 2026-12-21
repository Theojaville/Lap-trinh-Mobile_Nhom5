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
}
