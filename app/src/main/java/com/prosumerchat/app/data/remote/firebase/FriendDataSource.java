package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentChange;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QuerySnapshot;
import com.prosumerchat.app.data.local.room.FriendEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * FriendDataSource — Tầng truy cập dữ liệu từ xa (Firebase Firestore) cho chức năng
 * Tìm kiếm người dùng theo tiền tố (/users) và Quản lý quan hệ bạn bè (/friendships).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendDataSource {

    // ── Mã lỗi nghiệp vụ chuẩn để ViewModel ánh xạ sang @StringRes song ngữ VI/EN ──
    public static final String ERR_FIREBASE_UNCONFIGURED = "ERR_FIREBASE_UNCONFIGURED";
    public static final String ERR_SIGN_IN_REQUIRED = "ERR_SIGN_IN_REQUIRED";
    public static final String ERR_SELF_REQUEST = "ERR_SELF_REQUEST";
    public static final String ERR_USER_BLOCKED = "ERR_USER_BLOCKED";
    public static final String ERR_REQUEST_NOT_FOUND = "ERR_REQUEST_NOT_FOUND";
    public static final String ERR_NOT_AUTHORIZED = "ERR_NOT_AUTHORIZED";
    public static final String ERR_EMAIL_NOT_VERIFIED = "ERR_EMAIL_NOT_VERIFIED";
    public static final String ERR_NOT_FRIENDS = "ERR_NOT_FRIENDS";

    /** Callback chung trả kết quả bất đồng bộ về Repository. */
    public interface ResultCallback<T> {
        void onSuccess(@Nullable T data);
        void onError(@NonNull Exception error);
    }

    /** Listener đồng bộ realtime collection /friendships của người dùng hiện tại. */
    public interface FriendshipSyncListener {
        /**
         * Được gọi mỗi khi snapshot /friendships thay đổi.
         *
         * @param upserts              Các bản ghi mới thêm hoặc vừa cập nhật
         * @param removedFriendshipIds Danh sách friendshipId (góc nhìn Room) vừa bị xóa trên server
         * @param fullSnapshot         Toàn bộ danh sách quan hệ hiện tại trên server
         */
        void onSynced(
                @NonNull List<FriendEntity> upserts,
                @NonNull List<String> removedFriendshipIds,
                @NonNull List<FriendEntity> fullSnapshot
        );

        void onError(@NonNull Exception error);
    }

    private static final int FUZZY_TRIGGER_THRESHOLD = 8;
    private static final int MAX_FUZZY_SUGGESTIONS = 5;
    private static final long FUZZY_CANDIDATE_POOL_LIMIT = 100L;
    private static final long FUZZY_CACHE_TTL_MS = 30_000L;

    @Nullable
    private FirebaseFirestore firestore;
    @NonNull
    private List<UserSearchModel> cachedFuzzyPool = Collections.emptyList();
    private long cachedFuzzyPoolAtMs = 0L;

    public FriendDataSource() {
        // Khởi tạo lazy trong getFirestore() để tránh crash nếu FirebaseApp chưa cấu hình trên máy local.
    }

    public FriendDataSource(@NonNull FirebaseFirestore firestore) {
        this.firestore = firestore;
    }

    @Nullable
    private FirebaseFirestore getFirestore() {
        if (firestore == null) {
            try {
                firestore = FirebaseFirestore.getInstance();
            } catch (IllegalStateException e) {
                return null;
            }
        }
        return firestore;
    }

    /**
     * Tìm kiếm người dùng theo tiền tố trên collection /users sử dụng Firestore startAt / endAt.
     * Đồng bộ hoàn toàn với schema /users/{uid} của Dev A:
     * - Bắt đầu bằng '@' -> tìm trực tiếp theo trường username (1 query).
     * - Chứa '@' ở giữa -> tìm trực tiếp theo trường email (1 query).
     * - Ngược lại -> chạy song song theo username, email, displayName (giữ nguyên & viết hoa chữ đầu)
     *   và displayNameLower (nếu có), sau đó gộp kết quả không trùng lặp.
     */
    public void searchUsersByPrefix(
            @Nullable String rawQuery,
            @Nullable String excludeUid,
            @NonNull ResultCallback<List<UserSearchModel>> callback
    ) {
        if (!FriendshipMapper.isValidSearchQuery(rawQuery)) {
            callback.onSuccess(Collections.emptyList());
            return;
        }

        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String trimmed = FriendshipMapper.normalizeDisplayNamePrefix(rawQuery);
        String lower = FriendshipMapper.normalizePrefixQuery(rawQuery);
        String usernamePrefix = FriendshipMapper.normalizeUsernamePrefix(rawQuery);

        List<Task<QuerySnapshot>> queryTasks = new ArrayList<>();
        String phoneKey = FriendshipMapper.toPhoneSearchKey(rawQuery);

        if (phoneKey != null) {
            // FR: Tìm bạn bằng SĐT — khớp chính xác và tôn trọng cờ privacy.allowFindByPhone
            db.collection(FriendshipMapper.COLLECTION_USERS)
                    .whereEqualTo(FriendshipMapper.FIELD_PHONE_NUMBER, phoneKey)
                    .whereEqualTo(FriendshipMapper.FIELD_ALLOW_FIND_BY_PHONE, true)
                    .get()
                    .addOnSuccessListener(snapshot -> callback.onSuccess(
                            FriendshipMapper.mergeSearchResultBatches(
                                    Collections.singletonList(parseUserSnapshots(snapshot)), excludeUid)))
                    .addOnFailureListener(callback::onError);
            return;
        }

        if (trimmed.startsWith("@")) {
            // Tìm trực tiếp theo @username (trường username của Dev A luôn viết thường)
            queryTasks.add(buildPrefixQuery(db, FriendshipMapper.FIELD_USERNAME, usernamePrefix));
        } else if (lower.contains("@")) {
            // Mục 8A: Chỉ tìm theo email khi nhập đúng địa chỉ email đầy đủ (khớp chính xác 100%)
            if (!FriendshipMapper.isValidExactEmail(lower)) {
                callback.onSuccess(Collections.emptyList());
                return;
            }
            db.collection(FriendshipMapper.COLLECTION_USERS)
                    .whereEqualTo(FriendshipMapper.FIELD_EMAIL, lower)
                    .limit(1)
                    .get()
                    .addOnSuccessListener(snapshot -> callback.onSuccess(
                            FriendshipMapper.mergeSearchResultBatches(
                                    Collections.singletonList(parseUserSnapshots(snapshot)), excludeUid)))
                    .addOnFailureListener(callback::onError);
            return;
        } else {
            // Mục 8A: Tìm theo username và displayName, không tìm tiền tố trên email
            queryTasks.add(buildPrefixQuery(db, FriendshipMapper.FIELD_USERNAME, usernamePrefix));
            queryTasks.add(buildPrefixQuery(db, FriendshipMapper.FIELD_DISPLAY_NAME, trimmed));

            String capitalized = FriendshipMapper.capitalizeFirstChar(trimmed);
            if (!capitalized.equals(trimmed)) {
                queryTasks.add(buildPrefixQuery(db, FriendshipMapper.FIELD_DISPLAY_NAME, capitalized));
            }
            queryTasks.add(buildPrefixQuery(db, FriendshipMapper.FIELD_DISPLAY_NAME_LOWER, lower));
        }

        Tasks.whenAllComplete(queryTasks)
                .addOnSuccessListener(completedTasks -> {
                    boolean anySuccess = false;
                    Exception firstError = null;
                    List<List<UserSearchModel>> batches = new ArrayList<>(queryTasks.size());

                    for (Task<QuerySnapshot> task : queryTasks) {
                        if (task.isSuccessful()) {
                            anySuccess = true;
                            batches.add(parseUserSnapshots(task.getResult()));
                        } else if (firstError == null && task.getException() != null) {
                            firstError = task.getException();
                        }
                    }

                    if (!anySuccess) {
                        callback.onError(firstError != null
                                ? firstError
                                : new RuntimeException("Tìm kiếm người dùng thất bại"));
                        return;
                    }

                    List<UserSearchModel> merged = FriendshipMapper.mergeSearchResultBatches(batches, excludeUid);

                    // Nếu là tìm kiếm tên/@username từ >= 2 ký tự và kết quả tiền tố ít -> bổ sung gợi ý
                    // - 2 ký tự: chỉ khớp chính xác chuỗi con (tối đa 10 kết quả thêm, không fuzzy)
                    // - >= 3 ký tự: hỗ trợ fuzzy tiếng Việt (tối đa 5 gợi ý)
                    String queryCore = trimmed.startsWith("@") ? trimmed.substring(1).trim() : trimmed;
                    boolean allowFallback = queryCore.length() >= 2
                            && merged.size() < FUZZY_TRIGGER_THRESHOLD;

                    if (!allowFallback) {
                        callback.onSuccess(merged);
                        return;
                    }

                    enrichWithFuzzySuggestions(db, merged, rawQuery, excludeUid, callback);
                })
                .addOnFailureListener(callback::onError);
    }

    /**
     * Nạp nhóm ứng viên giới hạn (có cache 30s trên RAM để tiết kiệm quota Spark Plan),
     * sau đó lọc & xếp hạng trên Client bằng thuật toán Fuzzy tiếng Việt không dấu (Damerau-Levenshtein).
     */
    private void enrichWithFuzzySuggestions(
            @NonNull FirebaseFirestore db,
            @NonNull List<UserSearchModel> exactMatches,
            @Nullable String rawQuery,
            @Nullable String excludeUid,
            @NonNull ResultCallback<List<UserSearchModel>> callback
    ) {
        long now = System.currentTimeMillis();
        if (!cachedFuzzyPool.isEmpty() && (now - cachedFuzzyPoolAtMs) < FUZZY_CACHE_TTL_MS) {
            callback.onSuccess(combineAndRankFuzzy(exactMatches, cachedFuzzyPool, rawQuery, excludeUid));
            return;
        }

        db.collection(FriendshipMapper.COLLECTION_USERS)
                .limit(FUZZY_CANDIDATE_POOL_LIMIT)
                .get()
                .addOnSuccessListener(snapshot -> {
                    List<UserSearchModel> pool = parseUserSnapshots(snapshot);
                    cachedFuzzyPool = pool;
                    cachedFuzzyPoolAtMs = System.currentTimeMillis();
                    callback.onSuccess(combineAndRankFuzzy(exactMatches, pool, rawQuery, excludeUid));
                })
                .addOnFailureListener(error -> {
                    // Nếu fallback lỗi, vẫn trả kết quả tìm kiếm tiền tố chính xác
                    callback.onSuccess(exactMatches);
                });
    }

    @NonNull
    private List<UserSearchModel> combineAndRankFuzzy(
            @NonNull List<UserSearchModel> exactMatches,
            @NonNull List<UserSearchModel> candidatePool,
            @Nullable String rawQuery,
            @Nullable String excludeUid
    ) {
        List<UserSearchModel> rankedFuzzy = FriendshipMapper.filterAndRankUsers(
                candidatePool,
                rawQuery,
                excludeUid,
                (int) FriendshipMapper.SEARCH_RESULT_LIMIT
        );
        java.util.Set<String> seenUids = new java.util.HashSet<>();
        List<UserSearchModel> combined = new ArrayList<>();
        for (UserSearchModel m : exactMatches) {
            if (seenUids.add(m.getUid())) {
                combined.add(m);
            }
        }
        String cleanCore = rawQuery != null ? rawQuery.trim() : "";
        if (cleanCore.startsWith("@")) {
            cleanCore = cleanCore.substring(1).trim();
        }
        int maxExtra = cleanCore.length() == 2 ? 10 : MAX_FUZZY_SUGGESTIONS;

        int addedFuzzy = 0;
        for (UserSearchModel f : rankedFuzzy) {
            if (addedFuzzy >= maxExtra) {
                break;
            }
            if (seenUids.add(f.getUid())) {
                combined.add(f);
                addedFuzzy++;
            }
        }
        return combined;
    }

    @NonNull
    private Task<QuerySnapshot> buildPrefixQuery(
            @NonNull FirebaseFirestore db,
            @NonNull String field,
            @NonNull String prefix
    ) {
        return db.collection(FriendshipMapper.COLLECTION_USERS)
                .orderBy(field)
                .startAt(prefix)
                .endAt(FriendshipMapper.buildPrefixEndBound(prefix))
                .limit(FriendshipMapper.SEARCH_RESULT_LIMIT)
                .get();
    }

    /**
     * Lắng nghe realtime mọi quan hệ bạn bè / lời mời liên quan đến currentUserId trên /friendships.
     */
    @Nullable
    public ListenerRegistration listenFriendships(
            @NonNull String currentUserId,
            @NonNull FriendshipSyncListener listener
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            listener.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return null;
        }

        return db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS)
                .whereArrayContains(FriendshipMapper.FIELD_USERS, currentUserId)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (snapshots == null) {
                        return;
                    }

                    List<FriendEntity> upserts = new ArrayList<>();
                    List<String> removedIds = new ArrayList<>();

                    for (DocumentChange change : snapshots.getDocumentChanges()) {
                        DocumentSnapshot doc = change.getDocument();
                        if (change.getType() == DocumentChange.Type.REMOVED) {
                            String otherUid = FriendshipMapper.resolveOtherUserId(
                                    currentUserId,
                                    doc.getData(),
                                    doc.getString(FriendshipMapper.FIELD_REQUESTER_ID),
                                    doc.getString(FriendshipMapper.FIELD_RECEIVER_ID)
                            );
                            if (otherUid != null && !otherUid.isEmpty()) {
                                removedIds.add(FriendEntity.buildFriendshipId(currentUserId, otherUid));
                            }
                        } else {
                            FriendEntity entity = parseFriendshipDocument(currentUserId, doc);
                            if (entity != null) {
                                upserts.add(entity);
                            }
                        }
                    }

                    List<FriendEntity> fullSnapshot = new ArrayList<>();
                    for (DocumentSnapshot doc : snapshots.getDocuments()) {
                        FriendEntity entity = parseFriendshipDocument(currentUserId, doc);
                        if (entity != null) {
                            fullSnapshot.add(entity);
                        }
                    }

                    listener.onSynced(upserts, removedIds, fullSnapshot);
                });
    }

    /**
     * Gửi lời mời kết bạn dùng Firestore Transaction trên /friendships/{pairId}.
     * Nếu đối phương đã gửi lời mời trước (PENDING ngược chiều), tự động chấp nhận thành ACCEPTED.
     */
    public void sendFriendRequest(
            @NonNull UserSearchModel currentUser,
            @NonNull UserSearchModel targetUser,
            @NonNull ResultCallback<FriendEntity> callback
    ) {
        if (currentUser.getUid().equals(targetUser.getUid())) {
            callback.onError(new IllegalArgumentException(ERR_SELF_REQUEST));
            return;
        }

        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUser.getUid(), targetUser.getUid());
        DocumentReference docRef = db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS).document(pairId);

        db.runTransaction(transaction -> {
            DocumentSnapshot existing = transaction.get(docRef);
            long now = System.currentTimeMillis();

            if (existing.exists()) {
                String status = existing.getString(FriendshipMapper.FIELD_STATUS);
                String requesterId = existing.getString(FriendshipMapper.FIELD_REQUESTER_ID);

                if (FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(status)) {
                    throw new IllegalStateException(ERR_USER_BLOCKED);
                }

                if (FriendshipMapper.isRemoteAcceptedStatus(status)) {
                    FriendEntity accepted = parseFriendshipDocument(currentUser.getUid(), existing);
                    if (accepted != null) {
                        return accepted;
                    }
                    return buildLocalEntity(currentUser.getUid(), targetUser, FriendEntity.STATUS_ACCEPTED, now, now);
                }

                if (FriendshipMapper.REMOTE_STATUS_PENDING.equals(status)) {
                    if (currentUser.getUid().equals(requesterId)) {
                        // Đã gửi lời mời trước đó
                        return buildLocalEntity(currentUser.getUid(), targetUser, FriendEntity.STATUS_PENDING_SENT, now, now);
                    } else {
                        // Đối phương đã gửi lời mời trước -> tự động chấp nhận!
                        Map<String, Object> updates = new HashMap<>();
                        updates.put(FriendshipMapper.FIELD_STATUS, FriendshipMapper.REMOTE_STATUS_ACCEPTED);
                        updates.put(FriendshipMapper.FIELD_UPDATED_AT, now);
                        transaction.update(docRef, updates);
                        long createdAt = extractMillis(existing, FriendshipMapper.FIELD_CREATED_AT, now);
                        return buildLocalEntity(currentUser.getUid(), targetUser, FriendEntity.STATUS_ACCEPTED, createdAt, now);
                    }
                }
            }

            Map<String, Object> newDoc = FriendshipMapper.buildFriendshipDocument(
                    currentUser,
                    targetUser,
                    FriendshipMapper.REMOTE_STATUS_PENDING,
                    null,
                    now
            );
            transaction.set(docRef, newDoc);
            return buildLocalEntity(currentUser.getUid(), targetUser, FriendEntity.STATUS_PENDING_SENT, now, now);
        }).addOnSuccessListener(callback::onSuccess)
                .addOnFailureListener(callback::onError);
    }

    /**
     * Chấp nhận lời mời kết bạn đang ở trạng thái PENDING (chỉ receiverId mới được phép chấp nhận).
     */
    public void acceptFriendRequest(
            @NonNull String currentUserId,
            @NonNull String requesterUserId,
            @NonNull ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUserId, requesterUserId);
        DocumentReference docRef = db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS).document(pairId);

        db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(docRef);
            if (!snapshot.exists()) {
                throw new IllegalStateException(ERR_REQUEST_NOT_FOUND);
            }
            String status = snapshot.getString(FriendshipMapper.FIELD_STATUS);
            String receiverId = snapshot.getString(FriendshipMapper.FIELD_RECEIVER_ID);
            if (FriendshipMapper.isRemoteAcceptedStatus(status)) {
                return null;
            }
            if (!FriendshipMapper.REMOTE_STATUS_PENDING.equals(status)
                    || !currentUserId.equals(receiverId)) {
                throw new IllegalStateException(ERR_NOT_AUTHORIZED);
            }

            Map<String, Object> updates = new HashMap<>();
            updates.put(FriendshipMapper.FIELD_STATUS, FriendshipMapper.REMOTE_STATUS_ACCEPTED);
            updates.put(FriendshipMapper.FIELD_UPDATED_AT, System.currentTimeMillis());
            transaction.update(docRef, updates);
            return null;
        }).addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    /**
     * Từ chối lời mời nhận được, hủy lời mời đã gửi hoặc hủy kết bạn (xóa document /friendships/{pairId}).
     */
    public void deleteFriendship(
            @NonNull String currentUserId,
            @NonNull String otherUserId,
            @NonNull ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUserId, otherUserId);
        db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS)
                .document(pairId)
                .delete()
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    /**
     * Chặn người dùng trên /friendships/{pairId} bằng transaction:
     * lưu lại statusBeforeBlock để khi gỡ chặn khôi phục đúng trạng thái bạn bè.
     */
    public void blockUser(
            @NonNull UserSearchModel currentUser,
            @NonNull UserSearchModel targetUser,
            @NonNull ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUser.getUid(), targetUser.getUid());
        DocumentReference docRef = db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS).document(pairId);
        long now = System.currentTimeMillis();

        db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(docRef);
            if (!snapshot.exists()) {
                Map<String, Object> doc = FriendshipMapper.buildFriendshipDocument(
                        currentUser,
                        targetUser,
                        FriendshipMapper.REMOTE_STATUS_BLOCKED,
                        currentUser.getUid(),
                        now
                );
                transaction.set(docRef, doc);
                return null;
            }
            String existingStatus = snapshot.getString(FriendshipMapper.FIELD_STATUS);
            String existingBlockedBy = snapshot.getString(FriendshipMapper.FIELD_BLOCKED_BY);
            if (FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(existingStatus)
                    && existingBlockedBy != null
                    && !currentUser.getUid().equals(existingBlockedBy)) {
                throw new IllegalStateException(ERR_NOT_AUTHORIZED);
            }
            String statusBeforeBlock = FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(existingStatus)
                    ? snapshot.getString("statusBeforeBlock")
                    : existingStatus;

            Map<String, Object> updates = new HashMap<>();
            updates.put(FriendshipMapper.FIELD_STATUS, FriendshipMapper.REMOTE_STATUS_BLOCKED);
            updates.put(FriendshipMapper.FIELD_BLOCKED_BY, currentUser.getUid());
            updates.put("statusBeforeBlock", statusBeforeBlock);
            updates.put(FriendshipMapper.FIELD_UPDATED_AT, now);
            transaction.update(docRef, updates);
            return null;
        }).addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    /**
     * Bỏ chặn người dùng trên /friendships/{pairId}.
     * Nếu trước khi chặn là bạn bè (ACCEPTED/FRIEND) -> khôi phục về ACCEPTED;
     * ngược lại -> xoá document quan hệ.
     */
    public void unblockUser(
            @NonNull String currentUserId,
            @NonNull String blockedUserId,
            @NonNull ResultCallback<Boolean> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUserId, blockedUserId);
        DocumentReference docRef = db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS).document(pairId);

        db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(docRef);
            if (!snapshot.exists()) {
                return false;
            }
            String status = snapshot.getString(FriendshipMapper.FIELD_STATUS);
            String blockedBy = snapshot.getString(FriendshipMapper.FIELD_BLOCKED_BY);
            if (FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(status)
                    && blockedBy != null
                    && !currentUserId.equals(blockedBy)) {
                throw new IllegalStateException(ERR_NOT_AUTHORIZED);
            }
            String statusBeforeBlock = snapshot.getString("statusBeforeBlock");
            if (BlockPolicy.resolveUnblockAction(statusBeforeBlock)
                    == BlockPolicy.UnblockAction.RESTORE_ACCEPTED) {
                Map<String, Object> updates = new HashMap<>();
                updates.put(FriendshipMapper.FIELD_STATUS, FriendshipMapper.REMOTE_STATUS_ACCEPTED);
                updates.put(FriendshipMapper.FIELD_BLOCKED_BY, com.google.firebase.firestore.FieldValue.delete());
                updates.put("statusBeforeBlock", com.google.firebase.firestore.FieldValue.delete());
                updates.put(FriendshipMapper.FIELD_UPDATED_AT, System.currentTimeMillis());
                transaction.update(docRef, updates);
                return true;
            }
            transaction.delete(docRef);
            return false;
        }).addOnSuccessListener(restored -> callback.onSuccess(Boolean.TRUE.equals(restored)))
                .addOnFailureListener(callback::onError);
    }

    /**
     * Lấy thông tin hồ sơ của người dùng hiện tại từ /users/{uid}, fallback sang FirebaseUser nếu chưa có doc.
     */
    public void fetchUserProfile(
            @NonNull String uid,
            @Nullable FirebaseUser fallbackAuthUser,
            @NonNull ResultCallback<UserSearchModel> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onSuccess(buildFallbackProfile(uid, fallbackAuthUser));
            return;
        }

        db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(uid)
                .get()
                .addOnSuccessListener(doc -> {
                    if (doc != null && doc.exists()) {
                        UserSearchModel parsed = parseUserDocument(doc);
                        if (parsed != null) {
                            callback.onSuccess(parsed);
                            return;
                        }
                    }
                    callback.onSuccess(buildFallbackProfile(uid, fallbackAuthUser));
                })
                .addOnFailureListener(e -> callback.onSuccess(buildFallbackProfile(uid, fallbackAuthUser)));
    }

    @NonNull
    private List<UserSearchModel> parseUserSnapshots(@Nullable QuerySnapshot snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            return Collections.emptyList();
        }
        List<UserSearchModel> results = new ArrayList<>();
        for (DocumentSnapshot doc : snapshots.getDocuments()) {
            UserSearchModel user = parseUserDocument(doc);
            if (user != null) {
                results.add(user);
            }
        }
        return results;
    }

    @Nullable
    private UserSearchModel parseUserDocument(@NonNull DocumentSnapshot doc) {
        String uid = doc.getString(FriendshipMapper.FIELD_UID);
        if (uid == null || uid.isEmpty()) {
            uid = doc.getId();
        }
        if (uid.isEmpty()) {
            return null;
        }
        String username = doc.getString(FriendshipMapper.FIELD_USERNAME);
        String displayName = doc.getString(FriendshipMapper.FIELD_DISPLAY_NAME);
        String email = doc.getString(FriendshipMapper.FIELD_EMAIL);
        String avatarUrl = doc.getString(FriendshipMapper.FIELD_AVATAR_URL);
        String bio = doc.getString(FriendshipMapper.FIELD_BIO);
        Object privObj = doc.get("privacy");
        String avatarVis = privObj instanceof java.util.Map<?, ?>
                ? PublicProfilePolicy.extractAvatarPrivacy((java.util.Map<?, ?>) privObj)
                : PublicProfileModel.PRIVACY_EVERYONE;
        if (PublicProfileModel.PRIVACY_NOBODY.equals(avatarVis)) {
            avatarUrl = null;
        }

        if (displayName == null || displayName.trim().isEmpty()) {
            if (username != null && !username.trim().isEmpty()) {
                displayName = "@" + username.trim();
            } else if (email != null && !email.isEmpty()) {
                displayName = email;
            } else {
                displayName = uid;
            }
        }

        return new UserSearchModel(
                uid,
                username,
                displayName,
                email,
                avatarUrl,
                bio,
                UserSearchModel.STATUS_NONE,
                avatarVis
        );
    }

    @Nullable
    private FriendEntity parseFriendshipDocument(
            @NonNull String currentUserId,
            @NonNull DocumentSnapshot doc
    ) {
        long now = System.currentTimeMillis();
        long createdAt = extractMillis(doc, FriendshipMapper.FIELD_CREATED_AT, now);
        long updatedAt = extractMillis(doc, FriendshipMapper.FIELD_UPDATED_AT, createdAt);
        return FriendshipMapper.mapToFriendEntity(currentUserId, doc.getData(), createdAt, updatedAt);
    }

    private long extractMillis(@NonNull DocumentSnapshot doc, @NonNull String field, long fallback) {
        Object val = doc.get(field);
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        if (val instanceof Timestamp) {
            return ((Timestamp) val).toDate().getTime();
        }
        return fallback;
    }

    @NonNull
    private FriendEntity buildLocalEntity(
            @NonNull String currentUserId,
            @NonNull UserSearchModel target,
            @NonNull String localStatus,
            long createdAt,
            long updatedAt
    ) {
        return new FriendEntity(
                FriendEntity.buildFriendshipId(currentUserId, target.getUid()),
                currentUserId,
                target.getUid(),
                target.getDisplayName(),
                target.getEmail(),
                target.getAvatarUrl(),
                target.getBio(),
                localStatus,
                createdAt,
                updatedAt
        );
    }

    @NonNull
    private UserSearchModel buildFallbackProfile(@NonNull String uid, @Nullable FirebaseUser authUser) {
        String name = (authUser != null && authUser.getDisplayName() != null && !authUser.getDisplayName().isEmpty())
                ? authUser.getDisplayName()
                : (authUser != null && authUser.getEmail() != null ? authUser.getEmail() : uid);
        String email = authUser != null ? authUser.getEmail() : null;
        String avatar = (authUser != null && authUser.getPhotoUrl() != null)
                ? authUser.getPhotoUrl().toString()
                : null;
        return new UserSearchModel(uid, name, email, avatar, null);
    }
}
