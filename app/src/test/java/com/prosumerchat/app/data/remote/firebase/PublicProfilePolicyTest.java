package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * Unit test cho PublicProfilePolicy (FR-02.03 & FR-07.04):
 * - Chuẩn hóa & ưu tiên hiển thị biệt danh (Nickname)
 * - Quy tắc quyền riêng tư (EVERYONE / FRIENDS / NOBODY)
 * - Kiểm tra lý do báo cáo người dùng (/reports)
 */
public class PublicProfilePolicyTest {

    @Test
    public void resolvePrimaryTitle_prefersNicknameThenDisplayNameThenUsername() {
        assertEquals(
                "Sếp Minh",
                PublicProfilePolicy.resolvePrimaryTitle("Nguyễn Minh", "  Sếp Minh  ", "nminh", "uid1")
        );
        assertEquals(
                "Nguyễn Minh",
                PublicProfilePolicy.resolvePrimaryTitle("Nguyễn Minh", "   ", "nminh", "uid1")
        );
        assertEquals(
                "@nminh",
                PublicProfilePolicy.resolvePrimaryTitle("", null, "nminh", "uid1")
        );
        assertEquals(
                "uid1",
                PublicProfilePolicy.resolvePrimaryTitle(null, null, null, "uid1")
        );
    }

    @Test
    public void shouldShowOriginalNameSubtitle_onlyWhenNicknameDiffersFromDisplayName() {
        assertTrue(PublicProfilePolicy.shouldShowOriginalNameSubtitle("Nguyễn Văn A", "Anh A"));
        assertFalse(PublicProfilePolicy.shouldShowOriginalNameSubtitle("Nguyễn Văn A", "nguyễn văn a"));
        assertFalse(PublicProfilePolicy.shouldShowOriginalNameSubtitle("Nguyễn Văn A", ""));
        assertFalse(PublicProfilePolicy.shouldShowOriginalNameSubtitle("Nguyễn Văn A", null));
    }

    @Test
    public void normalizeNickname_trimsAndCapsAtMaxLength() {
        assertEquals("", PublicProfilePolicy.normalizeNickname("   "));
        String overLong = "a".repeat(PublicProfilePolicy.MAX_NICKNAME_LENGTH + 15);
        assertEquals(
                PublicProfilePolicy.MAX_NICKNAME_LENGTH,
                PublicProfilePolicy.normalizeNickname(overLong).length()
        );
    }

    @Test
    public void canViewByPrivacy_enforcesEveryoneFriendsAndNobody() {
        assertTrue(PublicProfilePolicy.canViewByPrivacy("EVERYONE", false));
        assertTrue(PublicProfilePolicy.canViewByPrivacy(null, false));

        assertTrue(PublicProfilePolicy.canViewByPrivacy("FRIENDS", true));
        assertFalse(PublicProfilePolicy.canViewByPrivacy("FRIENDS", false));

        assertFalse(PublicProfilePolicy.canViewByPrivacy("NOBODY", true));
        assertFalse(PublicProfilePolicy.canViewByPrivacy("NOBODY", false));
    }

    @Test
    public void reportReasonValidation_rejectsBlankAndAcceptsValidText() {
        assertFalse(PublicProfilePolicy.isValidReportReason(null));
        assertFalse(PublicProfilePolicy.isValidReportReason("   "));
        assertTrue(PublicProfilePolicy.isValidReportReason("Spam hoặc quảng cáo rác"));
    }

    @Test
    public void buildDirectChatId_isSymmetric() {
        assertEquals(
                PublicProfilePolicy.buildDirectChatId("uid_a", "uid_b"),
                PublicProfilePolicy.buildDirectChatId("uid_b", "uid_a")
        );
    }
}
