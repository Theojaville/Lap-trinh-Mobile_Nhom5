package com.prosumerchat.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.FriendDao;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * FriendRepository — Single Source of Truth quản lý danh bạ bạn bè, lời mời kết bạn
 * và tìm kiếm người dùng theo mô hình Offline-First.
 *
 * Được gắn Room {@link FriendDao} từ {@link com.prosumerchat.app.ChatApplication} qua
 * {@link #attachDao(FriendDao)} ngay sau khi SQLCipher {@link com.prosumerchat.app.data.local.room.AppDatabase}
 * pre-warm xong trên {@link AppExecutors#diskIO()}. Tự động chuyển mượt các LiveData đang quan sát
 * từ bộ đệm RAM tạm thời sang Room DAO mà không xảy ra race condition khi khởi động lạnh.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendRepository {

    private interface DaoSourceFactory<T> {
        LiveData<T> create(@NonNull FriendDao dao);
    }

    private static volatile FriendRepository INSTANCE;

    private final FriendDataSource dataSource;
    private final Executor ioExecutor;

    @Nullable
    private volatile FriendDao friendDao;
    private final MutableLiveData<FriendDao> daoLiveData = new MutableLiveData<>(null);

    // Bộ đệm RAM dự phòng tạm thời trong khoảng pre-warm AppDatabase trên background thread
    private final Object cacheLock = new Object();
    private final Map<String, FriendEntity> memoryStore = new LinkedHashMap<>();
    private final MutableLiveData<List<FriendEntity>> memoryCacheLiveData =
            new MutableLiveData<>(Collections.emptyList());

    private final MutableLiveData<Boolean> syncingLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<String> syncErrorLiveData = new MutableLiveData<>(null);

    @Nullable
    private ListenerRegistration activeListener;
    @Nullable
    private String syncingUserId;
    private boolean authStateListenerAttached = false;

    public static FriendRepository getInstance() {
        if (INSTANCE == null) {
            synchronized (FriendRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new FriendRepository(
                            new FriendDataSource(),
                            null,
                            AppExecutors.getInstance().diskIO()
                    );
                }
            }
        }
        return INSTANCE;
    }

    public FriendRepository(@NonNull FriendDataSource dataSource, @Nullable FriendDao friendDao) {
        this(dataSource, friendDao, AppExecutors.getInstance().diskIO());
    }

    public FriendRepository(
            @NonNull FriendDataSource dataSource,
            @Nullable FriendDao friendDao,
            @NonNull Executor ioExecutor
    ) {
        this.dataSource = dataSource;
        this.friendDao = friendDao;
        this.ioExecutor = ioExecutor;
        if (friendDao != null) {
            this.daoLiveData.postValue(friendDao);
        }
    }

    /**
     * Gắn Room FriendDao sau khi AppDatabase (SQLCipher) khởi tạo xong trong ChatApplication.
     * Tự động đồng bộ ngược mọi bản ghi đã nhận trước đó vào Room và chuyển LiveData sang Room.
     */
    public void attachDao(@NonNull FriendDao dao) {
        this.friendDao = dao;

        List<FriendEntity> pendingMemorySnapshot;
        synchronized (cacheLock) {
            pendingMemorySnapshot = new ArrayList<>(memoryStore.values());
        }
        if (!pendingMemorySnapshot.isEmpty()) {
            ioExecutor.execute(() -> dao.insertAll(pendingMemorySnapshot));
        }

        daoLiveData.postValue(dao);
    }

    /**
     * Lấy UID của người dùng hiện tại từ FirebaseAuth một cách an toàn (không crash nếu chưa setup Firebase).
     */
    @Nullable
    public String getCurrentUserId() {
        FirebaseUser user = getCurrentFirebaseUser();
        return user != null ? user.getUid() : null;
    }

    @Nullable
    public FirebaseUser getCurrentFirebaseUser() {
        try {
            return FirebaseAuth.getInstance().getCurrentUser();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    /**
     * Kiểm tra tài khoản hiện tại đã xác minh Email hay chưa (SRS FR-01.01 / FR-02.01).
     */
    public boolean isCurrentUserEmailVerified() {
        FirebaseUser user = getCurrentFirebaseUser();
        return user != null && user.isEmailVerified();
    }

    /**
     * Làm mới trạng thái xác minh Email từ FirebaseAuth (hữu ích khi user vừa xác minh xong quay lại app).
     */
    public void refreshEmailVerificationStatus(@NonNull FriendDataSource.ResultCallback<Boolean> callback) {
        FirebaseUser user = getCurrentFirebaseUser();
        if (user == null) {
            callback.onSuccess(false);
            return;
        }
        if (user.isEmailVerified()) {
            callback.onSuccess(true);
            return;
        }
        user.reload()
                .addOnSuccessListener(unused -> {
                    FirebaseUser refreshed = getCurrentFirebaseUser();
                    callback.onSuccess(refreshed != null && refreshed.isEmailVerified());
                })
                .addOnFailureListener(error -> {
                    FirebaseUser current = getCurrentFirebaseUser();
                    callback.onSuccess(current != null && current.isEmailVerified());
                });
    }

    public LiveData<Boolean> getSyncingState() {
        return syncingLiveData;
    }

    public LiveData<String> getSyncError() {
        return syncErrorLiveData;
    }

    // ── Đồng bộ Realtime /friendships -> Local (Room / Memory Cache) ────

    public synchronized void startRealtimeSync(@Nullable String currentUserId) {
        if (currentUserId == null || currentUserId.isEmpty()) {
            return;
        }
        ensureAuthStateListenerAttached();
        if (activeListener != null && currentUserId.equals(syncingUserId)) {
            return;
        }
        stopRealtimeSync();

        syncingUserId = currentUserId;
        syncingLiveData.postValue(true);
        syncErrorLiveData.postValue(null);

        activeListener = dataSource.listenFriendships(currentUserId, new FriendDataSource.FriendshipSyncListener() {
            @Override
            public void onSynced(
                    @NonNull List<FriendEntity> upserts,
                    @NonNull List<String> removedFriendshipIds,
                    @NonNull List<FriendEntity> fullSnapshot
            ) {
                replaceMemoryCacheForUser(currentUserId, fullSnapshot);

                FriendDao dao = friendDao;
                if (dao != null) {
                    ioExecutor.execute(() -> {
                        for (FriendEntity item : upserts) {
                            FriendEntity existing = dao.getFriendshipWithUserSync(currentUserId, item.getFriendUserId());
                            if (existing != null) {
                                // Không ghi đè avatar/tên mới bằng bản sao cũ từ /friendships
                                item.setFriendAvatarUrl(existing.getFriendAvatarUrl());
                                if (existing.getFriendDisplayName() != null && !existing.getFriendDisplayName().trim().isEmpty()) {
                                    item.setFriendDisplayName(existing.getFriendDisplayName());
                                }
                            }
                        }
                        if (!upserts.isEmpty()) {
                            dao.insertAll(upserts);
                        }
                        for (String removedId : removedFriendshipIds) {
                            dao.deleteByFriendshipId(removedId);
                        }
                    });
                }

                syncingLiveData.postValue(false);
                syncErrorLiveData.postValue(null);

                PublicProfileRepository profileRepo = PublicProfileRepository.getInstanceIfInitialized();
                if (profileRepo != null && !fullSnapshot.isEmpty()) {
                    List<String> peerUids = new ArrayList<>(fullSnapshot.size());
                    for (FriendEntity item : fullSnapshot) {
                        if (item.getFriendUserId() != null && !item.getFriendUserId().isEmpty()) {
                            peerUids.add(item.getFriendUserId());
                        }
                    }
                    profileRepo.refreshUsersLastSeenPrivacy(peerUids);
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                syncingLiveData.postValue(false);
                syncErrorLiveData.postValue(error.getMessage());
            }
        });
    }

    /**
     * Lắng nghe sự kiện đăng xuất / đổi tài khoản từ FirebaseAuth để tự động dừng
     * SnapshotListener /friendships và dọn bộ đệm RAM cũ (không gây conflict với AuthRepository của Dev A).
     */
    private synchronized void ensureAuthStateListenerAttached() {
        if (authStateListenerAttached) {
            return;
        }
        try {
            FirebaseAuth.getInstance().addAuthStateListener(auth -> {
                FirebaseUser user = auth.getCurrentUser();
                String activeUid = syncingUserId;
                if (activeUid != null && (user == null || !activeUid.equals(user.getUid()))) {
                    stopRealtimeSync();
                    synchronized (cacheLock) {
                        memoryStore.entrySet().removeIf(
                                entry -> activeUid.equals(entry.getValue().getCurrentUserId()));
                        publishMemoryCacheLocked();
                    }
                }
            });
            authStateListenerAttached = true;
        } catch (IllegalStateException ignored) {
            // FirebaseApp chưa khởi tạo
        }
    }

    public synchronized void stopRealtimeSync() {
        if (activeListener != null) {
            activeListener.remove();
            activeListener = null;
        }
        syncingUserId = null;
        syncingLiveData.postValue(false);
    }

    /**
     * Xóa bộ đệm cục bộ của người dùng khi đăng xuất.
     */
    public void clearLocalCacheForUser(@NonNull String currentUserId) {
        stopRealtimeSync();
        synchronized (cacheLock) {
            memoryStore.entrySet().removeIf(entry -> currentUserId.equals(entry.getValue().getCurrentUserId()));
            publishMemoryCacheLocked();
        }
        FriendDao dao = friendDao;
        if (dao != null) {
            ioExecutor.execute(() -> dao.clearAllForUser(currentUserId));
        }
    }

    // ── Đọc dữ liệu Reactive LiveData (Offline-First, tự chuyển sang Room ngay khi attachDao) ──

    public LiveData<List<FriendEntity>> getAcceptedFriends(@NonNull String currentUserId) {
        return observeDaoOrFallback(
                filterMemoryCache(currentUserId, FriendEntity.STATUS_ACCEPTED, true),
                dao -> dao.getAcceptedFriends(currentUserId)
        );
    }

    public LiveData<List<FriendEntity>> getIncomingRequests(@NonNull String currentUserId) {
        return observeDaoOrFallback(
                filterMemoryCache(currentUserId, FriendEntity.STATUS_PENDING_RECEIVED, false),
                dao -> dao.getIncomingRequests(currentUserId)
        );
    }

    public LiveData<List<FriendEntity>> getOutgoingRequests(@NonNull String currentUserId) {
        return observeDaoOrFallback(
                filterMemoryCache(currentUserId, FriendEntity.STATUS_PENDING_SENT, false),
                dao -> dao.getOutgoingRequests(currentUserId)
        );
    }

    public LiveData<List<FriendEntity>> getBlockedUsers(@NonNull String currentUserId) {
        return observeDaoOrFallback(
                filterMemoryCache(currentUserId, FriendEntity.STATUS_BLOCKED, false),
                dao -> dao.getBlockedUsers(currentUserId)
        );
    }

    public LiveData<Integer> getIncomingRequestCount(@NonNull String currentUserId) {
        MediatorLiveData<Integer> fallbackCount = new MediatorLiveData<>();
        fallbackCount.setValue(0);
        fallbackCount.addSource(memoryCacheLiveData, all -> {
            int count = 0;
            if (all != null) {
                for (FriendEntity item : all) {
                    if (currentUserId.equals(item.getCurrentUserId()) && item.isPendingReceived()) {
                        count++;
                    }
                }
            }
            fallbackCount.setValue(count);
        });
        return observeDaoOrFallback(fallbackCount, dao -> dao.getIncomingRequestCount(currentUserId));
    }

    public LiveData<List<FriendEntity>> getAllRelationships(@NonNull String currentUserId) {
        MediatorLiveData<List<FriendEntity>> fallbackAll = new MediatorLiveData<>();
        fallbackAll.setValue(Collections.emptyList());
        fallbackAll.addSource(memoryCacheLiveData, all -> {
            List<FriendEntity> filtered = new ArrayList<>();
            if (all != null) {
                for (FriendEntity item : all) {
                    if (currentUserId.equals(item.getCurrentUserId())) {
                        filtered.add(item);
                    }
                }
            }
            fallbackAll.setValue(filtered);
        });
        return observeDaoOrFallback(fallbackAll, dao -> dao.getAllRelationships(currentUserId));
    }

    public LiveData<List<FriendEntity>> searchAcceptedFriendsOffline(
            @NonNull String currentUserId,
            @NonNull String keyword
    ) {
        String normalized = keyword.trim().toLowerCase(Locale.ROOT);
        MediatorLiveData<List<FriendEntity>> fallbackSearch = new MediatorLiveData<>();
        fallbackSearch.addSource(memoryCacheLiveData, all -> {
            List<FriendEntity> matches = new ArrayList<>();
            if (all != null) {
                for (FriendEntity item : all) {
                    if (!currentUserId.equals(item.getCurrentUserId()) || !item.isAccepted()) {
                        continue;
                    }
                    if (matchesOfflineQuery(item, normalized)) {
                        matches.add(item);
                    }
                }
            }
            matches.sort(Comparator.comparing(
                    FriendEntity::getFriendDisplayName, String.CASE_INSENSITIVE_ORDER));
            fallbackSearch.setValue(matches);
        });
        String escapedKeyword = com.prosumerchat.app.util.SqlSanitizer.sanitizeLikeQuery(keyword);
        return observeDaoOrFallback(fallbackSearch, dao -> dao.searchAcceptedFriends(currentUserId, escapedKeyword));
    }

    /**
     * Nếu Room FriendDao đã sẵn sàng -> trả trực tiếp LiveData từ Room.
     * Nếu AppDatabase đang pre-warm trên diskIO -> quan sát tạm fallback RAM cache và
     * tự động chuyển sang Room LiveData ngay khi {@link #attachDao(FriendDao)} hoàn tất.
     */
    private <T> LiveData<T> observeDaoOrFallback(
            @NonNull LiveData<T> fallbackSource,
            @NonNull DaoSourceFactory<T> daoFactory
    ) {
        FriendDao currentDao = friendDao;
        if (currentDao != null) {
            return daoFactory.create(currentDao);
        }

        MediatorLiveData<T> switched = new MediatorLiveData<>();
        final LiveData<T>[] activeSource = new LiveData[]{fallbackSource};
        switched.addSource(fallbackSource, switched::setValue);

        switched.addSource(daoLiveData, attachedDao -> {
            if (attachedDao == null) {
                return;
            }
            if (activeSource[0] != null) {
                switched.removeSource(activeSource[0]);
            }
            LiveData<T> roomSource = daoFactory.create(attachedDao);
            activeSource[0] = roomSource;
            switched.addSource(roomSource, switched::setValue);
            switched.removeSource(daoLiveData);
        });
        return switched;
    }

    // ── Tìm kiếm người dùng theo tiền tố trên Firestore (/users) ────────

    public void searchUsersByPrefix(
            @Nullable String rawQuery,
            @Nullable String excludeUid,
            @NonNull FriendDataSource.ResultCallback<List<UserSearchModel>> callback
    ) {
        FirebaseUser authUser = getCurrentFirebaseUser();
        if (authUser != null && !authUser.isEmailVerified()) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_EMAIL_NOT_VERIFIED));
            return;
        }
        dataSource.searchUsersByPrefix(rawQuery, excludeUid, new FriendDataSource.ResultCallback<List<UserSearchModel>>() {
            @Override
            public void onSuccess(@Nullable List<UserSearchModel> data) {
                if (data == null || data.isEmpty()) {
                    callback.onSuccess(Collections.emptyList());
                    return;
                }
                String myUid = getCurrentUserId();
                List<UserSearchModel> filtered = new ArrayList<>(data.size());
                for (UserSearchModel item : data) {
                    boolean isFriend = false;
                    if (myUid != null) {
                        synchronized (cacheLock) {
                            FriendEntity rel = memoryStore.get(FriendEntity.buildFriendshipId(myUid, item.getUid()));
                            isFriend = rel != null && rel.isAccepted();
                        }
                    }
                    String visibleAvatar = com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy
                            .resolveVisibleAvatarUrl(
                                    item.getAvatarUrl(), item.getAvatarVisibility(), isFriend);
                    filtered.add(new UserSearchModel(
                            item.getUid(),
                            item.getUsername(),
                            item.getDisplayName(),
                            item.getEmail(),
                            visibleAvatar,
                            item.getBio(),
                            item.getFriendshipStatus(),
                            item.getAvatarVisibility()
                    ));
                }
                callback.onSuccess(filtered);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    // ── Các thao tác ghi quan hệ (/friendships + Local Cache) ───────────

    public void sendFriendRequest(
            @NonNull UserSearchModel targetUser,
            @NonNull FriendDataSource.ResultCallback<FriendEntity> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }

        FirebaseUser authUser = getCurrentFirebaseUser();
        if (authUser != null && !authUser.isEmailVerified()) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_EMAIL_NOT_VERIFIED));
            return;
        }
        dataSource.fetchUserProfile(currentUid, authUser, new FriendDataSource.ResultCallback<UserSearchModel>() {
            @Override
            public void onSuccess(@Nullable UserSearchModel currentProfile) {
                if (currentProfile == null) {
                    callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
                    return;
                }
                dataSource.sendFriendRequest(currentProfile, targetUser, new FriendDataSource.ResultCallback<FriendEntity>() {
                    @Override
                    public void onSuccess(@Nullable FriendEntity entity) {
                        if (entity != null) {
                            upsertLocalEntity(entity);
                        }
                        callback.onSuccess(entity);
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

    public void acceptFriendRequest(
            @NonNull String requesterUserId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }

        dataSource.acceptFriendRequest(currentUid, requesterUserId, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                String friendshipId = FriendEntity.buildFriendshipId(currentUid, requesterUserId);
                updateLocalStatus(friendshipId, FriendEntity.STATUS_ACCEPTED, System.currentTimeMillis());
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void declineOrCancelRequest(
            @NonNull String otherUserId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }

        dataSource.deleteFriendship(currentUid, otherUserId, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                deleteLocalFriendship(FriendEntity.buildFriendshipId(currentUid, otherUserId));
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void unfriend(
            @NonNull String friendUserId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        declineOrCancelRequest(friendUserId, callback);
    }

    public void blockUser(
            @NonNull FriendEntity friend,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }

        UserSearchModel targetModel = new UserSearchModel(
                friend.getFriendUserId(),
                friend.getFriendDisplayName(),
                friend.getFriendEmail(),
                friend.getFriendAvatarUrl(),
                friend.getFriendBio()
        );

        dataSource.fetchUserProfile(currentUid, getCurrentFirebaseUser(), new FriendDataSource.ResultCallback<UserSearchModel>() {
            @Override
            public void onSuccess(@Nullable UserSearchModel currentProfile) {
                if (currentProfile == null) {
                    callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
                    return;
                }
                dataSource.blockUser(currentProfile, targetModel, new FriendDataSource.ResultCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void data) {
                        updateLocalStatus(
                                FriendEntity.buildFriendshipId(currentUid, friend.getFriendUserId()),
                                FriendEntity.STATUS_BLOCKED,
                                System.currentTimeMillis()
                        );
                        callback.onSuccess(null);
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

    public void unblockUser(
            @NonNull String blockedUserId,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }

        dataSource.unblockUser(currentUid, blockedUserId, new FriendDataSource.ResultCallback<Boolean>() {
            @Override
            public void onSuccess(@Nullable Boolean restoredAsFriend) {
                String friendshipId = FriendEntity.buildFriendshipId(currentUid, blockedUserId);
                if (Boolean.TRUE.equals(restoredAsFriend)) {
                    updateLocalStatus(friendshipId, FriendEntity.STATUS_ACCEPTED, System.currentTimeMillis());
                } else {
                    deleteLocalFriendship(friendshipId);
                }
                callback.onSuccess(null);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    // ── Local Cache Helpers ─────────────────────────────────────────────

    private void upsertLocalEntity(@NonNull FriendEntity entity) {
        synchronized (cacheLock) {
            memoryStore.put(entity.getFriendshipId(), entity);
            publishMemoryCacheLocked();
        }
        FriendDao dao = friendDao;
        if (dao != null) {
            ioExecutor.execute(() -> dao.insertOrUpdate(entity));
        }
    }

    private void updateLocalStatus(@NonNull String friendshipId, @NonNull String newStatus, long updatedAt) {
        synchronized (cacheLock) {
            FriendEntity existing = memoryStore.get(friendshipId);
            if (existing != null) {
                FriendEntity updated = new FriendEntity(
                        existing.getFriendshipId(),
                        existing.getCurrentUserId(),
                        existing.getFriendUserId(),
                        existing.getFriendDisplayName(),
                        existing.getFriendEmail(),
                        existing.getFriendAvatarUrl(),
                        existing.getFriendBio(),
                        newStatus,
                        existing.getCreatedAt(),
                        updatedAt
                );
                memoryStore.put(friendshipId, updated);
                publishMemoryCacheLocked();
            }
        }
        FriendDao dao = friendDao;
        if (dao != null) {
            ioExecutor.execute(() -> dao.updateFriendshipStatus(friendshipId, newStatus, updatedAt));
        }
    }

    private void deleteLocalFriendship(@NonNull String friendshipId) {
        synchronized (cacheLock) {
            if (memoryStore.remove(friendshipId) != null) {
                publishMemoryCacheLocked();
            }
        }
        FriendDao dao = friendDao;
        if (dao != null) {
            ioExecutor.execute(() -> dao.deleteByFriendshipId(friendshipId));
        }
    }

    private void replaceMemoryCacheForUser(
            @NonNull String currentUserId,
            @NonNull List<FriendEntity> fullSnapshot
    ) {
        synchronized (cacheLock) {
            memoryStore.entrySet().removeIf(entry -> currentUserId.equals(entry.getValue().getCurrentUserId()));
            for (FriendEntity entity : fullSnapshot) {
                memoryStore.put(entity.getFriendshipId(), entity);
            }
            publishMemoryCacheLocked();
        }
    }

    private void publishMemoryCacheLocked() {
        memoryCacheLiveData.postValue(new ArrayList<>(memoryStore.values()));
    }

    private LiveData<List<FriendEntity>> filterMemoryCache(
            @NonNull String currentUserId,
            @NonNull String targetStatus,
            boolean sortAlphabetically
    ) {
        MediatorLiveData<List<FriendEntity>> result = new MediatorLiveData<>();
        result.setValue(Collections.emptyList());
        result.addSource(memoryCacheLiveData, all -> {
            List<FriendEntity> filtered = new ArrayList<>();
            if (all != null) {
                for (FriendEntity item : all) {
                    if (currentUserId.equals(item.getCurrentUserId())
                            && targetStatus.equals(item.getStatus())) {
                        filtered.add(item);
                    }
                }
            }
            if (sortAlphabetically) {
                filtered.sort(Comparator.comparing(
                        FriendEntity::getFriendDisplayName, String.CASE_INSENSITIVE_ORDER));
            } else {
                filtered.sort((a, b) -> Long.compare(b.getUpdatedAt(), a.getUpdatedAt()));
            }
            result.setValue(filtered);
        });
        return result;
    }

    public static boolean matchesOfflineQuery(@NonNull FriendEntity item, @NonNull String normalizedKeyword) {
        return com.prosumerchat.app.data.remote.firebase.FriendshipMapper.matchesOfflineQuery(
                item, normalizedKeyword);
    }

    public static boolean matchesOfflineQuery(
            @NonNull FriendEntity item,
            @Nullable String nickname,
            @NonNull String normalizedKeyword
    ) {
        return com.prosumerchat.app.data.remote.firebase.FriendshipMapper.matchesOfflineQuery(
                item, nickname, normalizedKeyword);
    }
}
