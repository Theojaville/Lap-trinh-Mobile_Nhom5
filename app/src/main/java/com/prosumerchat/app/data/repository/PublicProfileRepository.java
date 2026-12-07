package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileDataSource;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;

import java.util.Collections;
import java.util.HashMap;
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

    private static volatile PublicProfileRepository INSTANCE;

    private final PublicProfileDataSource dataSource;
    private final FriendRepository friendRepository;
    private final PresenceRepository presenceRepository;
    private final SharedPreferences nicknamePrefs;
    private final MutableLiveData<Map<String, String>> nicknamesLiveData =
            new MutableLiveData<>(Collections.emptyMap());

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
        this.dataSource = dataSource;
        this.friendRepository = friendRepository;
        this.presenceRepository = presenceRepository;
        this.nicknamePrefs = appContext.getSharedPreferences(PREFS_CONTACT_NICKNAMES, Context.MODE_PRIVATE);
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
}
