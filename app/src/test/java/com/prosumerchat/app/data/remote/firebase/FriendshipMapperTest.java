package com.prosumerchat.app.data.remote.firebase;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.local.room.FriendEntity;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Unit test cho logic chuẩn hóa tìm kiếm tiền tố (startAt/endAt) và ánh xạ
 * Firestore /friendships <-> Room FriendEntity (Dev B).
 */
public class FriendshipMapperTest {

    @Test
    public void toPhoneSearchKey_normalizesPhonesAndRejectsOtherQueries() {
        assertEquals("+84912345678", FriendshipMapper.toPhoneSearchKey("0912 345 678"));
        assertEquals("+84912345678", FriendshipMapper.toPhoneSearchKey("+84912345678"));
        assertNull(FriendshipMapper.toPhoneSearchKey("0912")); // số chưa đủ -> không dò tiền tố
        assertNull(FriendshipMapper.toPhoneSearchKey("tuan"));
        assertNull(FriendshipMapper.toPhoneSearchKey("@tuan123"));
        assertNull(FriendshipMapper.toPhoneSearchKey(null));
    }

    @Test
    public void buildPairId_isSymmetricRegardlessOfOrder() {
        String idAB = FriendshipMapper.buildPairId("uid_alpha", "uid_beta");
        String idBA = FriendshipMapper.buildPairId("uid_beta", "uid_alpha");

        assertEquals("uid_alpha_uid_beta", idAB);
        assertEquals(idAB, idBA);
    }

    @Test
    public void prefixQueryNormalization_trimsLowercasesAndBuildsUpperBound() {
        String normalized = FriendshipMapper.normalizePrefixQuery("  NgUyEn  ");
        assertEquals("nguyen", normalized);
        assertEquals("nguyen\uf8ff", FriendshipMapper.buildPrefixEndBound(normalized));

        assertFalse(FriendshipMapper.isValidSearchQuery(null));
        assertFalse(FriendshipMapper.isValidSearchQuery(" "));
        assertFalse(FriendshipMapper.isValidSearchQuery("a"));
        assertFalse(FriendshipMapper.isValidSearchQuery("@a"));
        assertTrue(FriendshipMapper.isValidSearchQuery("an"));
        assertTrue(FriendshipMapper.isValidSearchQuery("@an"));

        assertEquals("minh_nguyen", FriendshipMapper.normalizeUsernamePrefix("  @Minh_Nguyen "));
        assertEquals("Minh", FriendshipMapper.capitalizeFirstChar("minh"));
        assertEquals("Nguyễn Văn A", FriendshipMapper.normalizeDisplayNamePrefix("  Nguyễn Văn A  "));
    }

    @Test
    public void mapRemoteStatusToLocal_handlesRequesterAndReceiverPerspectives() {
        assertEquals(
                FriendEntity.STATUS_PENDING_SENT,
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_PENDING, "u1", "u2", "u1")
        );
        assertEquals(
                FriendEntity.STATUS_PENDING_RECEIVED,
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_PENDING, "u1", "u2", "u2")
        );
        assertNull(
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_PENDING, "u1", "u2", "u3")
        );
        assertEquals(
                FriendEntity.STATUS_ACCEPTED,
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_ACCEPTED, "u1", "u2", "u2")
        );
        assertEquals(
                FriendEntity.STATUS_ACCEPTED,
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_FRIEND, "u1", "u2", "u1")
        );
        assertTrue(FriendshipMapper.isRemoteAcceptedStatus(FriendshipMapper.REMOTE_STATUS_ACCEPTED));
        assertTrue(FriendshipMapper.isRemoteAcceptedStatus(FriendshipMapper.REMOTE_STATUS_FRIEND));
        assertFalse(FriendshipMapper.isRemoteAcceptedStatus(FriendshipMapper.REMOTE_STATUS_PENDING));
        assertEquals(
                FriendEntity.STATUS_BLOCKED,
                FriendshipMapper.mapRemoteStatusToLocal(
                        FriendshipMapper.REMOTE_STATUS_BLOCKED, "u1", "u2", "u1")
        );
    }

    @Test
    public void buildAndMapFriendshipDocument_roundTripsBothSides() {
        UserSearchModel alice = new UserSearchModel(
                "uid_alice", "Alice Nguyen", "alice@example.com", "https://cdn/a.jpg", "Hi!");
        UserSearchModel bob = new UserSearchModel(
                "uid_bob", "Bob Tran", "bob@example.com", "https://cdn/b.jpg", "Hello!");

        long ts = 1700000000000L;
        Map<String, Object> doc = FriendshipMapper.buildFriendshipDocument(
                alice, bob, FriendshipMapper.REMOTE_STATUS_PENDING, null, ts);

        // Góc nhìn của Alice (người gửi)
        FriendEntity aliceView = FriendshipMapper.mapToFriendEntity("uid_alice", doc, ts, ts);
        assertNotNull(aliceView);
        assertEquals("uid_alice_uid_bob", aliceView.getFriendshipId());
        assertEquals("uid_bob", aliceView.getFriendUserId());
        assertEquals("Bob Tran", aliceView.getFriendDisplayName());
        assertEquals("bob@example.com", aliceView.getFriendEmail());
        assertEquals(FriendEntity.STATUS_PENDING_SENT, aliceView.getStatus());

        // Góc nhìn của Bob (người nhận)
        FriendEntity bobView = FriendshipMapper.mapToFriendEntity("uid_bob", doc, ts, ts);
        assertNotNull(bobView);
        assertEquals("uid_bob_uid_alice", bobView.getFriendshipId());
        assertEquals("uid_alice", bobView.getFriendUserId());
        assertEquals("Alice Nguyen", bobView.getFriendDisplayName());
        assertEquals("alice@example.com", bobView.getFriendEmail());
        assertEquals(FriendEntity.STATUS_PENDING_RECEIVED, bobView.getStatus());
    }

    @Test
    public void mergeSearchResults_deduplicatesAndExcludesCurrentUser() {
        UserSearchModel self = new UserSearchModel("me", "Me", "me@mail.com", null, null);
        UserSearchModel u1 = new UserSearchModel("u1", "An Le", "an@mail.com", null, null);
        UserSearchModel u2 = new UserSearchModel("u2", "Anh Vo", "anh@mail.com", null, null);

        List<UserSearchModel> merged = FriendshipMapper.mergeSearchResults(
                Arrays.asList(self, u1),
                Arrays.asList(u1, u2),
                "me"
        );

        assertEquals(2, merged.size());
        assertEquals("u1", merged.get(0).getUid());
        assertEquals("u2", merged.get(1).getUid());

        assertTrue(FriendshipMapper.mergeSearchResults(Collections.emptyList(), null, "me").isEmpty());
    }

    @Test
    public void matchesOfflineQuery_matchesNameOrEmailCaseInsensitively() {
        FriendEntity friend = new FriendEntity(
                "me", "u1", "Nguyễn Minh Anh", "minhanh@gmail.com", null, FriendEntity.STATUS_ACCEPTED);

        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, ""));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "minh"));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "gmail.com"));
        assertFalse(FriendshipMapper.matchesOfflineQuery(friend, "yahoo"));
    }

    @Test
    public void mapToFriendEntity_distinguishesBlockerAndBlockedOther() {
        UserSearchModel alice = new UserSearchModel(
                "uid_alice", "Alice Nguyen", "alice@example.com", null, null);
        UserSearchModel bob = new UserSearchModel(
                "uid_bob", "Bob Tran", "bob@example.com", null, null);

        long ts = 1700000001000L;
        Map<String, Object> blockedDoc = FriendshipMapper.buildFriendshipDocument(
                alice, bob, FriendshipMapper.REMOTE_STATUS_BLOCKED, "uid_alice", ts);

        // Người chủ động chặn (Alice) -> STATUS_BLOCKED (hiển thị ở tab Đã chặn và được Bỏ chặn)
        FriendEntity aliceView = FriendshipMapper.mapToFriendEntity("uid_alice", blockedDoc, ts, ts);
        assertNotNull(aliceView);
        assertEquals(FriendEntity.STATUS_BLOCKED, aliceView.getStatus());
        assertTrue(aliceView.isBlocked());
        assertTrue(aliceView.isAnyBlocked());

        // Người bị chặn (Bob) -> STATUS_BLOCKED_BY_OTHER (không hiện trong danh sách tự chặn)
        FriendEntity bobView = FriendshipMapper.mapToFriendEntity("uid_bob", blockedDoc, ts, ts);
        assertNotNull(bobView);
        assertEquals(FriendEntity.STATUS_BLOCKED_BY_OTHER, bobView.getStatus());
        assertFalse(bobView.isBlocked());
        assertTrue(bobView.isBlockedByOther());
        assertTrue(bobView.isAnyBlocked());
    }

    @Test
    public void stripVietnameseDiacritics_normalizesTonesAndDStroke() {
        assertEquals("nguyen van a", FriendshipMapper.stripVietnameseDiacritics("  Nguyễn Văn A  "));
        assertEquals("duc anh", FriendshipMapper.stripVietnameseDiacritics("Đức Anh"));
        assertEquals("phu sy", FriendshipMapper.stripVietnameseDiacritics("Phú Sỹ"));
        assertEquals("", FriendshipMapper.stripVietnameseDiacritics("   "));
        assertEquals("", FriendshipMapper.stripVietnameseDiacritics(null));
    }

    @Test
    public void matchesOfflineQuery_supportsVietnameseUnaccentedAndNickname() {
        FriendEntity friend = new FriendEntity(
                "me", "u1", "Nguyễn Đức Anh", "ducanh@gmail.com", null, FriendEntity.STATUS_ACCEPTED);

        // Khớp tên tiếng Việt có dấu khi nhập không dấu (bao gồm đ/Đ)
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "nguyen"));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "duc anh"));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "ĐỨC"));

        // Khớp cả biệt danh (có dấu hoặc không dấu) lẫn tên gốc
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "Sếp Đức", "sep"));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "Sếp Đức", "Sếp"));
        assertTrue(FriendshipMapper.matchesOfflineQuery(friend, "Sếp Đức", "nguyen"));
        assertFalse(FriendshipMapper.matchesOfflineQuery(friend, "Sếp Đức", "trung"));
    }

    @Test
    public void fuzzySearch_dunhMatchesDinhDungDungDinhAndRanksExactFirst() {
        assertEquals(1, FriendshipMapper.damerauLevenshteinDistance("dunh", "dinh"));
        assertEquals(1, FriendshipMapper.damerauLevenshteinDistance("dunh", "dung"));
        assertEquals(1, FriendshipMapper.damerauLevenshteinDistance("dugn", "dung"));

        UserSearchModel me = new UserSearchModel("me", "Nguyễn Văn Dũng", "me@mail.com", null, null);
        UserSearchModel exact = new UserSearchModel("u_exact", "Dunh Lê", "dunh@mail.com", null, null);
        UserSearchModel dinh = new UserSearchModel("u_dinh", "Đinh Quốc Bảo", "bao@mail.com", null, null);
        UserSearchModel dung1 = new UserSearchModel("u_dung1", "Trần Thị Dung", "dung@mail.com", null, null);
        UserSearchModel dung2 = new UserSearchModel("u_dung2", "Nguyễn Văn Dũng", "dung2@mail.com", null, null);
        UserSearchModel dinh2 = new UserSearchModel("u_dinh2", "Lê Minh Định", "dinh2@mail.com", null, null);
        UserSearchModel unrelated1 = new UserSearchModel("u_tuan", "Phạm Văn Tuấn", "tuan@mail.com", null, null);
        UserSearchModel unrelated2 = new UserSearchModel("u_minh", "Nguyễn Văn Minh", "minh@mail.com", null, null);

        List<UserSearchModel> ranked = FriendshipMapper.filterAndRankUsers(
                Arrays.asList(me, unrelated1, dinh, dung1, exact, dung2, unrelated2, dinh2),
                "dunh",
                "me",
                20
        );

        assertEquals(5, ranked.size());
        // Khớp chính xác / tiền tố luôn đứng đầu tiên
        assertEquals("u_exact", ranked.get(0).getUid());

        // Cả 4 gợi ý Đinh, Dung, Dũng, Định đều xuất hiện và loại trừ Tuấn, Minh, me
        List<String> resultIds = Arrays.asList(
                ranked.get(0).getUid(),
                ranked.get(1).getUid(),
                ranked.get(2).getUid(),
                ranked.get(3).getUid(),
                ranked.get(4).getUid()
        );
        assertTrue(resultIds.contains("u_dinh"));
        assertTrue(resultIds.contains("u_dung1"));
        assertTrue(resultIds.contains("u_dung2"));
        assertTrue(resultIds.contains("u_dinh2"));
        assertFalse(resultIds.contains("me"));
        assertFalse(resultIds.contains("u_tuan"));
        assertFalse(resultIds.contains("u_minh"));

        // Kiểm tra lọc offline danh bạ với từ khóa nhiều từ có lỗi gõ ("van dunh")
        FriendEntity fDung = new FriendEntity("me", "u_dung2", "Nguyễn Văn Dũng", "d@mail.com", null, FriendEntity.STATUS_ACCEPTED);
        FriendEntity fTuan = new FriendEntity("me", "u_tuan", "Phạm Văn Tuấn", "t@mail.com", null, FriendEntity.STATUS_ACCEPTED);
        assertTrue(FriendshipMapper.matchesOfflineQuery(fDung, null, "van dunh"));
        assertFalse(FriendshipMapper.matchesOfflineQuery(fTuan, null, "van dunh"));
    }
}
