package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberDao;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageDao;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.util.AppExecutors;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * GroupRepository — Single Source of Truth (Room + Firestore) cho Phân hệ 4 (FR-04.01, FR-04.02).
 */
public class GroupRepository {

    private static volatile GroupRepository INSTANCE;

    private final Context appContext;
    private final GroupDataSource dataSource;
    private final AvatarUploadManager avatarUploadManager;
    private final Executor ioExecutor;

    /** Thẻ 4: tên thành viên theo nhóm (cập nhật mỗi lần đồng bộ nhóm) để ghi nhật ký không cần đọc Room. */
    private final Map<String, Map<String, String>> memberNameCache = new java.util.concurrent.ConcurrentHashMap<>();
    /** Thẻ 4: xem trước tin đang ghim, khoá {@code chatId/messageId}, để ghi nhật ký khi bỏ ghim. */
    private final Map<String, String> pinPreviewCache = new java.util.concurrent.ConcurrentHashMap<>();

    public static GroupRepository getInstance(@NonNull Context context) {
        if (INSTANCE == null) {
            synchronized (GroupRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new GroupRepository(
                            context.getApplicationContext(),
                            new GroupDataSource(),
                            AppExecutors.getInstance().diskIO()
                    );
                }
            }
        }
        return INSTANCE;
    }

    public GroupRepository(
            @NonNull Context appContext,
            @NonNull GroupDataSource dataSource,
            @NonNull Executor ioExecutor
    ) {
        this.appContext = appContext;
        this.dataSource = dataSource;
        this.avatarUploadManager = new AvatarUploadManager(appContext);
        this.ioExecutor = ioExecutor;
    }

    @Nullable
    public String getCurrentUserId() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user != null ? user.getUid() : null;
        } catch (IllegalStateException ex) {
            return null;
        }
    }

    @NonNull
    public String getCurrentUserDisplayName() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null && user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()) {
                return user.getDisplayName().trim();
            }
            if (user != null && user.getEmail() != null) {
                return user.getEmail();
            }
        } catch (IllegalStateException ignored) {
        }
        return "User";
    }

    public LiveData<ChatEntity> observeChat(@NonNull String chatId) {
        return AppDatabase.getInstance(appContext).chatDao().getChatById(chatId);
    }

    public LiveData<List<ChatMemberEntity>> observeMembers(@NonNull String chatId) {
        return AppDatabase.getInstance(appContext).chatMemberDao().observeMembersForChat(chatId);
    }

    public LiveData<String> observeCurrentUserRole(@NonNull String chatId) {
        String uid = getCurrentUserId();
        return AppDatabase.getInstance(appContext).chatMemberDao()
                .observeUserRole(chatId, uid != null ? uid : "");
    }

    public LiveData<List<PinnedMessageEntity>> observePins(@NonNull String chatId) {
        return AppDatabase.getInstance(appContext).pinnedMessageDao().observePinsForChat(chatId);
    }

    public void createGroupChat(
            @NonNull String groupTitle,
            @NonNull List<String> selectedFriendUids,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        createGroupChat(groupTitle, null, selectedFriendUids, callback);
    }

    public void createGroupChat(
            @NonNull String groupTitle,
            @Nullable Uri avatarUri,
            @NonNull List<String> selectedFriendUids,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        String normalizedTitle = GroupRbacPolicy.normalizeGroupTitle(groupTitle);
        if (!GroupRbacPolicy.canCreateGroup(normalizedTitle, selectedFriendUids.size())) {
            callback.onError(new IllegalArgumentException("INVALID_GROUP_INPUT"));
            return;
        }

        if (avatarUri != null) {
            String folderKey = "group_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            uploadGroupAvatarFromUri(avatarUri, folderKey, new FriendDataSource.ResultCallback<String>() {
                @Override
                public void onSuccess(@Nullable String secureUrl) {
                    createGroupChatWithAvatarUrl(uid, normalizedTitle, secureUrl, selectedFriendUids, callback);
                }

                @Override
                public void onError(@NonNull Exception error) {
                    callback.onError(error);
                }
            });
            return;
        }

        createGroupChatWithAvatarUrl(uid, normalizedTitle, null, selectedFriendUids, callback);
    }

    private void createGroupChatWithAvatarUrl(
            @NonNull String uid,
            @NonNull String normalizedTitle,
            @Nullable String avatarUrl,
            @NonNull List<String> selectedFriendUids,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        dataSource.createGroupChat(
                uid,
                getCurrentUserDisplayName(),
                normalizedTitle,
                avatarUrl,
                selectedFriendUids,
                new FriendDataSource.ResultCallback<ChatEntity>() {
                    @Override
                    public void onSuccess(@Nullable ChatEntity chat) {
                        if (chat != null) {
                            ioExecutor.execute(() -> {
                                AppDatabase db = AppDatabase.getInstance(appContext);
                                db.chatDao().upsertPreservingMessages(chat);
                                List<ChatMemberEntity> members = new ArrayList<>();
                                members.add(new ChatMemberEntity(
                                        chat.getChatId(),
                                        uid,
                                        getCurrentUserDisplayName(),
                                        null,
                                        ChatMemberEntity.ROLE_OWNER,
                                        chat.getUpdatedAt()
                                ));
                                for (String memberUid : selectedFriendUids) {
                                    members.add(new ChatMemberEntity(
                                            chat.getChatId(),
                                            memberUid,
                                            memberUid,
                                            null,
                                            ChatMemberEntity.ROLE_MEMBER,
                                            chat.getUpdatedAt()
                                    ));
                                }
                                db.chatMemberDao().insertAll(members);
                            });
                        }
                        callback.onSuccess(chat);
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        callback.onError(error);
                    }
                }
        );
    }

    /**
     * Cắt vuông 1:1, nén WebP và upload ảnh đại diện nhóm lên Cloudinary theo pattern AvatarUploadManager (không chạy I/O trên Main Thread).
     */
    private void uploadGroupAvatarFromUri(
            @NonNull Uri imageUri,
            @NonNull String folderKey,
            @NonNull FriendDataSource.ResultCallback<String> callback
    ) {
        ioExecutor.execute(() -> {
            try {
                Bitmap square = com.prosumerchat.app.media.image.ImageCompressor
                        .decodeAndCropSquareAvatar(appContext, imageUri);

                avatarUploadManager.uploadCroppedAvatar(folderKey, square, new AvatarUploadManager.AvatarUploadCallback() {
                    @Override
                    public void onProgress(int percent) {
                        // Tiến độ hiển thị qua LinearProgressIndicator indeterminate
                    }

                    @Override
                    public void onSuccess(@NonNull String secureUrl, @NonNull String publicId) {
                        callback.onSuccess(secureUrl);
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        callback.onError(new IllegalStateException(errorMessage));
                    }
                });
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }

    @Nullable
    public ListenerRegistration startGroupSync(@NonNull String chatId) {
        return dataSource.listenGroupDetail(chatId, new GroupDataSource.GroupDetailSyncListener() {
            @Override
            public void onSynced(@NonNull ChatEntity chat, @NonNull List<ChatMemberEntity> members) {
                List<String> uids = new ArrayList<>(members.size());
                for (ChatMemberEntity m : members) {
                    uids.add(m.getUserId());
                }
                dataSource.fetchUserDisplayProfiles(uids, new FriendDataSource.ResultCallback<Map<String, UserSearchModel>>() {
                    @Override
                    public void onSuccess(@Nullable Map<String, UserSearchModel> profiles) {
                        if (profiles != null) {
                            for (ChatMemberEntity m : members) {
                                UserSearchModel u = profiles.get(m.getUserId());
                                if (u != null) {
                                    m.setDisplayName(u.getDisplayName());
                                    m.setAvatarUrl(u.getAvatarUrl());
                                }
                            }
                        }
                        persistGroupSync(chat, members);
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        persistGroupSync(chat, members);
                    }
                });
            }

            @Override
            public void onError(@NonNull Exception error) {
                // Giữ nguyên dữ liệu Room cache hiện có
            }
        });
    }

    private void persistGroupSync(@NonNull ChatEntity chat, @NonNull List<ChatMemberEntity> members) {
        ioExecutor.execute(() -> {
            AppDatabase db = AppDatabase.getInstance(appContext);
            ChatDao chatDao = db.chatDao();
            ChatMemberDao memberDao = db.chatMemberDao();

            ChatEntity existing = chatDao.getChatByIdSync(chat.getChatId());
            if (existing != null) {
                chat.setPinned(existing.isPinned());
                chat.setMuted(existing.isMuted());
                chat.setMutedUntil(existing.getMutedUntil());
                chat.setArchived(existing.isArchived());
                chat.setWorkTab(existing.isWorkTab());
                chat.setUnreadCount(existing.getUnreadCount());
                if (existing.getLastMessageTimestamp() > chat.getLastMessageTimestamp()) {
                    chat.setLastMessagePreview(existing.getLastMessagePreview());
                    chat.setLastMessageSenderName(existing.getLastMessageSenderName());
                    chat.setLastMessageTimestamp(existing.getLastMessageTimestamp());
                }
            }
            com.prosumerchat.app.security.SecureModeStore.getInstance(appContext)
                    .syncFlagFromRemote(chat.getChatId(), chat.isSecureMode());

            chatDao.upsertPreservingMessages(chat);
            java.util.Map<String, String> names = new java.util.concurrent.ConcurrentHashMap<>();
            for (ChatMemberEntity m : members) {
                if (m.getUserId() != null && m.getDisplayName() != null && !m.getDisplayName().trim().isEmpty()) {
                    names.put(m.getUserId(), m.getDisplayName().trim());
                }
            }
            memberNameCache.put(chat.getChatId(), names);
            memberDao.deleteAllForChat(chat.getChatId());
            if (!members.isEmpty()) {
                memberDao.insertAll(members);
            }
        });
    }

    @Nullable
    public ListenerRegistration startPinsSync(@NonNull String chatId) {
        return dataSource.listenPinnedMessages(chatId, new GroupDataSource.PinsSyncListener() {
            @Override
            public void onSynced(@NonNull List<PinnedMessageEntity> pins) {
                for (PinnedMessageEntity pin : pins) {
                    pinPreviewCache.put(chatId + "/" + pin.getMessageId(), pin.getContentPreview());
                }
                ioExecutor.execute(() -> {
                    PinnedMessageDao dao = AppDatabase.getInstance(appContext).pinnedMessageDao();
                    dao.deleteAllForChat(chatId);
                    if (!pins.isEmpty()) {
                        dao.insertAll(pins);
                    }
                });
            }

            @Override
            public void onError(@NonNull Exception error) {
                // Giữ cache cục bộ
            }
        });
    }

    public void updateGroupTitle(
            @NonNull String chatId,
            @NonNull String newTitle,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String normalized = GroupRbacPolicy.normalizeGroupTitle(newTitle);
        if (!GroupRbacPolicy.isValidGroupTitle(normalized)) {
            callback.onError(new IllegalArgumentException("INVALID_GROUP_TITLE"));
            return;
        }
        dataSource.updateGroupTitle(chatId, normalized,
                audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.TITLE_CHANGED, null, normalized), callback);
    }

    /**
     * OWNER cập nhật ảnh đại diện nhóm (upload Cloudinary -> ghi Firestore -> cập nhật Room).
     */
    public void updateGroupAvatar(
            @NonNull String chatId,
            @NonNull Uri imageUri,
            @NonNull FriendDataSource.ResultCallback<String> callback
    ) {
        uploadGroupAvatarFromUri(imageUri, "group_" + chatId, new FriendDataSource.ResultCallback<String>() {
            @Override
            public void onSuccess(@Nullable String secureUrl) {
                if (secureUrl == null || secureUrl.trim().isEmpty()) {
                    callback.onError(new IllegalStateException("Empty Cloudinary URL"));
                    return;
                }
                dataSource.updateGroupAvatar(chatId, secureUrl,
                        audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.AVATAR_CHANGED, null, null), new FriendDataSource.ResultCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void data) {
                        ioExecutor.execute(() -> {
                            AppDatabase db = AppDatabase.getInstance(appContext);
                            ChatEntity existing = db.chatDao().getChatByIdSync(chatId);
                            if (existing != null) {
                                existing.setAvatarUrl(secureUrl);
                                existing.setUpdatedAt(System.currentTimeMillis());
                                db.chatDao().update(existing);
                            }
                        });
                        callback.onSuccess(secureUrl);
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        callback.onError(error);
                    }
                });
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    /**
     * FR-04.01: OWNER hoặc MODERATOR xóa/thu hồi tin nhắn vi phạm trong nhóm.
     */
    public void deleteViolatingMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull String recalledPlaceholder,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.deleteViolatingMessage(chatId, messageId, recalledPlaceholder,
                audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.MESSAGE_DELETED, null, null), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() -> {
                    AppDatabase db = AppDatabase.getInstance(appContext);
                    MessageEntity existing = db.messageDao().getMessageByIdSync(messageId);
                    if (existing != null) {
                        existing.setContent(recalledPlaceholder);
                        db.messageDao().update(existing);
                    }
                    db.pinnedMessageDao().deletePin(chatId, messageId);
                });
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void setAnnouncementOnly(
            @NonNull String chatId,
            boolean announcementOnly,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setAnnouncementOnly(chatId, announcementOnly, audit(chatId,
                com.prosumerchat.app.data.remote.firebase.AuditLogAction.toggleAction(com.prosumerchat.app.data.remote.firebase.AuditLogAction.ANNOUNCEMENT_ON, com.prosumerchat.app.data.remote.firebase.AuditLogAction.ANNOUNCEMENT_OFF, announcementOnly),
                null, null), callback);
    }

    public void setGroupSecureMode(
            @NonNull String chatId,
            boolean secureMode,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setGroupSecureMode(chatId, secureMode, audit(chatId,
                com.prosumerchat.app.data.remote.firebase.AuditLogAction.toggleAction(com.prosumerchat.app.data.remote.firebase.AuditLogAction.SECURE_ON, com.prosumerchat.app.data.remote.firebase.AuditLogAction.SECURE_OFF, secureMode),
                null, null), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                com.prosumerchat.app.security.SecureModeStore.getInstance(appContext)
                        .syncFlagFromRemote(chatId, secureMode);
                ioExecutor.execute(() -> AppDatabase.getInstance(appContext)
                        .chatDao()
                        .updateSecureMode(chatId, secureMode, System.currentTimeMillis()));
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    /** Thẻ 7: OWNER bật / tắt "Chỉ quản trị viên được giao việc". */
    public void setGroupAdminOnlyTasks(
            @NonNull String chatId,
            boolean enabled,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setGroupAdminOnlyTasks(chatId, enabled, audit(chatId,
                com.prosumerchat.app.data.remote.firebase.AuditLogAction.toggleAction(
                        com.prosumerchat.app.data.remote.firebase.AuditLogAction.ADMIN_ONLY_TASKS_ON,
                        com.prosumerchat.app.data.remote.firebase.AuditLogAction.ADMIN_ONLY_TASKS_OFF, enabled),
                null, null), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() -> AppDatabase.getInstance(appContext)
                        .chatDao()
                        .updateAdminOnlyTasks(chatId, enabled, System.currentTimeMillis()));
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void setGroupNoForward(
            @NonNull String chatId,
            boolean noForward,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setGroupNoForward(chatId, noForward, audit(chatId,
                com.prosumerchat.app.data.remote.firebase.AuditLogAction.toggleAction(com.prosumerchat.app.data.remote.firebase.AuditLogAction.NO_FORWARD_ON, com.prosumerchat.app.data.remote.firebase.AuditLogAction.NO_FORWARD_OFF, noForward),
                null, null), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() -> AppDatabase.getInstance(appContext)
                        .chatDao()
                        .updateNoForward(chatId, noForward, System.currentTimeMillis()));
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void addMembers(
            @NonNull String chatId,
            @NonNull List<String> newMemberUids,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        java.util.List<com.prosumerchat.app.data.remote.firebase.AuditLogEntry> audits = new ArrayList<>();
        for (String uid : newMemberUids) {
            com.prosumerchat.app.data.remote.firebase.AuditLogEntry entry = audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.MEMBER_ADDED, uid, null);
            if (entry != null) {
                audits.add(entry);
            }
        }
        dataSource.addMembers(chatId, newMemberUids, audits, callback);
    }

    public void removeMember(
            @NonNull String chatId,
            @NonNull String targetUid,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        com.prosumerchat.app.data.remote.firebase.AuditLogEntry removedAudit = audit(chatId,
                com.prosumerchat.app.data.remote.firebase.AuditLogAction.MEMBER_REMOVED, targetUid, null);
        // Thẻ 7: thẻ việc đang mở của người bị xoá chuyển "Cần giao lại" trong cùng batch
        TaskRepository.getInstance(appContext).prepareReassignOnRemoval(chatId, targetUid, extra ->
                dataSource.removeMember(chatId, targetUid, removedAudit, extra, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() ->
                        AppDatabase.getInstance(appContext).chatMemberDao().deleteMember(chatId, targetUid)
                );
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        }));
    }

    public void updateMemberRole(
            @NonNull String chatId,
            @NonNull String targetUid,
            @NonNull String newRole,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.updateMemberRole(chatId, targetUid, newRole, audit(chatId,
                ChatMemberEntity.ROLE_MODERATOR.equals(GroupRbacPolicy.normalizeRole(newRole))
                        ? com.prosumerchat.app.data.remote.firebase.AuditLogAction.MODERATOR_ASSIGNED : com.prosumerchat.app.data.remote.firebase.AuditLogAction.MODERATOR_REVOKED,
                targetUid, null), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() ->
                        AppDatabase.getInstance(appContext).chatMemberDao().updateMemberRole(chatId, targetUid, newRole)
                );
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void transferOwnership(
            @NonNull String chatId,
            @NonNull String newOwnerUid,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        dataSource.transferOwnership(chatId, currentUid, newOwnerUid,
                audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.OWNER_TRANSFERRED, newOwnerUid, null), callback);
    }

    public void leaveOrDisbandGroup(
            @NonNull String chatId,
            boolean disband,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        FriendDataSource.ResultCallback<Void> cleanupCallback = new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                ioExecutor.execute(() -> {
                    AppDatabase db = AppDatabase.getInstance(appContext);
                    db.chatMemberDao().deleteAllForChat(chatId);
                    db.pinnedMessageDao().deleteAllForChat(chatId);
                    db.taskDao().deleteForChat(chatId);
                    ChatEntity existing = db.chatDao().getChatByIdSync(chatId);
                    if (existing != null) {
                        db.chatDao().delete(existing);
                    }
                });
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        };

        if (disband) {
            dataSource.disbandGroup(chatId, cleanupCallback);
        } else {
            // Thẻ 7: thẻ việc đang mở của mình chuyển "Cần giao lại" trong cùng batch rời nhóm
            com.prosumerchat.app.data.remote.firebase.AuditLogEntry leftAudit = audit(chatId,
                    com.prosumerchat.app.data.remote.firebase.AuditLogAction.MEMBER_LEFT, currentUid, null);
            TaskRepository.getInstance(appContext).prepareReassignOnRemoval(chatId, currentUid, extra ->
                    dataSource.removeMember(chatId, currentUid, leftAudit, extra, cleanupCallback));
        }
    }

    public void pinMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull String contentPreview,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String uid = getCurrentUserId();
        if (uid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        dataSource.pinMessage(chatId, messageId, contentPreview, uid, audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.MESSAGE_PINNED, null,
                GroupRbacPolicy.buildPinPreview(contentPreview)), callback);
    }

    public void unpinMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.unpinMessage(chatId, messageId, audit(chatId, com.prosumerchat.app.data.remote.firebase.AuditLogAction.MESSAGE_UNPINNED, null,
                pinPreviewCache.get(chatId + "/" + messageId)), callback);
    }

    /**
     * Thẻ 4: dựng một dòng nhật ký cho thao tác của người đang đăng nhập. Tên lấy từ bộ nhớ đệm
     * (không chạy Room trên Main Thread); thiếu tên thì màn nhật ký tự tìm tên hiện tại khi hiển thị.
     */
    @Nullable
    private com.prosumerchat.app.data.remote.firebase.AuditLogEntry audit(
            @NonNull String chatId,
            @NonNull String action,
            @Nullable String targetUid,
            @Nullable String extra) {
        String actorId = getCurrentUserId();
        if (actorId == null) {
            return null;
        }
        Map<String, String> names = memberNameCache.get(chatId);
        String actorName = names != null ? names.get(actorId) : null;
        if (actorName == null || actorName.trim().isEmpty()) {
            actorName = getCurrentUserDisplayName();
        }
        String targetName = targetUid != null && names != null ? names.get(targetUid) : null;
        return com.prosumerchat.app.data.remote.firebase.AuditLogEntry.draft(
                actorId, actorName, action, targetUid, targetName, extra);
    }

    /** Thẻ 4: tải một trang Nhật ký quản trị (chỉ OWNER / MODERATOR được đọc theo rules). */
    public void loadAuditLogs(@NonNull String chatId,
                              @Nullable com.google.firebase.firestore.DocumentSnapshot startAfter,
                              int pageSize,
                              @NonNull GroupDataSource.AuditPageCallback callback) {
        dataSource.loadAuditLogs(chatId, startAfter, pageSize, callback);
    }

    /** Tên hiện tại của thành viên nhóm (đọc Room, gọi từ luồng nền). */
    @NonNull
    public Map<String, String> getMemberNamesSync(@NonNull String chatId) {
        Map<String, String> names = new java.util.HashMap<>();
        for (ChatMemberEntity m : AppDatabase.getInstance(appContext).chatMemberDao().getMembersForChatSync(chatId)) {
            if (m.getUserId() != null && m.getDisplayName() != null && !m.getDisplayName().trim().isEmpty()) {
                names.put(m.getUserId(), m.getDisplayName().trim());
            }
        }
        return names;
    }
}
