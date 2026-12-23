package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldPath;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.QueryDocumentSnapshot;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * GroupDataSource — Tầng Firestore cho Phân hệ 4 (FR-04.01, FR-04.02):
 * - Tạo nhóm chat (/chats/{chatId}, type = GROUP)
 * - Đồng bộ thông tin nhóm, memberIds, memberRoles, isAnnouncementOnly
 * - Thêm/xóa thành viên, bổ nhiệm/bãi nhiệm MODERATOR, chuyển quyền OWNER, rời/giải tán nhóm
 * - Ghim / bỏ ghim tin nhắn (/chats/{chatId}/pins/{messageId})
 */
public class GroupDataSource {

    public static final String ERR_PIN_LIMIT_REACHED = "ERR_PIN_LIMIT_REACHED";

    public interface GroupDetailSyncListener {
        void onSynced(
                @NonNull ChatEntity chat,
                @NonNull List<ChatMemberEntity> members
        );

        void onError(@NonNull Exception error);
    }

    public interface PinsSyncListener {
        void onSynced(@NonNull List<PinnedMessageEntity> pins);
        void onError(@NonNull Exception error);
    }

    @Nullable
    private FirebaseFirestore getFirestore() {
        try {
            return FirebaseFirestore.getInstance();
        } catch (IllegalStateException ex) {
            return null;
        }
    }

    public void createGroupChat(
            @NonNull String creatorUid,
            @NonNull String creatorName,
            @NonNull String groupTitle,
            @NonNull List<String> otherMemberUids,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        createGroupChat(creatorUid, creatorName, groupTitle, null, otherMemberUids, callback);
    }

    public void createGroupChat(
            @NonNull String creatorUid,
            @NonNull String creatorName,
            @NonNull String groupTitle,
            @Nullable String avatarUrl,
            @NonNull List<String> otherMemberUids,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        String chatId = "grp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        long now = System.currentTimeMillis();

        List<String> memberIds = new ArrayList<>();
        memberIds.add(creatorUid);
        for (String uid : otherMemberUids) {
            if (uid != null && !uid.trim().isEmpty() && !memberIds.contains(uid.trim())) {
                memberIds.add(uid.trim());
            }
        }

        Map<String, String> memberRoles = new HashMap<>();
        memberRoles.put(creatorUid, ChatMemberEntity.ROLE_OWNER);
        for (String uid : memberIds) {
            if (!creatorUid.equals(uid)) {
                memberRoles.put(uid, ChatMemberEntity.ROLE_MEMBER);
            }
        }

        String cleanAvatar = (avatarUrl != null && !avatarUrl.trim().isEmpty()) ? avatarUrl.trim() : null;

        Map<String, Object> doc = new HashMap<>();
        doc.put("chatId", chatId);
        doc.put("type", "GROUP");
        doc.put("title", groupTitle);
        doc.put("avatarUrl", cleanAvatar);
        doc.put("memberIds", memberIds);
        doc.put("memberRoles", memberRoles);
        doc.put("isAnnouncementOnly", false);
        doc.put("isSecureMode", false);
        doc.put("isNoForward", false);
        doc.put("createdBy", creatorUid);
        doc.put("createdAt", now);
        doc.put("updatedAt", now);
        doc.put("lastMessagePreview", creatorName + " đã tạo nhóm");
        doc.put("lastMessageSenderName", creatorName);
        doc.put("lastMessageTimestamp", now);

        db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .set(doc)
                .addOnSuccessListener(unused -> {
                    ChatEntity entity = new ChatEntity(
                            chatId,
                            "GROUP",
                            groupTitle,
                            cleanAvatar,
                            creatorName + " đã tạo nhóm",
                            creatorName,
                            now,
                            0,
                            false,
                            false,
                            false,
                            false,
                            false,
                            false,
                            now
                    );
                    callback.onSuccess(entity);
                })
                .addOnFailureListener(callback::onError);
    }

    @Nullable
    public ListenerRegistration listenGroupDetail(
            @NonNull String chatId,
            @NonNull GroupDetailSyncListener listener
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            listener.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return null;
        }

        return db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (snapshot == null || !snapshot.exists()) {
                        return;
                    }

                    String type = snapshot.getString("type");
                    String resolvedType = type != null ? type : "GROUP";
                    String title = snapshot.getString("title");
                    String avatarUrl = snapshot.getString("avatarUrl");
                    boolean isAnnouncementOnly = Boolean.TRUE.equals(snapshot.getBoolean("isAnnouncementOnly"));
                    boolean isSecureMode = Boolean.TRUE.equals(snapshot.getBoolean("isSecureMode"));
                    boolean isNoForward = Boolean.TRUE.equals(snapshot.getBoolean("isNoForward"));
                    long updatedAt = extractLong(snapshot.get("updatedAt"), System.currentTimeMillis());
                    long lastTs = extractLong(snapshot.get("lastMessageTimestamp"), updatedAt);

                    ChatEntity chatEntity = new ChatEntity(
                            snapshot.getId(),
                            resolvedType,
                            title != null ? title : snapshot.getId(),
                            avatarUrl,
                            snapshot.getString("lastMessagePreview"),
                            snapshot.getString("lastMessageSenderName"),
                            lastTs,
                            0,
                            false,
                            false,
                            false,
                            false,
                            isSecureMode,
                            isAnnouncementOnly,
                            updatedAt
                    );
                    chatEntity.setNoForward(isNoForward);
                    chatEntity.setAdminOnlyTasks(Boolean.TRUE.equals(snapshot.getBoolean("adminOnlyTasks")));

                    List<String> memberIds = new ArrayList<>();
                    Object rawMembers = snapshot.get("memberIds");
                    if (rawMembers instanceof List<?>) {
                        for (Object item : (List<?>) rawMembers) {
                            if (item instanceof String) {
                                memberIds.add((String) item);
                            }
                        }
                    }

                    Map<String, String> rolesMap = new HashMap<>();
                    Object rawRoles = snapshot.get("memberRoles");
                    if (rawRoles instanceof Map<?, ?>) {
                        for (Map.Entry<?, ?> entry : ((Map<?, ?>) rawRoles).entrySet()) {
                            if (entry.getKey() instanceof String && entry.getValue() instanceof String) {
                                rolesMap.put(
                                        (String) entry.getKey(),
                                        GroupRbacPolicy.normalizeRole((String) entry.getValue())
                                );
                            }
                        }
                    }

                    List<ChatMemberEntity> members = new ArrayList<>(memberIds.size());
                    for (String uid : memberIds) {
                        String role = rolesMap.getOrDefault(uid, ChatMemberEntity.ROLE_MEMBER);
                        members.add(new ChatMemberEntity(chatId, uid, uid, null, role, updatedAt));
                    }

                    listener.onSynced(chatEntity, members);
                });
    }

    public void fetchUserDisplayProfiles(
            @NonNull List<String> uids,
            @NonNull FriendDataSource.ResultCallback<Map<String, UserSearchModel>> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null || uids.isEmpty()) {
            callback.onSuccess(new HashMap<>());
            return;
        }

        // Firestore whereIn giới hạn 10 item — chia nhiều batch và gộp kết quả cho nhóm > 10 thành viên
        List<String> cleanUids = new ArrayList<>();
        for (String uid : uids) {
            if (uid != null && !uid.trim().isEmpty() && !cleanUids.contains(uid.trim())) {
                cleanUids.add(uid.trim());
            }
        }
        if (cleanUids.isEmpty()) {
            callback.onSuccess(new HashMap<>());
            return;
        }

        List<Task<QuerySnapshot>> tasks = new ArrayList<>();
        for (int i = 0; i < cleanUids.size(); i += 10) {
            List<String> chunk = cleanUids.subList(i, Math.min(i + 10, cleanUids.size()));
            tasks.add(
                    db.collection(FriendshipMapper.COLLECTION_USERS)
                            .whereIn(FieldPath.documentId(), chunk)
                            .get()
            );
        }

        Tasks.whenAllComplete(tasks)
                .addOnCompleteListener(all -> {
                    Map<String, UserSearchModel> map = new HashMap<>();
                    for (Task<QuerySnapshot> task : tasks) {
                        if (task.isSuccessful() && task.getResult() != null) {
                            for (QueryDocumentSnapshot doc : task.getResult()) {
                                String uid = doc.getId();
                                String name = doc.getString(FriendshipMapper.FIELD_DISPLAY_NAME);
                                String email = doc.getString(FriendshipMapper.FIELD_EMAIL);
                                String avatar = doc.getString(FriendshipMapper.FIELD_AVATAR_URL);
                                String bio = doc.getString(FriendshipMapper.FIELD_BIO);
                                if (name == null || name.trim().isEmpty()) {
                                    name = email != null ? email : uid;
                                }
                                map.put(uid, new UserSearchModel(uid, name, email, avatar, bio));
                            }
                        }
                    }
                    callback.onSuccess(map);
                });
    }

    public interface AuditPageCallback {
        void onLoaded(@NonNull List<AuditLogEntry> entries, @Nullable DocumentSnapshot lastDoc, boolean hasMore);

        void onError(@NonNull Exception error);
    }

    public static final String SUBCOLLECTION_AUDIT_LOGS = "audit_logs";

    /**
     * Thẻ 4: thêm một dòng nhật ký vào cùng batch với thao tác quản trị (cùng thành công / cùng thất bại).
     */
    private static void addAudit(@NonNull WriteBatch batch,
                                 @NonNull DocumentReference chatRef,
                                 @Nullable AuditLogEntry audit) {
        if (audit == null) {
            return;
        }
        Map<String, Object> fields = audit.toFirestoreFields();
        fields.put("timestamp", FieldValue.serverTimestamp());
        batch.set(chatRef.collection(SUBCOLLECTION_AUDIT_LOGS).document(), fields);
    }

    /** Thẻ 7: ghi thêm vào cùng batch (vd. chuyển thẻ việc của người bị xoá sang Cần giao lại). */
    public interface ExtraWrites {
        void write(@NonNull FirebaseFirestore db, @NonNull WriteBatch batch);
    }

    private void commitChatUpdate(@NonNull String chatId,
                                  @NonNull Map<String, Object> updates,
                                  @Nullable List<AuditLogEntry> audits,
                                  @NonNull FriendDataSource.ResultCallback<Void> callback) {
        commitChatUpdate(chatId, updates, audits, null, callback);
    }

    /** Cập nhật /chats/{chatId} và ghi nhật ký trong một batch. */
    private void commitChatUpdate(@NonNull String chatId,
                                  @NonNull Map<String, Object> updates,
                                  @Nullable List<AuditLogEntry> audits,
                                  @Nullable ExtraWrites extra,
                                  @NonNull FriendDataSource.ResultCallback<Void> callback) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        DocumentReference chatRef = db.collection(PublicProfileDataSource.COLLECTION_CHATS).document(chatId);
        WriteBatch batch = db.batch();
        batch.update(chatRef, updates);
        if (audits != null) {
            for (AuditLogEntry audit : audits) {
                addAudit(batch, chatRef, audit);
            }
        }
        if (extra != null) {
            extra.write(db, batch);
        }
        batch.commit()
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(e -> {
                    if (extra != null) {
                        // Phần ghi thêm (thẻ việc) bị từ chối thì vẫn thực hiện thao tác chính
                        android.util.Log.w("GroupDataSource", "extra writes rejected, retrying without them", e);
                        commitChatUpdate(chatId, updates, audits, null, callback);
                    } else {
                        callback.onError(e);
                    }
                });
    }

    @NonNull
    private static List<AuditLogEntry> one(@Nullable AuditLogEntry audit) {
        List<AuditLogEntry> list = new ArrayList<>(1);
        if (audit != null) {
            list.add(audit);
        }
        return list;
    }

    /**
     * Thẻ 4: tải một trang nhật ký, mới nhất ở trên. Rules chỉ cho OWNER / MODERATOR đọc.
     */
    public void loadAuditLogs(@NonNull String chatId,
                              @Nullable DocumentSnapshot startAfter,
                              int pageSize,
                              @NonNull AuditPageCallback callback) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        com.google.firebase.firestore.Query query = db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .collection(SUBCOLLECTION_AUDIT_LOGS)
                .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(pageSize);
        if (startAfter != null) {
            query = query.startAfter(startAfter);
        }
        query.get()
                .addOnSuccessListener(snap -> {
                    List<AuditLogEntry> entries = new ArrayList<>();
                    DocumentSnapshot last = null;
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        last = doc;
                        String actorId = doc.getString("actorId");
                        String action = doc.getString("action");
                        if (actorId == null || action == null) {
                            continue;
                        }
                        com.google.firebase.Timestamp ts = doc.getTimestamp("timestamp");
                        entries.add(new AuditLogEntry(
                                doc.getId(),
                                actorId,
                                doc.getString("actorName"),
                                action,
                                doc.getString("targetId"),
                                doc.getString("targetName"),
                                doc.getString("extra"),
                                ts != null ? ts.toDate().getTime() : 0L
                        ));
                    }
                    callback.onLoaded(entries, last, snap.size() >= pageSize);
                })
                .addOnFailureListener(callback::onError);
    }

    public void updateGroupAvatar(
            @NonNull String chatId,
            @Nullable String avatarUrl,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        updateGroupAvatar(chatId, avatarUrl, null, callback);
    }

    public void updateGroupAvatar(
            @NonNull String chatId,
            @Nullable String avatarUrl,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("avatarUrl", avatarUrl);
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), callback);
    }

    /**
     * FR-04.01: OWNER hoặc MODERATOR xóa/thu hồi tin nhắn vi phạm trong nhóm.
     */
    public void deleteViolatingMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull String recalledPlaceholder,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        Map<String, Object> updates = new HashMap<>();
        updates.put("content", recalledPlaceholder);
        updates.put("isRecalled", true);
        updates.put("recalledAt", FieldValue.serverTimestamp());

        com.google.firebase.firestore.DocumentReference msgRef = db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .collection("messages")
                .document(messageId);
        db.runTransaction(transaction -> {
            DocumentSnapshot snap = transaction.get(msgRef);
            if (!snap.exists()) {
                throw new IllegalStateException("Message not found");
            }
            transaction.update(msgRef, updates);
            if (audit != null) {
                String senderId = snap.getString("senderId");
                String senderName = snap.getString("senderName");
                AuditLogEntry withTarget = AuditLogEntry.draft(audit.getActorId(), audit.getActorName(),
                        audit.getAction(), senderId, senderName, audit.getExtra());
                Map<String, Object> fields = withTarget.toFirestoreFields();
                fields.put("timestamp", FieldValue.serverTimestamp());
                transaction.set(db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                        .document(chatId)
                        .collection(SUBCOLLECTION_AUDIT_LOGS)
                        .document(), fields);
            }
            return null;
        })
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    public void updateGroupTitle(
            @NonNull String chatId,
            @NonNull String newTitle,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("title", newTitle);
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), callback);
    }

    public void setAnnouncementOnly(
            @NonNull String chatId,
            boolean announcementOnly,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        updateChatBooleanFlag(chatId, "isAnnouncementOnly", announcementOnly, audit, callback);
    }

    public void setGroupSecureMode(
            @NonNull String chatId,
            boolean secureMode,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        updateChatBooleanFlag(chatId, "isSecureMode", secureMode, audit, callback);
    }

    public void setGroupNoForward(
            @NonNull String chatId,
            boolean noForward,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        updateChatBooleanFlag(chatId, "isNoForward", noForward, audit, callback);
    }

    /** Thẻ 7: OWNER bật / tắt "Chỉ quản trị viên được giao việc". */
    public void setGroupAdminOnlyTasks(
            @NonNull String chatId,
            boolean enabled,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        updateChatBooleanFlag(chatId, "adminOnlyTasks", enabled, audit, callback);
    }

    private void updateChatBooleanFlag(
            @NonNull String chatId,
            @NonNull String field,
            boolean value,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put(field, value);
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), callback);
    }

    public void addMembers(
            @NonNull String chatId,
            @NonNull List<String> newMemberUids,
            @Nullable List<AuditLogEntry> audits,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("memberIds", FieldValue.arrayUnion(newMemberUids.toArray()));
        for (String uid : newMemberUids) {
            updates.put("memberRoles." + uid, ChatMemberEntity.ROLE_MEMBER);
        }
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, audits, callback);
    }

    public void removeMember(
            @NonNull String chatId,
            @NonNull String targetUid,
            @Nullable AuditLogEntry audit,
            @Nullable ExtraWrites extra,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("memberIds", FieldValue.arrayRemove(targetUid));
        updates.put("memberRoles." + targetUid, FieldValue.delete());
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), extra, callback);
    }

    public void updateMemberRole(
            @NonNull String chatId,
            @NonNull String targetUid,
            @NonNull String newRole,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("memberRoles." + targetUid, GroupRbacPolicy.normalizeRole(newRole));
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), callback);
    }

    public void transferOwnership(
            @NonNull String chatId,
            @NonNull String currentOwnerUid,
            @NonNull String newOwnerUid,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("memberRoles." + currentOwnerUid, ChatMemberEntity.ROLE_MODERATOR);
        updates.put("memberRoles." + newOwnerUid, ChatMemberEntity.ROLE_OWNER);
        updates.put("updatedAt", System.currentTimeMillis());
        commitChatUpdate(chatId, updates, one(audit), callback);
    }

    public void disbandGroup(
            @NonNull String chatId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .delete()
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    @Nullable
    public ListenerRegistration listenPinnedMessages(
            @NonNull String chatId,
            @NonNull PinsSyncListener listener
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            listener.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return null;
        }

        return db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .collection("pins")
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    List<PinnedMessageEntity> pins = new ArrayList<>();
                    if (snapshot != null) {
                        for (DocumentSnapshot doc : snapshot.getDocuments()) {
                            String msgId = doc.getString("messageId");
                            if (msgId == null || msgId.isEmpty()) {
                                msgId = doc.getId();
                            }
                            String preview = doc.getString("contentPreview");
                            String pinnedBy = doc.getString("pinnedBy");
                            long pinnedAt = extractLong(doc.get("pinnedAt"), System.currentTimeMillis());
                            pins.add(new PinnedMessageEntity(
                                    chatId,
                                    msgId,
                                    preview != null ? preview : "",
                                    pinnedBy != null ? pinnedBy : "",
                                    pinnedAt
                            ));
                        }
                    }
                    listener.onSynced(pins);
                });
    }

    public void pinMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull String contentPreview,
            @NonNull String pinnedByUid,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        DocumentReference pinRef = db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .collection("pins")
                .document(messageId);

        db.collection(PublicProfileDataSource.COLLECTION_CHATS)
                .document(chatId)
                .collection("pins")
                .get()
                .addOnSuccessListener(snap -> {
                    boolean alreadyPinned = false;
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        if (messageId.equals(doc.getId())) {
                            alreadyPinned = true;
                            break;
                        }
                    }
                    if (!alreadyPinned && !GroupRbacPolicy.canPinMore(snap.size())) {
                        callback.onError(new IllegalStateException(ERR_PIN_LIMIT_REACHED));
                        return;
                    }
                    long now = System.currentTimeMillis();
                    Map<String, Object> data = new HashMap<>();
                    data.put("messageId", messageId);
                    data.put("contentPreview", GroupRbacPolicy.buildPinPreview(contentPreview));
                    data.put("pinnedBy", pinnedByUid);
                    data.put("pinnedAt", now);
                    WriteBatch batch = db.batch();
                    batch.set(pinRef, data);
                    if (!alreadyPinned) {
                        addAudit(batch, db.collection(PublicProfileDataSource.COLLECTION_CHATS).document(chatId), audit);
                    }
                    batch.commit()
                            .addOnSuccessListener(unused -> callback.onSuccess(null))
                            .addOnFailureListener(callback::onError);
                })
                .addOnFailureListener(callback::onError);
    }

    public void unpinMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @Nullable AuditLogEntry audit,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        FirebaseFirestore db = getFirestore();
        if (db == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        DocumentReference chatRef = db.collection(PublicProfileDataSource.COLLECTION_CHATS).document(chatId);
        WriteBatch batch = db.batch();
        batch.delete(chatRef.collection("pins").document(messageId));
        addAudit(batch, chatRef, audit);
        batch.commit()
                .addOnSuccessListener(unused -> callback.onSuccess(null))
                .addOnFailureListener(callback::onError);
    }

    private long extractLong(@Nullable Object value, long fallback) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return fallback;
    }
}
