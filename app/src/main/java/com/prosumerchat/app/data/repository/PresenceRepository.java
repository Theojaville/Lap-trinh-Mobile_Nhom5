package com.prosumerchat.app.data.repository;

import android.os.Handler;
import android.os.Looper;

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
import com.prosumerchat.app.data.remote.firebase.PresenceTypingPolicy;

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

    public static final int MAX_WATCHED_USERS_PER_SCOPE = 80;
    public static final String SCOPE_DEFAULT = "default";
    public static final String SCOPE_FRIENDS = "friends";
    public static final String SCOPE_CHAT_LIST = "chat_list";

    private static volatile PresenceRepository INSTANCE;

    private final PresenceDataSource dataSource;

    private final Object stateLock = new Object();
    private boolean initialized = false;
    private boolean appInForeground = false;
    private volatile boolean suppressAuthOffline = false;

    @Nullable
    private String activeLocalUid;
    @Nullable
    private PresenceDataSource.Registration localPresenceRegistration;
    @Nullable
    private PresenceDataSource.Registration selfPresenceWatcher;
    private final Handler retryHandler = new Handler(Looper.getMainLooper());
    private int writeRetryAttempt = 0;
    private long lastSelfHealMs = 0L;
    @Nullable
    private Runnable pendingWriteRetry;

    private final Map<String, Set<String>> scopedWatchedUids = new HashMap<>();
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
                        if (!suppressAuthOffline) {
                            dataSource.setOffline(oldUid);
                        }
                        activeLocalUid = null;
                    }
                    if (appInForeground && newUid != null && !newUid.isEmpty()) {
                        bindLocalUserLocked(newUid);
                        reconcileWatchedRegistrationsLocked();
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
     * Chủ động chuyển trạng thái hiện tại sang Offline trước khi gọi signOut() (khi auth vẫn còn hiệu lực).
     */
    public void goOfflineBeforeSignOut(@NonNull Runnable afterOffline) {
        TypingIndicatorManager.getInstance().clearAllActiveTyping();
        String uid;
        synchronized (stateLock) {
            suppressAuthOffline = true;
            uid = activeLocalUid != null ? activeLocalUid : getCurrentUserId();
            unbindLocalRegistrationLocked();
            activeLocalUid = null;
        }
        if (uid != null && !uid.isEmpty()) {
            dataSource.setOffline(uid, () -> {
                suppressAuthOffline = false;
                afterOffline.run();
            });
        } else {
            suppressAuthOffline = false;
            afterOffline.run();
        }
    }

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
        writeRetryAttempt = 0;
        localPresenceRegistration = dataSource.bindLocalPresence(uid, reason -> scheduleWriteRetry(uid));
        selfPresenceWatcher = dataSource.observeUserPresence(uid, presence -> {
            long now = System.currentTimeMillis();
            boolean shouldHeal;
            synchronized (stateLock) {
                shouldHeal = uid.equals(activeLocalUid)
                        && PresenceTypingPolicy.shouldSelfHealOnline(appInForeground, presence.isOnline(), lastSelfHealMs, now);
                if (shouldHeal) {
                    lastSelfHealMs = now;
                }
            }
            if (shouldHeal) {
                dataSource.writeOnlineNow(uid, reason -> scheduleWriteRetry(uid));
            }
        });
    }

    private void scheduleWriteRetry(@NonNull String uid) {
        long delayMs;
        synchronized (stateLock) {
            if (!appInForeground || !uid.equals(activeLocalUid)) {
                return;
            }
            delayMs = PresenceTypingPolicy.getPresenceRetryDelayMs(writeRetryAttempt);
            if (delayMs < 0L) {
                return;
            }
            writeRetryAttempt++;
            if (pendingWriteRetry != null) {
                retryHandler.removeCallbacks(pendingWriteRetry);
            }
            pendingWriteRetry = () -> {
                synchronized (stateLock) {
                    if (!appInForeground || !uid.equals(activeLocalUid)) {
                        return;
                    }
                }
                dataSource.writeOnlineNow(uid, reason -> scheduleWriteRetry(uid));
            };
            retryHandler.postDelayed(pendingWriteRetry, delayMs);
        }
    }

    private void unbindLocalRegistrationLocked() {
        if (pendingWriteRetry != null) {
            retryHandler.removeCallbacks(pendingWriteRetry);
            pendingWriteRetry = null;
        }
        writeRetryAttempt = 0;
        if (localPresenceRegistration != null) {
            localPresenceRegistration.remove();
            localPresenceRegistration = null;
        }
        if (selfPresenceWatcher != null) {
            selfPresenceWatcher.remove();
            selfPresenceWatcher = null;
        }
    }

    // ── Theo dõi trạng thái Online / Last seen của danh sách bạn bè ─────

    public LiveData<Map<String, PresenceModel>> getPresenceMap() {
        return presenceMapLiveData;
    }

    /**
     * Cập nhật tập UID bạn bè cần theo dõi realtime (giữ tương thích ngược, dùng scope mặc định).
     */
    public void setWatchedUserIds(@Nullable Collection<String> targetUids) {
        setWatchedUserIds(SCOPE_DEFAULT, targetUids);
    }

    /**
     * Cập nhật tập UID cần theo dõi realtime theo scope (ví dụ SCOPE_FRIENDS, SCOPE_CHAT_LIST)
     * để nhiều màn hình cùng quan sát mà không ghi đè listener của nhau.
     * Giới hạn tối đa {@link #MAX_WATCHED_USERS_PER_SCOPE} UID mỗi scope theo NFR.
     */
    public void setWatchedUserIds(@NonNull String scopeKey, @Nullable Collection<String> targetUids) {
        Set<String> scopeDesired = new HashSet<>();
        if (targetUids != null) {
            for (String uid : targetUids) {
                if (scopeDesired.size() >= MAX_WATCHED_USERS_PER_SCOPE) {
                    break;
                }
                if (uid != null && !uid.trim().isEmpty()) {
                    scopeDesired.add(uid.trim());
                }
            }
        }

        synchronized (stateLock) {
            if (scopeDesired.isEmpty()) {
                scopedWatchedUids.remove(scopeKey);
            } else {
                scopedWatchedUids.put(scopeKey, scopeDesired);
            }
            reconcileWatchedRegistrationsLocked();
        }
    }

    /**
     * Hủy toàn bộ đăng ký theo dõi thuộc một scope (gọi trong onStop / onDestroyView / onCleared).
     */
    public void clearWatchedUserIds(@NonNull String scopeKey) {
        synchronized (stateLock) {
            if (scopedWatchedUids.remove(scopeKey) != null) {
                reconcileWatchedRegistrationsLocked();
            }
        }
    }

    private void reconcileWatchedRegistrationsLocked() {
        Set<String> desired = new HashSet<>();
        for (Set<String> scopeSet : scopedWatchedUids.values()) {
            desired.addAll(scopeSet);
        }

        // Gỡ listener cho các UID không còn trong bất kỳ scope nào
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

        // Gắn listener mới cho các UID chưa được theo dõi (kèm retry 2s/5s/15s khi bị onCancelled)
        for (String uid : desired) {
            if (!watchedRegistrations.containsKey(uid)) {
                attachWatchedUserLocked(uid, 0);
            }
        }

        if (changed) {
            presenceMapLiveData.postValue(new HashMap<>(presenceCache));
        }
    }

    private void attachWatchedUserLocked(@NonNull String uid, int retryAttempt) {
        PresenceDataSource.Registration old = watchedRegistrations.remove(uid);
        if (old != null) {
            old.remove();
        }
        PresenceDataSource.Registration reg = dataSource.observeUserPresence(
                uid,
                presence -> {
                    synchronized (stateLock) {
                        presenceCache.put(presence.getUid(), presence);
                        presenceMapLiveData.postValue(new HashMap<>(presenceCache));
                    }
                },
                reason -> {
                    long delay = PresenceTypingPolicy.getPresenceRetryDelayMs(retryAttempt);
                    if (delay >= 0L) {
                        retryHandler.postDelayed(() -> {
                            synchronized (stateLock) {
                                boolean stillDesired = false;
                                for (Set<String> s : scopedWatchedUids.values()) {
                                    if (s.contains(uid)) {
                                        stillDesired = true;
                                        break;
                                    }
                                }
                                if (stillDesired) {
                                    attachWatchedUserLocked(uid, retryAttempt + 1);
                                }
                            }
                        }, delay);
                    }
                }
        );
        watchedRegistrations.put(uid, reg);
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
            private boolean active = false;

            @Override
            protected void onActive() {
                super.onActive();
                active = true;
                attach(0);
            }

            private void attach(int retryAttempt) {
                if (!active) {
                    return;
                }
                if (registration != null) {
                    registration.remove();
                    registration = null;
                }
                registration = dataSource.observeUserPresence(
                        targetUid,
                        this::postValue,
                        reason -> {
                            long delay = PresenceTypingPolicy.getPresenceRetryDelayMs(retryAttempt);
                            if (active && delay >= 0L) {
                                retryHandler.postDelayed(() -> attach(retryAttempt + 1), delay);
                            }
                        }
                );
            }

            @Override
            protected void onInactive() {
                super.onInactive();
                active = false;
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
