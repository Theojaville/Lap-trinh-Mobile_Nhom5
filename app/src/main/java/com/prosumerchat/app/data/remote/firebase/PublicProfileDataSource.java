package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldPath;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PublicProfileDataSource — Truy vấn và cập nhật dữ liệu Firestore phục vụ FR-02.03:
 * - Đọc hồ sơ người dùng từ /users/{targetUid} (bao gồm trường privacy FR-07.04)
 * - Đọc / ghi biệt danh tại /users/{myUid}/contacts/{targetUid}
 * - Đọc trạng thái quan hệ tại /friendships/{pairId}
 * - Truy vấn Nhóm chat chung (Mutual Groups) từ /chats (type = GROUP, memberIds chứa cả 2 UID)
 * - Gửi báo cáo vi phạm vào /reports
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class PublicProfileDataSource {

    public static final String SUBCOLLECTION_CONTACTS = "contacts";
    public static final String COLLECTION_CHATS = "chats";
    public static final String COLLECTION_REPORTS = "reports";

    public static final String FIELD_NICKNAME = "nickname";
    public static final String FIELD_TARGET_UID = "targetUid";
    public static final String FIELD_PRIVACY = "privacy";
    public static final String FIELD_TYPE = "type";
    public static final String FIELD_TITLE = "title";
    public static final String FIELD_MEMBER_IDS = "memberIds";
    public static final String FIELD_PARTICIPANTS = "participants";

    private static final String CHAT_TYPE_GROUP = "GROUP";
    private static final long MUTUAL_GROUP_QUERY_LIMIT = 50L;

    @Nullable
    private FirebaseFirestore getFirestoreOrNull() {
        try {
            return FirebaseFirestore.getInstance();
        } catch (IllegalStateException ex) {
            return null;
        }
    }

    /**
     * Tải toàn bộ thông tin PublicProfileModel (user + contact nickname + friendship + mutual groups).
     */
    public void loadPublicProfile(
            @NonNull String currentUid,
            @NonNull String targetUid,
            @Nullable String fallbackDisplayName,
            @Nullable String fallbackAvatarUrl,
            @Nullable String fallbackBio,
            @Nullable String localNicknameFallback,
            @NonNull FriendDataSource.ResultCallback<PublicProfileModel> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String pairId = FriendshipMapper.buildPairId(currentUid, targetUid);

        Task<DocumentSnapshot> userTask = db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(targetUid)
                .get();

        Task<DocumentSnapshot> contactTask = db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(currentUid)
                .collection(SUBCOLLECTION_CONTACTS)
                .document(targetUid)
                .get();

        Task<DocumentSnapshot> friendshipTask = db.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS)
                .document(pairId)
                .get();

        Task<QuerySnapshot> groupsTask = db.collection(COLLECTION_CHATS)
                .whereEqualTo(FIELD_TYPE, CHAT_TYPE_GROUP)
                .whereArrayContains(FIELD_MEMBER_IDS, currentUid)
                .limit(MUTUAL_GROUP_QUERY_LIMIT)
                .get();

        Tasks.whenAllComplete(userTask, contactTask, friendshipTask, groupsTask)
                .addOnCompleteListener(allTask -> {
                    DocumentSnapshot userDoc = userTask.isSuccessful() ? userTask.getResult() : null;
                    DocumentSnapshot contactDoc = contactTask.isSuccessful() ? contactTask.getResult() : null;
                    DocumentSnapshot friendshipDoc = friendshipTask.isSuccessful() ? friendshipTask.getResult() : null;
                    QuerySnapshot groupsSnap = groupsTask.isSuccessful() ? groupsTask.getResult() : null;

                    if (userDoc == null && fallbackDisplayName == null) {
                        Exception err = userTask.getException() != null
                                ? userTask.getException()
                                : new IllegalStateException("Unable to load user profile");
                        callback.onError(err);
                        return;
                    }

                    String username = userDoc != null ? userDoc.getString(FriendshipMapper.FIELD_USERNAME) : null;
                    String displayName = userDoc != null ? userDoc.getString(FriendshipMapper.FIELD_DISPLAY_NAME) : null;
                    if (displayName == null || displayName.trim().isEmpty()) {
                        displayName = (fallbackDisplayName != null && !fallbackDisplayName.trim().isEmpty())
                                ? fallbackDisplayName.trim()
                                : (username != null && !username.trim().isEmpty() ? "@" + username.trim() : targetUid);
                    }
                    String email = userDoc != null ? userDoc.getString(FriendshipMapper.FIELD_EMAIL) : null;
                    String avatarUrl = userDoc != null ? userDoc.getString(FriendshipMapper.FIELD_AVATAR_URL) : fallbackAvatarUrl;
                    String bio = userDoc != null ? userDoc.getString(FriendshipMapper.FIELD_BIO) : fallbackBio;

                    // Quyền riêng tư (FR-07.04)
                    String avatarVisibility = PublicProfileModel.PRIVACY_EVERYONE;
                    String lastSeenVisibility = PublicProfileModel.PRIVACY_EVERYONE;
                    if (userDoc != null && userDoc.exists()) {
                        Object rawPrivacy = userDoc.get(FIELD_PRIVACY);
                        if (rawPrivacy instanceof Map) {
                            Map<?, ?> privacyMap = (Map<?, ?>) rawPrivacy;
                            avatarVisibility = PublicProfilePolicy.normalizePrivacyLevel(
                                    readStringFromMap(privacyMap, "avatarVisibility", "avatar")
                            );
                            lastSeenVisibility = PublicProfilePolicy.extractLastSeenPrivacy(privacyMap);
                        }
                    }

                    // Biệt danh từ /users/{myUid}/contacts/{targetUid} (fallback local)
                    String nickname = null;
                    if (contactDoc != null && contactDoc.exists()) {
                        String remoteNickname = PublicProfilePolicy.normalizeNickname(contactDoc.getString(FIELD_NICKNAME));
                        if (!remoteNickname.isEmpty()) {
                            nickname = remoteNickname;
                        }
                    } else if (localNicknameFallback != null && !localNicknameFallback.trim().isEmpty()) {
                        nickname = PublicProfilePolicy.normalizeNickname(localNicknameFallback);
                    }

                    // Trạng thái quan hệ
                    String relationStatus = parseRelationStatus(currentUid, friendshipDoc);

                    // Nhóm chat chung (Mutual Groups)
                    List<MutualGroupItem> mutualGroups = extractMutualGroups(groupsSnap, targetUid);

                    PublicProfileModel model = new PublicProfileModel(
                            targetUid,
                            username,
                            displayName,
                            nickname,
                            email,
                            avatarUrl,
                            bio,
                            avatarVisibility,
                            lastSeenVisibility,
                            relationStatus,
                            mutualGroups
                    );
                    callback.onSuccess(model);
                });
    }

    /**
     * Lưu hoặc xóa biệt danh tại /users/{currentUid}/contacts/{targetUid}.
     */
    public void saveNickname(
            @NonNull String currentUid,
            @NonNull String targetUid,
            @NonNull String normalizedNickname,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        if (normalizedNickname.isEmpty()) {
            db.collection(FriendshipMapper.COLLECTION_USERS)
                    .document(currentUid)
                    .collection(SUBCOLLECTION_CONTACTS)
                    .document(targetUid)
                    .delete()
                    .addOnSuccessListener(unused -> callback.onSuccess(null))
                    .addOnFailureListener(callback::onError);
            return;
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put(FIELD_TARGET_UID, targetUid);
        payload.put(FIELD_NICKNAME, normalizedNickname);
        payload.put(FriendshipMapper.FIELD_UPDATED_AT, FieldValue.serverTimestamp());

        db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(currentUid)
                .collection(SUBCOLLECTION_CONTACTS)
                .document(targetUid)
                .set(payload, SetOptions.merge())
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    /**
     * Tải toàn bộ biệt danh đã đặt từ /users/{currentUid}/contacts để đồng bộ sang danh sách bạn bè.
     */
    public void fetchAllContactNicknames(
            @NonNull String currentUid,
            @NonNull FriendDataSource.ResultCallback<Map<String, String>> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(currentUid)
                .collection(SUBCOLLECTION_CONTACTS)
                .get()
                .addOnSuccessListener(snapshot -> {
                    Map<String, String> nicknames = new HashMap<>();
                    for (QueryDocumentSnapshot doc : snapshot) {
                        String normalized = PublicProfilePolicy.normalizeNickname(doc.getString(FIELD_NICKNAME));
                        if (!normalized.isEmpty()) {
                            nicknames.put(doc.getId(), normalized);
                        }
                    }
                    callback.onSuccess(nicknames);
                })
                .addOnFailureListener(callback::onError);
    }

    /**
     * Gửi báo cáo người dùng vào collection /reports trên Firestore (FR-02.03).
     */
    public void submitUserReport(
            @NonNull String reporterUid,
            @NonNull String reportedUid,
            @NonNull String reason,
            @NonNull String details,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        Map<String, Object> report = new HashMap<>();
        report.put("reporterId", reporterUid);
        report.put("reportedUid", reportedUid);
        report.put("reason", reason.trim());
        report.put("details", PublicProfilePolicy.sanitizeReportDetails(details));
        report.put("status", "OPEN");
        report.put("createdAt", FieldValue.serverTimestamp());

        db.collection(COLLECTION_REPORTS)
                .add(report)
                .addOnSuccessListener(docRef -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    public static final class UserSnapshotInfo {
        @NonNull
        public final String uid;
        @Nullable
        public final String displayName;
        @Nullable
        public final String avatarUrl;
        @NonNull
        public final String lastSeenPrivacy;
        @NonNull
        public final String avatarVisibility;

        public UserSnapshotInfo(@NonNull String uid,
                                @Nullable String displayName,
                                @Nullable String avatarUrl,
                                @NonNull String lastSeenPrivacy,
                                @NonNull String avatarVisibility) {
            this.uid = uid;
            this.displayName = displayName;
            this.avatarUrl = avatarUrl;
            this.lastSeenPrivacy = lastSeenPrivacy;
            this.avatarVisibility = avatarVisibility;
        }
    }

    @Nullable
    public ListenerRegistration listenUserInfo(
            @NonNull String uid,
            @NonNull FriendDataSource.ResultCallback<UserSnapshotInfo> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null || uid.trim().isEmpty()) {
            callback.onSuccess(new UserSnapshotInfo(uid, null, null,
                    PublicProfileModel.PRIVACY_EVERYONE, PublicProfileModel.PRIVACY_EVERYONE));
            return null;
        }
        return db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(uid.trim())
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        callback.onError(error);
                        return;
                    }
                    callback.onSuccess(extractUserSnapshotInfo(uid.trim(), snapshot));
                });
    }

    public void fetchUsersInfo(
            @NonNull Collection<String> uids,
            @NonNull FriendDataSource.ResultCallback<Map<String, UserSnapshotInfo>> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        List<String> uniqueUids = new ArrayList<>();
        for (String uid : uids) {
            if (uid != null && !uid.trim().isEmpty() && !uniqueUids.contains(uid.trim())) {
                uniqueUids.add(uid.trim());
            }
        }
        if (db == null || uniqueUids.isEmpty()) {
            callback.onSuccess(new HashMap<>());
            return;
        }

        List<Task<QuerySnapshot>> batchTasks = new ArrayList<>();
        for (int i = 0; i < uniqueUids.size(); i += 10) {
            List<String> chunk = uniqueUids.subList(i, Math.min(i + 10, uniqueUids.size()));
            batchTasks.add(
                    db.collection(FriendshipMapper.COLLECTION_USERS)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
            );
        }

        Tasks.whenAllComplete(batchTasks)
                .addOnCompleteListener(all -> {
                    Map<String, UserSnapshotInfo> result = new HashMap<>();
                    for (Task<QuerySnapshot> task : batchTasks) {
                        if (task.isSuccessful() && task.getResult() != null) {
                            for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                                result.put(doc.getId(), extractUserSnapshotInfo(doc.getId(), doc));
                            }
                        }
                    }
                    callback.onSuccess(result);
                });
    }

    @NonNull
    private UserSnapshotInfo extractUserSnapshotInfo(@NonNull String uid, @Nullable DocumentSnapshot doc) {
        if (doc == null || !doc.exists()) {
            return new UserSnapshotInfo(uid, null, null,
                    PublicProfileModel.PRIVACY_EVERYONE, PublicProfileModel.PRIVACY_EVERYONE);
        }
        String name = doc.getString(FriendshipMapper.FIELD_DISPLAY_NAME);
        String avatar = doc.getString(FriendshipMapper.FIELD_AVATAR_URL);
        String lastSeen = PublicProfileModel.PRIVACY_EVERYONE;
        String avatarVis = PublicProfileModel.PRIVACY_EVERYONE;
        Object rawPrivacy = doc.get(FIELD_PRIVACY);
        if (rawPrivacy instanceof Map) {
            Map<?, ?> privMap = (Map<?, ?>) rawPrivacy;
            lastSeen = PublicProfilePolicy.extractLastSeenPrivacy(privMap);
            avatarVis = PublicProfilePolicy.extractAvatarPrivacy(privMap);
        }
        return new UserSnapshotInfo(
                uid,
                name != null && !name.trim().isEmpty() ? name.trim() : null,
                avatar != null && !avatar.trim().isEmpty() ? avatar.trim() : null,
                lastSeen,
                avatarVis
        );
    }

    /**
     * Lắng nghe realtime trường privacy.lastSeen / privacy.lastSeenVisibility tại /users/{uid}.
     */
    @Nullable
    public ListenerRegistration listenUserLastSeenPrivacy(
            @NonNull String uid,
            @NonNull FriendDataSource.ResultCallback<String> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        if (db == null || uid.trim().isEmpty()) {
            callback.onSuccess(PublicProfileModel.PRIVACY_EVERYONE);
            return null;
        }
        return db.collection(FriendshipMapper.COLLECTION_USERS)
                .document(uid.trim())
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        callback.onError(error);
                        return;
                    }
                    callback.onSuccess(extractLastSeenPrivacyFromDoc(snapshot));
                });
    }

    /**
     * Tải hàng loạt trường privacy.lastSeen / privacy.lastSeenVisibility cho danh sách UID
     * (chia batch 10 phần tử để tuân thủ giới hạn whereIn của Firestore).
     */
    public void fetchUsersLastSeenPrivacy(
            @NonNull Collection<String> uids,
            @NonNull FriendDataSource.ResultCallback<Map<String, String>> callback
    ) {
        FirebaseFirestore db = getFirestoreOrNull();
        List<String> uniqueUids = new ArrayList<>();
        for (String uid : uids) {
            if (uid != null && !uid.trim().isEmpty() && !uniqueUids.contains(uid.trim())) {
                uniqueUids.add(uid.trim());
            }
        }
        if (db == null || uniqueUids.isEmpty()) {
            callback.onSuccess(new HashMap<>());
            return;
        }

        List<Task<QuerySnapshot>> batchTasks = new ArrayList<>();
        for (int i = 0; i < uniqueUids.size(); i += 10) {
            List<String> chunk = uniqueUids.subList(i, Math.min(i + 10, uniqueUids.size()));
            batchTasks.add(
                    db.collection(FriendshipMapper.COLLECTION_USERS)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
            );
        }

        Tasks.whenAllComplete(batchTasks)
                .addOnCompleteListener(all -> {
                    Map<String, String> result = new HashMap<>();
                    for (Task<QuerySnapshot> task : batchTasks) {
                        if (task.isSuccessful() && task.getResult() != null) {
                            for (DocumentSnapshot doc : task.getResult().getDocuments()) {
                                result.put(doc.getId(), extractLastSeenPrivacyFromDoc(doc));
                            }
                        }
                    }
                    callback.onSuccess(result);
                });
    }

    @NonNull
    private String extractLastSeenPrivacyFromDoc(@Nullable DocumentSnapshot doc) {
        if (doc == null || !doc.exists()) {
            return PublicProfileModel.PRIVACY_EVERYONE;
        }
        Object rawPrivacy = doc.get(FIELD_PRIVACY);
        if (rawPrivacy instanceof Map) {
            return PublicProfilePolicy.extractLastSeenPrivacy((Map<?, ?>) rawPrivacy);
        }
        return PublicProfileModel.PRIVACY_EVERYONE;
    }

    @Nullable
    private String readStringFromMap(@NonNull Map<?, ?> map, @NonNull String primaryKey, @NonNull String fallbackKey) {
        Object val = map.get(primaryKey);
        if (val == null) {
            val = map.get(fallbackKey);
        }
        return val instanceof String ? (String) val : null;
    }

    @NonNull
    private String parseRelationStatus(@NonNull String currentUid, @Nullable DocumentSnapshot doc) {
        if (doc == null || !doc.exists()) {
            return PublicProfileModel.RELATION_NONE;
        }
        String remoteStatus = doc.getString(FriendshipMapper.FIELD_STATUS);
        if (FriendshipMapper.REMOTE_STATUS_ACCEPTED.equals(remoteStatus) || "FRIEND".equals(remoteStatus)) {
            return PublicProfileModel.RELATION_ACCEPTED;
        }
        if (FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(remoteStatus)) {
            return PublicProfileModel.RELATION_BLOCKED;
        }
        if (FriendshipMapper.REMOTE_STATUS_PENDING.equals(remoteStatus)) {
            String requesterId = doc.getString(FriendshipMapper.FIELD_REQUESTER_ID);
            return currentUid.equals(requesterId)
                    ? PublicProfileModel.RELATION_PENDING_OUT
                    : PublicProfileModel.RELATION_PENDING_IN;
        }
        return PublicProfileModel.RELATION_NONE;
    }

    @NonNull
    private List<MutualGroupItem> extractMutualGroups(
            @Nullable QuerySnapshot groupsSnap,
            @NonNull String targetUid
    ) {
        List<MutualGroupItem> result = new ArrayList<>();
        if (groupsSnap == null) {
            return result;
        }
        for (QueryDocumentSnapshot doc : groupsSnap) {
            Object rawMembers = doc.get(FIELD_MEMBER_IDS);
            if (!(rawMembers instanceof List)) {
                rawMembers = doc.get(FIELD_PARTICIPANTS);
            }
            if (!(rawMembers instanceof List)) {
                continue;
            }
            List<?> members = (List<?>) rawMembers;
            boolean containsTarget = false;
            for (Object item : members) {
                if (targetUid.equals(item)) {
                    containsTarget = true;
                    break;
                }
            }
            if (!containsTarget) {
                continue;
            }
            String title = doc.getString(FIELD_TITLE);
            if (title == null || title.trim().isEmpty()) {
                title = doc.getId();
            }
            String avatarUrl = doc.getString(FriendshipMapper.FIELD_AVATAR_URL);
            result.add(new MutualGroupItem(doc.getId(), title.trim(), avatarUrl, members.size()));
        }
        return result;
    }
}
