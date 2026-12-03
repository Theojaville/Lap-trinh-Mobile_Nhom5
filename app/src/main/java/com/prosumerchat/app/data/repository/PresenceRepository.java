package com.prosumerchat.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ProcessLifecycleOwner;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.data.remote.firebase.PresenceDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * PresenceRepository — Quản lý vòng đời Presence RTDB của người dùng hiện tại
 * ({@code .info/connected} + {@code onDisconnect()} + {@link ProcessLifecycleOwner})
 * và cung cấp {@link LiveData} theo dõi trạng thái Online / Last seen của bạn bè.
 *
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public class PresenceRepository {

    private static volatile PresenceRepository INSTANCE;

    private final PresenceDataSource dataSource;

    private final Object stateLock = new Object();
    private boolean initialized = false;
    private boolean appInForeground = false;

    @Nullable
    private String activeLocalUid;
    @Nullable
    private PresenceDataSource.Registration localPresenceRegistration;

    private final Map<String, PresenceDataSource.Registration> watchedRegistrations = new HashMap<>();
    private final Map<String, PresenceModel> presenceCache = new HashMap<>();
    private final MutableLiveData<Map<String, PresenceModel>> presenceMapLiveData =
            new MutableLiveData<>(Collections.emptyMap());

    public static PresenceRepository getInstance() {
        if (INSTANCE == null) {
            synchronized (PresenceRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new PresenceRepository(new PresenceDataSource());
                }
            }
        }
        return INSTANCE;
    }

    public PresenceRepository(@NonNull PresenceDataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Khởi tạo một lần duy nhất trong {@link com.prosumerchat.app.ChatApplication#onCreate()}
     * trên Main Thread: gắn {@link ProcessLifecycleOwner} và {@link FirebaseAuth.AuthStateListener}.
     */
    public void initialize() {
        synchronized (stateLock) {
            if (initialized) {
                return;
            }
            initialized = true;
        }

        ProcessLifecycleOwner.get().getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override
            public void onStart(@NonNull LifecycleOwner owner) {
                synchronized (stateLock) {
                    appInForeground = true;
                }
                bindCurrentUserPresenceIfSignedIn();
            }

            @Override
            public void onStop(@NonNull LifecycleOwner owner) {
                synchronized (stateLock) {
                    appInForeground = false;
                }
                TypingIndicatorManager.getInstance().clearAllActiveTyping();
                goOfflineInternal();
            }
        });

        try {
            FirebaseAuth.getInstance().addAuthStateListener(auth -> {
                FirebaseUser current = auth.getCurrentUser();
                String newUid = current != null ? current.getUid() : null;

                synchronized (stateLock) {
                    if (activeLocalUid != null && !activeLocalUid.equals(newUid)) {
                        String oldUid = activeLocalUid;
                        TypingIndicatorManager.getInstance().clearAllActiveTypingForUser(oldUid);
                        unbindLocalRegistrationLocked();
                        dataSource.setOffline(oldUid);
                        activeLocalUid = null;
                    }
                    if (appInForeground && newUid != null && !newUid.isEmpty()) {
                        bindLocalUserLocked(newUid);
                    }
                }
            });
        } catch (IllegalStateException ignored) {
            // FirebaseApp chưa sẵn sàng
        }
    }

    /**
     * Gọi chủ động khi cần bật presence ngay cho người dùng đang đăng nhập.
     */
    public void bindCurrentUserPresenceIfSignedIn() {
        String uid = getCurrentUserId();
        if (uid == null || uid.isEmpty()) {
            return;
        }
        synchronized (stateLock) {
            bindLocalUserLocked(uid);
        }
    }

    /**
     * Chủ động chuyển trạng thái hiện tại sang Offline (ví dụ trước khi đăng xuất).
     */
    public void goOfflineNow() {
        TypingIndicatorManager.getInstance().clearAllActiveTyping();
        goOfflineInternal();
    }

    private void goOfflineInternal() {
        synchronized (stateLock) {
            String uid = activeLocalUid != null ? activeLocalUid : getCurrentUserId();
            unbindLocalRegistrationLocked();
            if (uid != null && !uid.isEmpty()) {
                dataSource.setOffline(uid);
            }
            activeLocalUid = null;
        }
    }

    private void bindLocalUserLocked(@NonNull String uid) {
        if (uid.equals(activeLocalUid) && localPresenceRegistration != null) {
            return;
        }
        unbindLocalRegistrationLocked();
        activeLocalUid = uid;
        localPresenceRegistration = dataSource.bindLocalPresence(uid);
    }

    private void unbindLocalRegistrationLocked() {
        if (localPresenceRegistration != null) {
            localPresenceRegistration.remove();
            localPresenceRegistration = null;
        }
    }

    // ── Theo dõi trạng thái Online / Last seen của danh sách bạn bè ─────

    public LiveData<Map<String, PresenceModel>> getPresenceMap() {
        return presenceMapLiveData;
    }

    /**
     * Cập nhật tập UID bạn bè cần theo dõi realtime (chỉ thêm listener mới và gỡ listener thừa).
     */
    public void setWatchedUserIds(@Nullable Collection<String> targetUids) {
        Set<String> desired = new HashSet<>();
        if (targetUids != null) {
            for (String uid : targetUids) {
                if (uid != null && !uid.trim().isEmpty()) {
                    desired.add(uid.trim());
                }
            }
        }

        synchronized (stateLock) {
            // Gỡ listener cho các UID không còn trong danh sách
            Iterator<Map.Entry<String, PresenceDataSource.Registration>> it =
                    watchedRegistrations.entrySet().iterator();
            boolean changed = false;
            while (it.hasNext()) {
                Map.Entry<String, PresenceDataSource.Registration> entry = it.next();
                if (!desired.contains(entry.getKey())) {
                    if (entry.getValue() != null) {
                        entry.getValue().remove();
                    }
                    it.remove();
                    presenceCache.remove(entry.getKey());
                    changed = true;
                }
            }

            // Gắn listener mới cho các UID chưa được theo dõi
            for (String uid : desired) {
                if (!watchedRegistrations.containsKey(uid)) {
                    PresenceDataSource.Registration reg = dataSource.observeUserPresence(uid, presence -> {
                        synchronized (stateLock) {
                            presenceCache.put(presence.getUid(), presence);
                            presenceMapLiveData.postValue(new HashMap<>(presenceCache));
                        }
                    });
                    watchedRegistrations.put(uid, reg);
                }
            }

            if (changed) {
                presenceMapLiveData.postValue(new HashMap<>(presenceCache));
            }
        }
    }

    /**
     * Quan sát realtime trạng thái Online / Last seen của một người dùng đơn lẻ
     * (dùng cho PublicProfileActivity của Dev B và header ChatDetailFragment của Dev C).
     * Tự động gắn listener khi có Observer (onActive) và hủy khi không còn Observer (onInactive).
     */
    @NonNull
    public LiveData<PresenceModel> observeUserPresence(@NonNull String targetUid) {
        return new LiveData<PresenceModel>() {
            @Nullable
            private PresenceDataSource.Registration registration;

            @Override
            protected void onActive() {
                super.onActive();
                if (registration == null) {
                    registration = dataSource.observeUserPresence(targetUid, this::postValue);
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

    @Nullable
    private String getCurrentUserId() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user != null ? user.getUid() : null;
        } catch (IllegalStateException e) {
            return null;
        }
    }
}
