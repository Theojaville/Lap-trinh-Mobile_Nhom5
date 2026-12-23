package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.FriendEntity;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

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
    public static final String REMOTE_STATUS_FRIEND = "FRIEND";
    public static final String REMOTE_STATUS_BLOCKED = "BLOCKED";

    /**
     * Kiểm tra trạng thái trên Firestore có tương đương "đã kết bạn" (ACCEPTED hoặc FRIEND theo SRS) hay không.
     */
    public static boolean isRemoteAcceptedStatus(@Nullable String remoteStatus) {
        return REMOTE_STATUS_ACCEPTED.equals(remoteStatus) || REMOTE_STATUS_FRIEND.equals(remoteStatus);
    }

    // ── Cấu hình tìm kiếm tiền tố ───────────────────────────────────────
    /** Hậu tố Unicode lớn nhất dùng cho truy vấn tiền tố Firestore: startAt(q) -> endAt(q + \uf8ff). */
    public static final String PREFIX_UPPER_BOUND_SUFFIX = "\uf8ff";
    /** Độ dài tối thiểu của từ khóa tìm kiếm để gửi truy vấn lên Firestore. */
    public static final int MIN_SEARCH_QUERY_LENGTH = 2;
    /** Thời gian debounce tìm kiếm (ms). */
    public static final long SEARCH_DEBOUNCE_MS = 300L;
    /** Số kết quả tối đa mỗi truy vấn tìm kiếm. */
    public static final long SEARCH_RESULT_LIMIT = 20L;
    private static final Pattern COMBINING_MARKS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern TOKEN_SPLIT_PATTERN = Pattern.compile("[\\s_@.,\\-]+");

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

    public static final String FIELD_PHONE_NUMBER = "phoneNumber";
    public static final String FIELD_ALLOW_FIND_BY_PHONE = "privacy.allowFindByPhone";

    /**
     * Trả về SĐT E.164 nếu từ khóa là một số điện thoại đầy đủ, ngược lại null.
     * Chỉ khớp chính xác (không tìm theo tiền tố) để tránh dò quét danh bạ.
     */
    @Nullable
    public static String toPhoneSearchKey(@Nullable String rawQuery) {
        if (rawQuery == null || !rawQuery.trim().matches("\\+?[\\d\\s\\-().]+")) return null;
        try {
            String phone = com.prosumerchat.app.util.ValidationUtils.normalizePhoneNumber(rawQuery);
            return phone.isEmpty() ? null : phone;
        } catch (IllegalArgumentException e) {
            return null;
        }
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
            case REMOTE_STATUS_FRIEND:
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
     * Chuẩn hóa chuỗi tiếng Việt về chữ thường không dấu (NFD + chuyển đ/Đ -> d)
     * phục vụ lọc danh bạ offline thân thiện với người dùng Việt Nam.
     */
    @NonNull
    public static String stripVietnameseDiacritics(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "";
        }
        String replaced = raw.trim()
                .replace('đ', 'd')
                .replace('Đ', 'D');
        String decomposed = Normalizer.normalize(replaced, Normalizer.Form.NFD);
        return COMBINING_MARKS_PATTERN.matcher(decomposed)
                .replaceAll("")
                .toLowerCase(Locale.ROOT);
    }

    /**
     * Tính khoảng cách Damerau-Levenshtein (hỗ trợ thay thế, thêm, xóa và đảo 2 ký tự liền kề)
     * phục vụ tìm kiếm mờ (Fuzzy Search) tiếng Việt không dấu (ví dụ: "dunh" <-> "dinh"/"dung" = 1).
     */
    public static int damerauLevenshteinDistance(@NonNull String a, @NonNull String b) {
        int lenA = a.length();
        int lenB = b.length();
        if (lenA == 0) {
            return lenB;
        }
        if (lenB == 0) {
            return lenA;
        }

        int[][] dp = new int[lenA + 1][lenB + 1];
        for (int i = 0; i <= lenA; i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= lenB; j++) {
            dp[0][j] = j;
        }

        for (int i = 1; i <= lenA; i++) {
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                char cb = b.charAt(j - 1);
                int cost = (ca == cb) ? 0 : 1;
                int del = dp[i - 1][j] + 1;
                int ins = dp[i][j - 1] + 1;
                int sub = dp[i - 1][j - 1] + cost;
                int best = Math.min(Math.min(del, ins), sub);

                if (i > 1 && j > 1
                        && ca == b.charAt(j - 2)
                        && a.charAt(i - 2) == cb) {
                    best = Math.min(best, dp[i - 2][j - 2] + 1);
                }
                dp[i][j] = best;
            }
        }
        return dp[lenA][lenB];
    }

    /**
     * Ngưỡng sai số tối đa cho Fuzzy Match theo độ dài từ khóa:
     * - 1–2 ký tự: 0 (chỉ khớp tiền tố/chính xác để tránh nhiễu)
     * - 3–5 ký tự: 1 (ví dụ "dunh" khớp "dinh", "định", "dung", "dũng")
     * - >= 6 ký tự: 2 (ví dụ "nguyne" khớp "nguyen")
     */
    public static int maxAllowedFuzzyDistance(int queryLength) {
        if (queryLength < 3) {
            return 0;
        }
        if (queryLength <= 5) {
            return 1;
        }
        return 2;
    }

    /**
     * Chấm điểm khớp (0 = không khớp, tối đa 100 = khớp chính xác) giữa một trường văn bản
     * và từ khóa tìm kiếm, hỗ trợ tiếng Việt không dấu và tìm kiếm mờ (Fuzzy).
     */
    public static int computeFieldMatchScore(@Nullable String fieldValue, @Nullable String rawKeyword) {
        String normalized = normalizePrefixQuery(rawKeyword);
        if (normalized.isEmpty()) {
            return 100;
        }
        String foldedQuery = stripVietnameseDiacritics(normalized);
        if (fieldValue == null || fieldValue.trim().isEmpty() || foldedQuery.isEmpty()) {
            return 0;
        }
        return computeFieldMatchScoreInternal(fieldValue, normalized, foldedQuery);
    }

    private static int computeFieldMatchScoreInternal(
            @NonNull String fieldValue,
            @NonNull String lowerQuery,
            @NonNull String foldedQuery
    ) {
        String lowerField = fieldValue.trim().toLowerCase(Locale.ROOT);
        String foldedField = stripVietnameseDiacritics(fieldValue);

        if (lowerField.equals(lowerQuery) || foldedField.equals(foldedQuery)) {
            return 100;
        }
        if (lowerField.startsWith(lowerQuery) || foldedField.startsWith(foldedQuery)) {
            return 90;
        }

        String[] fieldTokens = TOKEN_SPLIT_PATTERN.split(foldedField);
        String[] queryTokens = TOKEN_SPLIT_PATTERN.split(foldedQuery);

        // Nếu từ khóa có nhiều từ (ví dụ "van dunh"), mỗi từ khóa phải khớp ít nhất 1 từ trong tên
        int nonEmptyQueryCount = 0;
        int minWordScore = Integer.MAX_VALUE;
        for (String qToken : queryTokens) {
            if (qToken.isEmpty()) {
                continue;
            }
            nonEmptyQueryCount++;
            int wordBest = scoreSingleQueryToken(qToken, fieldTokens, foldedField);
            if (wordBest == 0) {
                return 0;
            }
            minWordScore = Math.min(minWordScore, wordBest);
        }

        if (nonEmptyQueryCount > 1) {
            return minWordScore;
        }
        if (nonEmptyQueryCount == 1) {
            int best = minWordScore;
            if (best == 0 && (lowerField.contains(lowerQuery) || foldedField.contains(foldedQuery))) {
                return 60;
            }
            return best;
        }
        return 0;
    }

    private static int computeStrictStrangerFieldScore(
            @NonNull String fieldValue,
            @NonNull String lowerQuery,
            @NonNull String foldedQuery
    ) {
        String lowerField = fieldValue.trim().toLowerCase(Locale.ROOT);
        String foldedField = stripVietnameseDiacritics(fieldValue);

        if (lowerField.equals(lowerQuery) || foldedField.equals(foldedQuery)) {
            return 100;
        }
        if (lowerField.startsWith(lowerQuery) || foldedField.startsWith(foldedQuery)) {
            return 90;
        }
        if (foldedQuery.length() < 2) {
            return 0;
        }

        String[] fieldTokens = TOKEN_SPLIT_PATTERN.split(foldedField);
        String[] queryTokens = TOKEN_SPLIT_PATTERN.split(foldedQuery);
        int nonEmptyQueryCount = 0;
        int minWordScore = Integer.MAX_VALUE;
        for (String qToken : queryTokens) {
            if (qToken.isEmpty()) {
                continue;
            }
            nonEmptyQueryCount++;
            int wordBest = scoreSingleQueryTokenStrict(qToken, fieldTokens, foldedField);
            if (wordBest == 0) {
                return 0;
            }
            minWordScore = Math.min(minWordScore, wordBest);
        }
        if (nonEmptyQueryCount >= 1) {
            return minWordScore;
        }
        return 0;
    }

    private static int scoreSingleQueryTokenStrict(
            @NonNull String qToken,
            @NonNull String[] fieldTokens,
            @NonNull String foldedField
    ) {
        int best = 0;
        for (String fToken : fieldTokens) {
            if (fToken.isEmpty()) {
                continue;
            }
            if (fToken.equals(qToken)) {
                return 80;
            }
            if (fToken.startsWith(qToken)) {
                best = Math.max(best, 70);
                continue;
            }
            if (fToken.contains(qToken)) {
                best = Math.max(best, 60);
                continue;
            }
            if (qToken.length() >= 3
                    && fToken.charAt(0) == qToken.charAt(0)
                    && Math.abs(fToken.length() - qToken.length()) <= 1
                    && damerauLevenshteinDistance(qToken, fToken) <= 1) {
                best = Math.max(best, 48);
            }
        }
        if (best == 0 && foldedField.contains(qToken)) {
            return 60;
        }
        return best;
    }

    private static int scoreSingleQueryToken(
            @NonNull String qToken,
            @NonNull String[] fieldTokens,
            @NonNull String foldedField
    ) {
        int best = 0;
        int maxDist = maxAllowedFuzzyDistance(qToken.length());

        for (String fToken : fieldTokens) {
            if (fToken.isEmpty()) {
                continue;
            }
            if (fToken.equals(qToken)) {
                return 80;
            }
            if (fToken.startsWith(qToken)) {
                best = Math.max(best, 70);
                continue;
            }
            if (fToken.contains(qToken)) {
                best = Math.max(best, 60);
                continue;
            }
            if (maxDist > 0 && Math.abs(fToken.length() - qToken.length()) <= maxDist) {
                int dist = damerauLevenshteinDistance(qToken, fToken);
                if (dist <= maxDist) {
                    boolean sameInitial = fToken.charAt(0) == qToken.charAt(0);
                    int fuzzyScore = (dist == 1)
                            ? (sameInitial ? 48 : 45)
                            : (sameInitial ? 33 : 30);
                    best = Math.max(best, fuzzyScore);
                }
            }
        }

        if (best == 0 && foldedField.contains(qToken)) {
            return 60;
        }
        return best;
    }

    /**
     * Chấm điểm khớp offline cho FriendEntity theo biệt danh (ưu tiên), tên gốc và email.
     */
    public static int computeOfflineMatchScore(
            @NonNull FriendEntity item,
            @Nullable String nickname,
            @Nullable String rawKeyword
    ) {
        String normalized = normalizePrefixQuery(rawKeyword);
        if (normalized.isEmpty()) {
            return 100;
        }
        String foldedQuery = stripVietnameseDiacritics(normalized);
        int best = 0;
        if (nickname != null && !nickname.trim().isEmpty()) {
            best = Math.max(best, computeFieldMatchScoreInternal(nickname, normalized, foldedQuery));
        }
        best = Math.max(best, computeFieldMatchScoreInternal(item.getFriendDisplayName(), normalized, foldedQuery));
        if (item.getFriendEmail() != null && !item.getFriendEmail().trim().isEmpty()) {
            best = Math.max(best, computeFieldMatchScoreInternal(item.getFriendEmail(), normalized, foldedQuery));
        }
        return best;
    }

    public static boolean isValidExactEmail(@Nullable String email) {
        if (email == null) {
            return false;
        }
        String trimmed = email.trim();
        int at = trimmed.indexOf('@');
        if (at <= 0 || at != trimmed.lastIndexOf('@')) {
            return false;
        }
        int dot = trimmed.indexOf('.', at + 2);
        return dot > at + 1 && dot < trimmed.length() - 1 && !trimmed.contains(" ");
    }

    /**
     * Chấm điểm khớp cho kết quả tìm kiếm người lạ toàn hệ thống (UserSearchModel):
     * chỉ chấm theo tên hiển thị và username (bỏ email để chống dò hàng loạt theo tên miền).
     */
    public static int computeUserSearchScore(
            @NonNull UserSearchModel user,
            @Nullable String rawKeyword
    ) {
        String normalized = normalizePrefixQuery(rawKeyword);
        if (normalized.isEmpty()) {
            return 0;
        }
        String queryWithoutAt = normalized.startsWith("@") ? normalized.substring(1) : normalized;
        String foldedQuery = stripVietnameseDiacritics(queryWithoutAt);
        if (foldedQuery.isEmpty()) {
            return 0;
        }

        int best = computeStrictStrangerFieldScore(user.getDisplayName(), queryWithoutAt, foldedQuery);
        if (user.getUsername() != null && !user.getUsername().trim().isEmpty()) {
            best = Math.max(best, computeStrictStrangerFieldScore(user.getUsername(), queryWithoutAt, foldedQuery));
        }
        return best;
    }

    /**
     * Lọc và xếp hạng danh sách ứng viên UserSearchModel theo độ tương đồng giảm dần
     * (chính xác -> tiền tố -> chứa chuỗi -> gợi ý gần đúng Fuzzy), loại trùng và loại excludeUid.
     */
    @NonNull
    public static List<UserSearchModel> filterAndRankUsers(
            @Nullable List<UserSearchModel> candidates,
            @Nullable String rawKeyword,
            @Nullable String excludeUid,
            int limit
    ) {
        if (candidates == null || candidates.isEmpty()) {
            return new ArrayList<>();
        }
        Map<String, UserSearchModel> unique = new LinkedHashMap<>();
        appendUsers(unique, candidates, excludeUid);

        List<UserSearchModel> matched = new ArrayList<>();
        Map<String, Integer> scores = new HashMap<>();
        for (UserSearchModel user : unique.values()) {
            int score = computeUserSearchScore(user, rawKeyword);
            if (score > 0) {
                matched.add(user);
                scores.put(user.getUid(), score);
            }
        }

        matched.sort((a, b) -> {
            int scoreA = scores.getOrDefault(a.getUid(), 0);
            int scoreB = scores.getOrDefault(b.getUid(), 0);
            if (scoreA != scoreB) {
                return Integer.compare(scoreB, scoreA);
            }
            return a.getDisplayName().compareToIgnoreCase(b.getDisplayName());
        });

        if (limit > 0 && matched.size() > limit) {
            return new ArrayList<>(matched.subList(0, limit));
        }
        return matched;
    }

    /**
     * Kiểm tra một bản ghi FriendEntity có khớp từ khóa lọc cục bộ (offline search)
     * theo tên hiển thị hoặc email hay không (không phân biệt chữ hoa/thường, hỗ trợ không dấu & Fuzzy).
     */
    public static boolean matchesOfflineQuery(
            @NonNull FriendEntity item,
            @Nullable String rawKeyword
    ) {
        return matchesOfflineQuery(item, null, rawKeyword);
    }

    /**
     * Kiểm tra một bản ghi FriendEntity có khớp từ khóa lọc cục bộ (offline search)
     * theo biệt danh (nếu có), tên hiển thị gốc hoặc email — hỗ trợ tiếng Việt không dấu & Fuzzy
     * (ví dụ gõ "dunh" tìm ra "Đinh", "Định", "Dung", "Dũng").
     */
    public static boolean matchesOfflineQuery(
            @NonNull FriendEntity item,
            @Nullable String nickname,
            @Nullable String rawKeyword
    ) {
        return computeOfflineMatchScore(item, nickname, rawKeyword) > 0;
    }
}
