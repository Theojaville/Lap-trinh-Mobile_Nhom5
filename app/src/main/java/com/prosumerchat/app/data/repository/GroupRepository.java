package com.prosumerchat.app.data.repository;

import android.content.Context;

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
import com.prosumerchat.app.data.local.room.PinnedMessageDao;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * GroupRepository — Single Source of Truth (Room + Firestore) cho Phân hệ 4 (FR-04.01, FR-04.02).
 */
public class GroupRepository {

    private static volatile GroupRepository INSTANCE;

    private final Context appContext;
    private final GroupDataSource dataSource;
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

        dataSource.createGroupChat(
                uid,
                getCurrentUserDisplayName(),
                normalizedTitle,
                selectedFriendUids,
                new FriendDataSource.ResultCallback<ChatEntity>() {
                    @Override
                    public void onSuccess(@Nullable ChatEntity chat) {
                        if (chat != null) {
                            ioExecutor.execute(() -> {
                                AppDatabase db = AppDatabase.getInstance(appContext);
                                db.chatDao().insert(chat);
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
            chatDao.insert(chat);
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

    public void setAnnouncementOnly(
            @NonNull String chatId,
            boolean announcementOnly,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        dataSource.setAnnouncementOnly(chatId, announcementOnly, callback);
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
