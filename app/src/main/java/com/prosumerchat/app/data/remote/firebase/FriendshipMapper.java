package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.FriendEntity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * FriendshipMapper — Lớp tiện ích thuần Java chứa quy ước schema Firestore (/users, /friendships),
 * chuẩn hóa truy vấn tiền tố (startAt/endAt) và ánh xạ hai chiều giữa Firestore document và Room FriendEntity.
 *
 * Thiết kế không phụ thuộc Android/Firebase runtime để dễ dàng chạy JVM Unit Test.
 * Phụ trách: Dev B (Friends & Search).
 */
public final class FriendshipMapper {

    // ── Tên Collection Firestore ────────────────────────────────────────
    public static final String COLLECTION_USERS = "users";
    public static final String COLLECTION_FRIENDSHIPS = "friendships";

    // ── Trường của /users/{uid} (khớp schema Dev A FirebaseAuthDataSource) ──
    public static final String FIELD_UID = "uid";
    public static final String FIELD_USERNAME = "username";
    public static final String FIELD_DISPLAY_NAME = "displayName";
    public static final String FIELD_DISPLAY_NAME_LOWER = "displayNameLower";
    public static final String FIELD_EMAIL = "email";
    public static final String FIELD_AVATAR_URL = "avatarUrl";
    public static final String FIELD_BIO = "bio";

    // ── Trường của /friendships/{pairId} ────────────────────────────────
    public static final String FIELD_PAIR_ID = "pairId";
    public static final String FIELD_USERS = "users";
    public static final String FIELD_REQUESTER_ID = "requesterId";
    public static final String FIELD_RECEIVER_ID = "receiverId";
    public static final String FIELD_STATUS = "status";
    public static final String FIELD_BLOCKED_BY = "blockedBy";
    public static final String FIELD_USER_PROFILES = "userProfiles";
    public static final String FIELD_CREATED_AT = "createdAt";
    public static final String FIELD_UPDATED_AT = "updatedAt";

    // ── Trạng thái trên Firestore (/friendships) ────────────────────────
    public static final String REMOTE_STATUS_PENDING = "PENDING";
    public static final String REMOTE_STATUS_ACCEPTED = "ACCEPTED";
    public static final String REMOTE_STATUS_BLOCKED = "BLOCKED";

    // ── Cấu hình tìm kiếm tiền tố ───────────────────────────────────────
    /** Hậu tố Unicode lớn nhất dùng cho truy vấn tiền tố Firestore: startAt(q) -> endAt(q + \uf8ff). */
    public static final String PREFIX_UPPER_BOUND_SUFFIX = "\uf8ff";
    /** Độ dài tối thiểu của từ khóa tìm kiếm để gửi truy vấn lên Firestore. */
    public static final int MIN_SEARCH_QUERY_LENGTH = 2;
    /** Thời gian debounce tìm kiếm (ms). */
    public static final long SEARCH_DEBOUNCE_MS = 300L;
    /** Số kết quả tối đa mỗi truy vấn tìm kiếm. */
    public static final long SEARCH_RESULT_LIMIT = 20L;

    private FriendshipMapper() {
        // Utility class
    }

    /**
     * Tạo Document ID đối xứng duy nhất cho cặp người dùng trong /friendships/{pairId}.
     * Đảm bảo buildPairId(A, B).equals(buildPairId(B, A)).
     */
    @NonNull
    public static String buildPairId(@NonNull String uidA, @NonNull String uidB) {
        if (uidA.compareTo(uidB) <= 0) {
            return uidA + "_" + uidB;
        }
        return uidB + "_" + uidA;
    }

    /**
     * Chuẩn hóa từ khóa tìm kiếm (trim + chữ thường) cho truy vấn tiền tố Firestore (email / displayNameLower).
     */
    @NonNull
    public static String normalizePrefixQuery(@Nullable String rawQuery) {
        if (rawQuery == null) {
            return "";
        }
        return rawQuery.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Chuẩn hóa tiền tố cho trường username (bỏ ký tự '@' ở đầu nếu người dùng gõ @username + chữ thường).
     */
    @NonNull
    public static String normalizeUsernamePrefix(@Nullable String rawQuery) {
        String normalized = normalizePrefixQuery(rawQuery);
        while (normalized.startsWith("@")) {
            normalized = normalized.substring(1).trim();
        }
        return normalized;
    }

    /**
     * Giữ nguyên chữ hoa/thường sau khi trim để truy vấn trực tiếp trường displayName trên Firestore.
     */
    @NonNull
    public static String normalizeDisplayNamePrefix(@Nullable String rawQuery) {
        if (rawQuery == null) {
            return "";
        }
        return rawQuery.trim();
    }

    /**
     * Viết hoa chữ cái đầu tiên (vd: "minh" -> "Minh") giúp khớp displayName khi người dùng gõ chữ thường.
     */
    @NonNull
    public static String capitalizeFirstChar(@NonNull String input) {
        if (input.isEmpty()) {
            return input;
        }
        return input.substring(0, 1).toUpperCase(Locale.ROOT) + input.substring(1);
    }

    /**
     * Tạo cận trên cho truy vấn tiền tố Firestore: endAt(normalizedPrefix + "\uf8ff").
     */
    @NonNull
    public static String buildPrefixEndBound(@NonNull String normalizedPrefix) {
        return normalizedPrefix + PREFIX_UPPER_BOUND_SUFFIX;
    }

    /**
     * Kiểm tra từ khóa sau khi bỏ '@' đầu dòng có đủ độ dài tối thiểu (>= 2 ký tự) hay không.
     */
    public static boolean isValidSearchQuery(@Nullable String rawQuery) {
        return normalizeUsernamePrefix(rawQuery).length() >= MIN_SEARCH_QUERY_LENGTH;
    }

    /**
     * Ánh xạ trạng thái từ Firestore (/friendships) sang trạng thái Room (FriendEntity)
     * theo góc nhìn của người dùng hiện tại (currentUserId).
     */
    @Nullable
    public static String mapRemoteStatusToLocal(
            @Nullable String remoteStatus,
            @Nullable String requesterId,
            @Nullable String receiverId,
            @NonNull String currentUserId
    ) {
        return mapRemoteStatusToLocal(remoteStatus, requesterId, receiverId, null, currentUserId);
    }

    /**
     * Ánh xạ trạng thái từ Firestore (/friendships) sang trạng thái Room cục bộ,
     * phân biệt người chủ động chặn ({@link FriendEntity#STATUS_BLOCKED}) với người bị chặn
     * ({@link FriendEntity#STATUS_BLOCKED_BY_OTHER}).
     */
    @Nullable
    public static String mapRemoteStatusToLocal(
            @Nullable String remoteStatus,
            @Nullable String requesterId,
            @Nullable String receiverId,
            @Nullable String blockedBy,
            @NonNull String currentUserId
    ) {
        if (remoteStatus == null) {
            return null;
        }
        switch (remoteStatus) {
            case REMOTE_STATUS_ACCEPTED:
                return FriendEntity.STATUS_ACCEPTED;
            case REMOTE_STATUS_BLOCKED:
                if (blockedBy == null || blockedBy.trim().isEmpty() || currentUserId.equals(blockedBy)) {
                    return FriendEntity.STATUS_BLOCKED;
                }
                return FriendEntity.STATUS_BLOCKED_BY_OTHER;
            case REMOTE_STATUS_PENDING:
                if (currentUserId.equals(requesterId)) {
                    return FriendEntity.STATUS_PENDING_SENT;
                }
                if (currentUserId.equals(receiverId)) {
                    return FriendEntity.STATUS_PENDING_RECEIVED;
                }
                return null;
            default:
                return null;
        }
    }

    /**
     * Chuyển đổi dữ liệu Map từ một document /friendships/{pairId} sang Room FriendEntity
     * theo góc nhìn của currentUserId.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static FriendEntity mapToFriendEntity(
            @NonNull String currentUserId,
            @Nullable Map<String, Object> data,
            long createdAtMillis,
            long updatedAtMillis
    ) {
        if (data == null) {
            return null;
        }

        String requesterId = asString(data.get(FIELD_REQUESTER_ID));
        String receiverId = asString(data.get(FIELD_RECEIVER_ID));
        String remoteStatus = asString(data.get(FIELD_STATUS));
        String blockedBy = asString(data.get(FIELD_BLOCKED_BY));

        String otherUid = resolveOtherUserId(currentUserId, data, requesterId, receiverId);
        if (otherUid == null || otherUid.isEmpty()) {
            return null;
        }

        String localStatus = mapRemoteStatusToLocal(remoteStatus, requesterId, receiverId, blockedBy, currentUserId);
        if (localStatus == null) {
            return null;
        }

        String displayName = "";
        String email = null;
        String avatarUrl = null;
        String bio = null;

        Object profilesObj = data.get(FIELD_USER_PROFILES);
        if (profilesObj instanceof Map<?, ?>) {
            Map<String, Object> profilesMap = (Map<String, Object>) profilesObj;
            Object otherProfileObj = profilesMap.get(otherUid);
            if (otherProfileObj instanceof Map<?, ?>) {
                Map<String, Object> otherProfile = (Map<String, Object>) otherProfileObj;
                String name = asString(otherProfile.get(FIELD_DISPLAY_NAME));
                if (name != null) {
                    displayName = name;
                }
                email = asString(otherProfile.get(FIELD_EMAIL));
                avatarUrl = asString(otherProfile.get(FIELD_AVATAR_URL));
                bio = asString(otherProfile.get(FIELD_BIO));
            }
        }

        if (displayName.isEmpty()) {
            displayName = (email != null && !email.isEmpty()) ? email : otherUid;
        }

        long now = System.currentTimeMillis();
        long created = createdAtMillis > 0 ? createdAtMillis : now;
        long updated = updatedAtMillis > 0 ? updatedAtMillis : created;

        return new FriendEntity(
                FriendEntity.buildFriendshipId(currentUserId, otherUid),
                currentUserId,
                otherUid,
                displayName,
                email,
                avatarUrl,
                bio,
                localStatus,
                created,
                updated
        );
    }

    /**
     * Xác định UID của đối phương trong một document /friendships.
     */
    @Nullable
    public static String resolveOtherUserId(
            @NonNull String currentUserId,
            @Nullable Map<String, Object> data,
            @Nullable String requesterId,
            @Nullable String receiverId
    ) {
        if (data != null) {
            Object usersObj = data.get(FIELD_USERS);
            if (usersObj instanceof List<?>) {
                for (Object item : (List<?>) usersObj) {
                    if (item instanceof String && !currentUserId.equals(item)) {
                        return (String) item;
                    }
                }
            }
        }
        if (currentUserId.equals(requesterId)) {
            return receiverId;
        }
        if (currentUserId.equals(receiverId)) {
            return requesterId;
        }
        return null;
    }

    /**
     * Tạo payload Map cho snapshot hồ sơ người dùng nhúng bên trong /friendships/{pairId}.
     */
    @NonNull
    public static Map<String, Object> buildUserProfileMap(@NonNull UserSearchModel user) {
        Map<String, Object> profile = new HashMap<>();
        profile.put(FIELD_DISPLAY_NAME, user.getDisplayName());
        profile.put(FIELD_EMAIL, user.getEmail());
        profile.put(FIELD_AVATAR_URL, user.getAvatarUrl());
        profile.put(FIELD_BIO, user.getBio());
        return profile;
    }

    /**
     * Tạo payload Map hoàn chỉnh khi ghi mới một document vào /friendships/{pairId}.
     */
    @NonNull
    public static Map<String, Object> buildFriendshipDocument(
            @NonNull UserSearchModel requester,
            @NonNull UserSearchModel receiver,
            @NonNull String remoteStatus,
            @Nullable String blockedBy,
            long timestampMillis
    ) {
        String pairId = buildPairId(requester.getUid(), receiver.getUid());
        List<String> users = requester.getUid().compareTo(receiver.getUid()) <= 0
                ? Arrays.asList(requester.getUid(), receiver.getUid())
                : Arrays.asList(receiver.getUid(), requester.getUid());

        Map<String, Object> userProfiles = new HashMap<>();
        userProfiles.put(requester.getUid(), buildUserProfileMap(requester));
        userProfiles.put(receiver.getUid(), buildUserProfileMap(receiver));

        Map<String, Object> doc = new HashMap<>();
        doc.put(FIELD_PAIR_ID, pairId);
        doc.put(FIELD_USERS, users);
        doc.put(FIELD_REQUESTER_ID, requester.getUid());
        doc.put(FIELD_RECEIVER_ID, receiver.getUid());
        doc.put(FIELD_STATUS, remoteStatus);
        doc.put(FIELD_BLOCKED_BY, blockedBy);
        doc.put(FIELD_USER_PROFILES, userProfiles);
        doc.put(FIELD_CREATED_AT, timestampMillis);
        doc.put(FIELD_UPDATED_AT, timestampMillis);
        return doc;
    }

    /**
     * Gộp và loại trùng nhiều danh sách kết quả tìm kiếm (username / email / displayName),
     * đồng thời loại bỏ chính currentUserId.
     */
    @NonNull
    public static List<UserSearchModel> mergeSearchResultBatches(
            @Nullable List<List<UserSearchModel>> batches,
            @Nullable String excludeUid
    ) {
        Map<String, UserSearchModel> unique = new LinkedHashMap<>();
        if (batches != null) {
            for (List<UserSearchModel> batch : batches) {
                appendUsers(unique, batch, excludeUid);
            }
        }
        return new ArrayList<>(unique.values());
    }

    /**
     * Gộp và loại trùng kết quả tìm kiếm theo tên và theo email, đồng thời loại bỏ chính currentUserId.
     */
    @NonNull
    public static List<UserSearchModel> mergeSearchResults(
            @Nullable List<UserSearchModel> byName,
            @Nullable List<UserSearchModel> byEmail,
            @Nullable String excludeUid
    ) {
        return mergeSearchResultBatches(Arrays.asList(byName, byEmail), excludeUid);
    }

    private static void appendUsers(
            @NonNull Map<String, UserSearchModel> target,
            @Nullable List<UserSearchModel> source,
            @Nullable String excludeUid
    ) {
        if (source == null) {
            return;
        }
        for (UserSearchModel user : source) {
            if (user == null) {
                continue;
            }
            String uid = user.getUid();
            if (uid.isEmpty() || uid.equals(excludeUid)) {
                continue;
            }
            if (!target.containsKey(uid)) {
                target.put(uid, user);
            }
        }
    }

    @Nullable
    public static String asString(@Nullable Object value) {
        return value instanceof String ? (String) value : null;
    }

    /**
     * Kiểm tra một bản ghi FriendEntity có khớp từ khóa lọc cục bộ (offline search)
     * theo tên hiển thị hoặc email hay không (không phân biệt chữ hoa/thường).
     */
    public static boolean matchesOfflineQuery(
            @NonNull FriendEntity item,
            @Nullable String rawKeyword
    ) {
        String normalized = normalizePrefixQuery(rawKeyword);
        if (normalized.isEmpty()) {
            return true;
        }
        String name = item.getFriendDisplayName().toLowerCase(Locale.ROOT);
        if (name.contains(normalized)) {
            return true;
        }
        String email = item.getFriendEmail();
        return email != null && email.toLowerCase(Locale.ROOT).contains(normalized);
    }
}
