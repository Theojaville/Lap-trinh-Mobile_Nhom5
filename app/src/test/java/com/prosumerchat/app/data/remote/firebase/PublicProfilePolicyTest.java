package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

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

    @Test
    public void normalizePrivacyLevel_supportsVietnameseAndEnglishLabels() {
        assertEquals(PublicProfileModel.PRIVACY_EVERYONE, PublicProfilePolicy.normalizePrivacyLevel("Mọi người"));
        assertEquals(PublicProfileModel.PRIVACY_FRIENDS, PublicProfilePolicy.normalizePrivacyLevel("Chỉ bạn bè"));
        assertEquals(PublicProfileModel.PRIVACY_NOBODY, PublicProfilePolicy.normalizePrivacyLevel("Không ai cả"));
        assertEquals(PublicProfileModel.PRIVACY_NOBODY, PublicProfilePolicy.normalizePrivacyLevel("NOBODY"));
        assertEquals(PublicProfileModel.PRIVACY_FRIENDS, PublicProfilePolicy.normalizePrivacyLevel("FRIENDS"));
        assertEquals(PublicProfileModel.PRIVACY_EVERYONE, PublicProfilePolicy.normalizePrivacyLevel(null));
    }

    @Test
    public void canViewPresence_enforcesSymmetricPrivacyRule() {
        // Người xem tắt lastSeen ("Không ai cả") -> không xem được của ai, kể cả bạn bè để "Mọi người"
        assertFalse(PublicProfilePolicy.canViewPresence("Không ai cả", "Mọi người", true));
        assertFalse(PublicProfilePolicy.canViewPresence("NOBODY", "EVERYONE", true));

        // Người xem bật lastSeen -> áp dụng cài đặt của đối phương theo quan hệ bạn bè
        assertTrue(PublicProfilePolicy.canViewPresence("Mọi người", "Chỉ bạn bè", true));
        assertFalse(PublicProfilePolicy.canViewPresence("Mọi người", "Chỉ bạn bè", false));
        assertFalse(PublicProfilePolicy.canViewPresence("Chỉ bạn bè", "Không ai cả", true));
        assertTrue(PublicProfilePolicy.canViewPresence("Chỉ bạn bè", "Mọi người", false));
    }

    @Test
    public void extractLastSeenPrivacy_readsLastSeenOrLastSeenVisibility() {
        Map<String, Object> withLastSeen = new HashMap<>();
        withLastSeen.put("lastSeen", "Chỉ bạn bè");
        assertEquals(PublicProfileModel.PRIVACY_FRIENDS, PublicProfilePolicy.extractLastSeenPrivacy(withLastSeen));

        Map<String, Object> withVisibility = new HashMap<>();
        withVisibility.put("lastSeenVisibility", "NOBODY");
        assertEquals(PublicProfileModel.PRIVACY_NOBODY, PublicProfilePolicy.extractLastSeenPrivacy(withVisibility));
    }

    @Test
    public void extractDirectChatPeerUid_extractsCanonicalPeerAndRejectsInvalid() {
        String chatId = PublicProfilePolicy.buildDirectChatId("uid_a", "uid_b");
        assertEquals("uid_b", PublicProfilePolicy.extractDirectChatPeerUid(chatId, "uid_a"));
        assertEquals("uid_a", PublicProfilePolicy.extractDirectChatPeerUid(chatId, "uid_b"));
        assertNull(PublicProfilePolicy.extractDirectChatPeerUid("grp_1234567890abcdef", "uid_a"));
        assertNull(PublicProfilePolicy.extractDirectChatPeerUid("saved_uid_a", "uid_a"));
    }

    @Test
    public void resolveDirectPeerIdentity_prioritizesPeerUserDocClearsStaleAvatarAndRespectsPrivacy() {
        // /users/{peerUid} là nguồn chân lý; nếu avatar rỗng thì xóa ảnh cũ từ friend/memberProfile
        PublicProfilePolicy.ResolvedDirectIdentity cleared = PublicProfilePolicy.resolveDirectPeerIdentity(
                null,
                "Peer Name",
                "",
                "EVERYONE",
                "Old Friend Name",
                "https://stale-friend-avatar.jpg",
                "Old Member Name",
                "https://stale-member-avatar.jpg",
                true,
                "uid_a_uid_b"
        );
        assertEquals("Peer Name", cleared.title);
        assertNull(cleared.avatarUrl);

        // Tôn trọng biệt danh cục bộ và quyền riêng tư avatarVisibility = FRIENDS
        PublicProfilePolicy.ResolvedDirectIdentity hiddenAvatar = PublicProfilePolicy.resolveDirectPeerIdentity(
                "Biệt danh",
                "Peer Name",
                "https://peer-avatar.jpg",
                "FRIENDS",
                null,
                null,
                null,
                null,
                false,
                "uid_a_uid_b"
        );
        assertEquals("Biệt danh", hiddenAvatar.title);
        assertNull(hiddenAvatar.avatarUrl);

        // Khi là bạn bè + avatarVisibility = FRIENDS -> giữ avatar
        PublicProfilePolicy.ResolvedDirectIdentity allowed = PublicProfilePolicy.resolveDirectPeerIdentity(
                null,
                "Peer Name",
                "https://peer-avatar.jpg",
                "FRIENDS",
                null,
                null,
                null,
                null,
                true,
                "uid_a_uid_b"
        );
        assertEquals("Peer Name", allowed.title);
        assertEquals("https://peer-avatar.jpg", allowed.avatarUrl);
    }

    @Test
    public void resolveVisibleAvatarUrl_appliesPrivacyAndHandlesBlank() {
        assertNull(PublicProfilePolicy.resolveVisibleAvatarUrl(null, "EVERYONE", true));
        assertNull(PublicProfilePolicy.resolveVisibleAvatarUrl("   ", "EVERYONE", true));
        assertEquals("https://a.jpg",
                PublicProfilePolicy.resolveVisibleAvatarUrl(" https://a.jpg ", "EVERYONE", false));
        assertNull(PublicProfilePolicy.resolveVisibleAvatarUrl("https://a.jpg", "FRIENDS", false));
        assertEquals("https://a.jpg",
                PublicProfilePolicy.resolveVisibleAvatarUrl("https://a.jpg", "FRIENDS", true));
        assertNull(PublicProfilePolicy.resolveVisibleAvatarUrl("https://a.jpg", "NOBODY", true));
    }
}
