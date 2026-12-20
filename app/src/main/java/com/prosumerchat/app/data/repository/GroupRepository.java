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
            try (InputStream is = appContext.getContentResolver().openInputStream(imageUri)) {
                if (is == null) {
                    callback.onError(new IllegalStateException("Cannot open selected image"));
                    return;
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                Bitmap decoded = BitmapFactory.decodeStream(is, null, opts);
                if (decoded == null) {
                    callback.onError(new IllegalStateException("Cannot decode selected image"));
                    return;
                }
                int size = Math.min(decoded.getWidth(), decoded.getHeight());
                int x = (decoded.getWidth() - size) / 2;
                int y = (decoded.getHeight() - size) / 2;
                Bitmap square = Bitmap.createBitmap(decoded, x, y, size, size);
                if (square != decoded) {
                    decoded.recycle();
                }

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
        dataSource.updateGroupTitle(chatId, normalized, callback);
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
                dataSource.updateGroupAvatar(chatId, secureUrl, new FriendDataSource.ResultCallback<Void>() {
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
        dataSource.deleteViolatingMessage(chatId, messageId, recalledPlaceholder, new FriendDataSource.ResultCallback<Void>() {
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
        dataSource.setAnnouncementOnly(chatId, announcementOnly, callback);
    }

    public void setGroupSecureMode(
            @NonNull String chatId,
            boolean secureMode,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setGroupSecureMode(chatId, secureMode, new FriendDataSource.ResultCallback<Void>() {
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

    public void setGroupNoForward(
            @NonNull String chatId,
            boolean noForward,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setGroupNoForward(chatId, noForward, new FriendDataSource.ResultCallback<Void>() {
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
        dataSource.addMembers(chatId, newMemberUids, callback);
    }

    public void removeMember(
            @NonNull String chatId,
            @NonNull String targetUid,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.removeMember(chatId, targetUid, new FriendDataSource.ResultCallback<Void>() {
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
        });
    }

    public void updateMemberRole(
            @NonNull String chatId,
            @NonNull String targetUid,
            @NonNull String newRole,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.updateMemberRole(chatId, targetUid, newRole, new FriendDataSource.ResultCallback<Void>() {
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
        dataSource.transferOwnership(chatId, currentUid, newOwnerUid, callback);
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
            dataSource.removeMember(chatId, currentUid, cleanupCallback);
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
        dataSource.pinMessage(chatId, messageId, contentPreview, uid, callback);
    }

    public void unpinMessage(
            @NonNull String chatId,
            @NonNull String messageId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.unpinMessage(chatId, messageId, callback);
    }
}
