package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileDataSource;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * PublicProfileRepository — Điều phối dữ liệu cho màn hình Hồ sơ người khác (FR-02.03):
 * - Tải hồ sơ từ Firestore + đồng bộ biệt danh cả cục bộ (SharedPreferences) lẫn
 *   Firestore /users/{myUid}/contacts/{targetUid}.
 * - Lắng nghe Presence realtime qua {@link PresenceRepository#observeUserPresence(String)}.
 * - Chặn người dùng thông qua {@link FriendRepository} và gửi báo cáo vào /reports.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class PublicProfileRepository {

    private static final String PREFS_CONTACT_NICKNAMES = "prosumer_contact_nicknames";
    private static final long PRIVACY_CACHE_TTL_MS = 60_000L;

    private static volatile PublicProfileRepository INSTANCE;

    private final Context appContext;
    private final PublicProfileDataSource dataSource;
    private final FriendRepository friendRepository;
    private final PresenceRepository presenceRepository;
    private final SharedPreferences nicknamePrefs;
    private final MutableLiveData<Map<String, String>> nicknamesLiveData =
            new MutableLiveData<>(Collections.emptyMap());
    private final Object privacyLock = new Object();
    private final Map<String, String> lastSeenPrivacyCache = new HashMap<>();
    private final Map<String, Long> lastSeenPrivacyFetchedAt = new HashMap<>();
    private final Map<String, PublicProfileDataSource.UserSnapshotInfo> userInfoCache = new HashMap<>();
    private final MutableLiveData<Map<String, String>> usersLastSeenPrivacyLiveData =
            new MutableLiveData<>(Collections.emptyMap());
    private final MutableLiveData<String> currentUserLastSeenPrivacyLiveData =
            new MutableLiveData<>(PublicProfileModel.PRIVACY_EVERYONE);
    @Nullable
    private String listeningPrivacyUid;
    @Nullable
    private ListenerRegistration currentUserPrivacyRegistration;

    @Nullable
    public static PublicProfileRepository getInstanceIfInitialized() {
        return INSTANCE;
    }

    public static PublicProfileRepository getInstance(@NonNull Context context) {
        if (INSTANCE == null) {
            synchronized (PublicProfileRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new PublicProfileRepository(
                            context.getApplicationContext(),
                            new PublicProfileDataSource(),
                            FriendRepository.getInstance(),
                            PresenceRepository.getInstance()
                    );
                }
            }
        }
        return INSTANCE;
    }

    public PublicProfileRepository(
            @NonNull Context appContext,
            @NonNull PublicProfileDataSource dataSource,
            @NonNull FriendRepository friendRepository,
            @NonNull PresenceRepository presenceRepository
    ) {
        this.appContext = appContext.getApplicationContext();
        this.dataSource = dataSource;
        this.friendRepository = friendRepository;
        this.presenceRepository = presenceRepository;
        this.nicknamePrefs = this.appContext.getSharedPreferences(PREFS_CONTACT_NICKNAMES, Context.MODE_PRIVATE);
    }

    @Nullable
    public PublicProfileDataSource.UserSnapshotInfo getCachedUserInfo(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            return null;
        }
        synchronized (privacyLock) {
            return userInfoCache.get(uid.trim());
        }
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

    @Nullable
    public String getLocalNickname(@NonNull String targetUid) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            return null;
        }
        String raw = nicknamePrefs.getString(buildNicknameKey(currentUid, targetUid), null);
        String clean = PublicProfilePolicy.normalizeNickname(raw);
        return clean.isEmpty() ? null : clean;
    }

    private void saveLocalNickname(@NonNull String currentUid, @NonNull String targetUid, @NonNull String nickname) {
        String key = buildNicknameKey(currentUid, targetUid);
        if (nickname.isEmpty()) {
            nicknamePrefs.edit().remove(key).apply();
        } else {
            nicknamePrefs.edit().putString(key, nickname).apply();
        }
        publishLocalNicknames(currentUid);
    }

    @NonNull
    private String buildNicknameKey(@NonNull String currentUid, @NonNull String targetUid) {
        return currentUid + "_" + targetUid;
    }

    /**
     * Quan sát map biệt danh (targetUid -> nickname) của người dùng hiện tại
     * để đồng bộ tức thì từ PublicProfileActivity sang danh sách bạn bè (FriendListFragment).
     */
    @NonNull
    public LiveData<Map<String, String>> getNicknamesMap() {
        String currentUid = getCurrentUserId();
        publishLocalNicknames(currentUid);
        return nicknamesLiveData;
    }

    /**
     * Đồng bộ toàn bộ biệt danh từ Firestore /users/{myUid}/contacts về bộ đệm cục bộ.
     */
    public void syncAllContactNicknames() {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            nicknamesLiveData.postValue(Collections.emptyMap());
            return;
        }
        publishLocalNicknames(currentUid);
        dataSource.fetchAllContactNicknames(currentUid, new FriendDataSource.ResultCallback<Map<String, String>>() {
            @Override
            public void onSuccess(@Nullable Map<String, String> remoteNicknames) {
                if (remoteNicknames == null) {
                    return;
                }
                String prefix = currentUid + "_";
                SharedPreferences.Editor editor = nicknamePrefs.edit();
                Map<String, ?> all = nicknamePrefs.getAll();
                for (String existingKey : all.keySet()) {
                    if (existingKey.startsWith(prefix)) {
                        editor.remove(existingKey);
                    }
                }
                for (Map.Entry<String, String> entry : remoteNicknames.entrySet()) {
                    String clean = PublicProfilePolicy.normalizeNickname(entry.getValue());
                    if (!clean.isEmpty()) {
                        editor.putString(buildNicknameKey(currentUid, entry.getKey()), clean);
                    }
                }
                editor.apply();
                publishLocalNicknames(currentUid);
            }

            @Override
            public void onError(@NonNull Exception error) {
                // Giữ nguyên cache local khi offline
            }
        });
    }

    private void publishLocalNicknames(@Nullable String currentUid) {
        if (currentUid == null || currentUid.isEmpty()) {
            nicknamesLiveData.postValue(Collections.emptyMap());
            return;
        }
        String prefix = currentUid + "_";
        Map<String, String> result = new HashMap<>();
        Map<String, ?> all = nicknamePrefs.getAll();
        for (Map.Entry<String, ?> entry : all.entrySet()) {
            String key = entry.getKey();
            if (key != null && key.startsWith(prefix) && entry.getValue() instanceof String) {
                String targetUid = key.substring(prefix.length());
                String clean = PublicProfilePolicy.normalizeNickname((String) entry.getValue());
                if (!targetUid.isEmpty() && !clean.isEmpty()) {
                    result.put(targetUid, clean);
                }
            }
        }
        nicknamesLiveData.postValue(result);
    }

    public void loadPublicProfile(
            @NonNull String targetUid,
            @Nullable String fallbackDisplayName,
            @Nullable String fallbackAvatarUrl,
            @Nullable String fallbackBio,
            @NonNull FriendDataSource.ResultCallback<PublicProfileModel> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        String localNickname = getLocalNickname(targetUid);
        dataSource.loadPublicProfile(
                currentUid,
                targetUid,
                fallbackDisplayName,
                fallbackAvatarUrl,
                fallbackBio,
                localNickname,
                new FriendDataSource.ResultCallback<PublicProfileModel>() {
                    @Override
                    public void onSuccess(@Nullable PublicProfileModel data) {
                        if (data != null) {
                            String synced = PublicProfilePolicy.normalizeNickname(data.getNickname());
                            saveLocalNickname(currentUid, targetUid, synced);
                        }
                        callback.onSuccess(data);
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        callback.onError(error);
                    }
                }
        );
    }

    public void saveNickname(
            @NonNull String targetUid,
            @Nullable String rawNickname,
            @NonNull FriendDataSource.ResultCallback<String> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        String normalized = PublicProfilePolicy.normalizeNickname(rawNickname);
        // Lưu cục bộ ngay lập tức (Offline-First)
        saveLocalNickname(currentUid, targetUid, normalized);

        dataSource.saveNickname(currentUid, targetUid, normalized, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                callback.onSuccess(normalized);
            }

            @Override
            public void onError(@NonNull Exception error) {
                callback.onError(error);
            }
        });
    }

    public void blockUser(
            @NonNull PublicProfileModel profile,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        long now = System.currentTimeMillis();
        FriendEntity entity = new FriendEntity(
                FriendEntity.buildFriendshipId(currentUid, profile.getUid()),
                currentUid,
                profile.getUid(),
                profile.getDisplayName(),
                profile.getEmail(),
                profile.getAvatarUrl(),
                profile.getBio(),
                FriendEntity.STATUS_BLOCKED,
                now,
                now
        );
        friendRepository.blockUser(entity, callback);
    }

    public void sendFriendRequest(
            @NonNull PublicProfileModel profile,
            @NonNull FriendDataSource.ResultCallback<FriendEntity> callback
    ) {
        UserSearchModel targetModel = new UserSearchModel(
                profile.getUid(),
                profile.getDisplayName(),
                profile.getEmail(),
                profile.getAvatarUrl(),
                profile.getBio()
        );
        friendRepository.sendFriendRequest(targetModel, callback);
    }

    public void acceptFriendRequest(
            @NonNull String requesterUid,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        friendRepository.acceptFriendRequest(requesterUid, callback);
    }

    public void cancelOrDeclineFriendRequest(
            @NonNull String otherUid,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        friendRepository.declineOrCancelRequest(otherUid, callback);
    }

    public void reportUser(
            @NonNull String targetUid,
            @NonNull String reason,
            @Nullable String details,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String currentUid = getCurrentUserId();
        if (currentUid == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        if (currentUid.equals(targetUid)) {
            callback.onError(new IllegalArgumentException(FriendDataSource.ERR_SELF_REQUEST));
            return;
        }
        if (!PublicProfilePolicy.isValidReportReason(reason)) {
            callback.onError(new IllegalArgumentException("INVALID_REPORT_REASON"));
            return;
        }
        dataSource.submitUserReport(
                currentUid,
                targetUid,
                reason,
                details != null ? details : "",
                callback
        );
    }

    @NonNull
    public LiveData<PresenceModel> observeUserPresence(@NonNull String targetUid) {
        return presenceRepository.observeUserPresence(targetUid);
    }

    /**
     * Quan sát realtime cài đặt quyền riêng tư privacy.lastSeen của chính người dùng hiện tại
     * (phục vụ quy tắc đối xứng FR-07.04: người tắt lastSeen cũng không xem được của người khác).
     */
    @NonNull
    public LiveData<String> observeCurrentUserLastSeenPrivacy() {
        String myUid = getCurrentUserId();
        synchronized (privacyLock) {
            if (myUid == null || myUid.isEmpty()) {
                if (currentUserPrivacyRegistration != null) {
                    currentUserPrivacyRegistration.remove();
                    currentUserPrivacyRegistration = null;
                }
                listeningPrivacyUid = null;
                currentUserLastSeenPrivacyLiveData.postValue(PublicProfileModel.PRIVACY_EVERYONE);
                return currentUserLastSeenPrivacyLiveData;
            }
            if (!myUid.equals(listeningPrivacyUid) || currentUserPrivacyRegistration == null) {
                if (currentUserPrivacyRegistration != null) {
                    currentUserPrivacyRegistration.remove();
                }
                listeningPrivacyUid = myUid;
                currentUserPrivacyRegistration = dataSource.listenUserLastSeenPrivacy(
                        myUid,
                        new FriendDataSource.ResultCallback<String>() {
                            @Override
                            public void onSuccess(@Nullable String level) {
                                String normalized = PublicProfilePolicy.normalizePrivacyLevel(level);
                                synchronized (privacyLock) {
                                    lastSeenPrivacyCache.put(myUid, normalized);
                                    lastSeenPrivacyFetchedAt.put(myUid, System.currentTimeMillis());
                                    usersLastSeenPrivacyLiveData.postValue(new HashMap<>(lastSeenPrivacyCache));
                                }
                                currentUserLastSeenPrivacyLiveData.postValue(normalized);
                            }

                            @Override
                            public void onError(@NonNull Exception error) {
                                // Giữ giá trị hiện tại khi offline
                            }
                        }
                );
            }
        }
        return currentUserLastSeenPrivacyLiveData;
    }

    /**
     * Quan sát realtime quyền riêng tư privacy.lastSeen của một người dùng đơn lẻ
     * (tự gắn/gỡ Firestore SnapshotListener theo vòng đời LiveData).
     */
    @NonNull
    public LiveData<String> observeUserLastSeenPrivacy(@NonNull String targetUid) {
        return new LiveData<String>() {
            @Nullable
            private ListenerRegistration registration;

            @Override
            protected void onActive() {
                super.onActive();
                synchronized (privacyLock) {
                    String cached = lastSeenPrivacyCache.get(targetUid);
                    if (cached != null) {
                        postValue(cached);
                    }
                }
                if (registration == null) {
                    registration = dataSource.listenUserInfo(
                            targetUid,
                            new FriendDataSource.ResultCallback<PublicProfileDataSource.UserSnapshotInfo>() {
                                @Override
                                public void onSuccess(@Nullable PublicProfileDataSource.UserSnapshotInfo info) {
                                    if (info == null) {
                                        return;
                                    }
                                    String normalized = PublicProfilePolicy.normalizePrivacyLevel(info.lastSeenPrivacy);
                                    synchronized (privacyLock) {
                                        userInfoCache.put(targetUid, info);
                                        lastSeenPrivacyCache.put(targetUid, normalized);
                                        lastSeenPrivacyFetchedAt.put(targetUid, System.currentTimeMillis());
                                        usersLastSeenPrivacyLiveData.postValue(new HashMap<>(lastSeenPrivacyCache));
                                    }
                                    syncUserInfoToLocalStores(info);
                                    postValue(normalized);
                                }

                                @Override
                                public void onError(@NonNull Exception error) {
                                    // Giữ cache hiện tại khi offline
                                }
                            }
                    );
                }
            }

            @Override
            protected void onInactive() {
                super.onInactive();
                if (registration != null) {
                    registration.remove();
                    registration = null;
                }
            }
        };
    }

    /**
     * Quan sát map quyền riêng tư privacy.lastSeen (uid -> EVERYONE/FRIENDS/NOBODY) đã đồng bộ.
     */
    @NonNull
    public LiveData<Map<String, String>> getUsersLastSeenPrivacyMap() {
        return usersLastSeenPrivacyLiveData;
    }

    /**
     * Tải / làm mới quyền riêng tư privacy.lastSeen từ /users/{uid} cho danh sách UID
     * (có bộ nhớ đệm 60 giây để tiết kiệm lượt đọc Firestore Spark Plan).
     */
    public void refreshUsersLastSeenPrivacy(@Nullable Collection<String> targetUids) {
        observeCurrentUserLastSeenPrivacy();
        if (targetUids == null || targetUids.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        List<String> staleUids = new ArrayList<>();
        synchronized (privacyLock) {
            for (String uid : targetUids) {
                if (uid == null || uid.trim().isEmpty()) {
                    continue;
                }
                String clean = uid.trim();
                Long fetchedAt = lastSeenPrivacyFetchedAt.get(clean);
                if (fetchedAt == null || (now - fetchedAt) >= PRIVACY_CACHE_TTL_MS) {
                    if (!staleUids.contains(clean)) {
                        staleUids.add(clean);
                    }
                }
            }
        }
        if (staleUids.isEmpty()) {
            return;
        }
        dataSource.fetchUsersInfo(staleUids, new FriendDataSource.ResultCallback<Map<String, PublicProfileDataSource.UserSnapshotInfo>>() {
            @Override
            public void onSuccess(@Nullable Map<String, PublicProfileDataSource.UserSnapshotInfo> fetched) {
                if (fetched == null) {
                    return;
                }
                long completedAt = System.currentTimeMillis();
                List<PublicProfileDataSource.UserSnapshotInfo> syncedList = new ArrayList<>();
                synchronized (privacyLock) {
                    for (String requestedUid : staleUids) {
                        PublicProfileDataSource.UserSnapshotInfo info = fetched.get(requestedUid);
                        if (info != null) {
                            userInfoCache.put(requestedUid, info);
                            lastSeenPrivacyCache.put(requestedUid, PublicProfilePolicy.normalizePrivacyLevel(info.lastSeenPrivacy));
                            syncedList.add(info);
                        } else {
                            lastSeenPrivacyCache.put(requestedUid, PublicProfileModel.PRIVACY_EVERYONE);
                        }
                        lastSeenPrivacyFetchedAt.put(requestedUid, completedAt);
                    }
                    usersLastSeenPrivacyLiveData.postValue(new HashMap<>(lastSeenPrivacyCache));
                }
                for (PublicProfileDataSource.UserSnapshotInfo info : syncedList) {
                    syncUserInfoToLocalStores(info);
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                // Giữ nguyên cache hiện tại khi offline
            }
        });
    }

    private void syncUserInfoToLocalStores(@NonNull PublicProfileDataSource.UserSnapshotInfo info) {
        String myUid = getCurrentUserId();
        if (myUid == null || myUid.isEmpty() || info.uid.equals(myUid)) {
            return;
        }
        com.prosumerchat.app.util.AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                com.prosumerchat.app.data.local.room.AppDatabase db =
                        com.prosumerchat.app.data.local.room.AppDatabase.getInstance(appContext);
                FriendEntity friend = db.friendDao().getFriendshipWithUserSync(myUid, info.uid);
                boolean isFriend = friend != null && friend.isAccepted();
                String directChatId = PublicProfilePolicy.buildDirectChatId(myUid, info.uid);
                com.prosumerchat.app.data.local.room.ChatEntity existingChat =
                        db.chatDao().getChatByIdSync(directChatId);

                PublicProfilePolicy.ResolvedDirectIdentity resolved = PublicProfilePolicy.resolveDirectPeerIdentity(
                        getLocalNickname(info.uid),
                        info.displayName,
                        info.avatarUrl,
                        info.avatarVisibility,
                        friend != null ? friend.getFriendDisplayName() : null,
                        friend != null ? friend.getFriendAvatarUrl() : null,
                        null,
                        null,
                        isFriend,
                        existingChat != null && existingChat.getTitle() != null ? existingChat.getTitle() : directChatId
                );

                if (friend != null) {
                    String friendTitle = info.displayName != null ? info.displayName : friend.getFriendDisplayName();
                    db.friendDao().updatePeerProfile(myUid, info.uid, friendTitle, resolved.avatarUrl);
                }
                if (existingChat != null && "DIRECT".equals(existingChat.getType())) {
                    db.chatDao().updateDirectChatPeerProfile(directChatId, resolved.title, resolved.avatarUrl);
                }
            } catch (Exception ignored) {
            }
        });
    }
}
