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
}
