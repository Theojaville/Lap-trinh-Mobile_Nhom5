package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.PresenceDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceTypingPolicy;
import com.prosumerchat.app.data.remote.firebase.TypingDataSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * TypingIndicatorManager — API dùng chung cho Typing Indicator trên Firebase RTDB
 * ({@code /typing/{chatId}/{uid}}, throttle 2 giây, tự động xóa sau 4.5 giây ngừng gõ
 * và tự dọn qua {@code onDisconnect().removeValue()}).
 *
 * <h3>Hướng dẫn tích hợp nhanh cho Dev C (ChatDetailFragment):</h3>
 * <pre>{@code
 * // 1. Quan sát danh sách UID đang gõ (tự bật/tắt listener theo lifecycle):
 * TypingIndicatorManager.getInstance()
 *     .observeTypingUsers(chatId)
 *     .observe(getViewLifecycleOwner(), typingUids -> {
 *         // Hiển thị hoặc ẩn hiệu ứng 3 chấm khi !typingUids.isEmpty()
 *     });
 *
 * // 2. Trong TextWatcher của ô nhập tin nhắn:
 * if (s != null && s.length() > 0) {
 *     TypingIndicatorManager.getInstance().onLocalUserTyping(chatId);
 * } else {
 *     TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(chatId);
 * }
 *
 * // 3. Khi gửi tin nhắn xong hoặc rời màn hình (onPause / onDestroyView):
 * TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(chatId);
 * }</pre>
 *
 * Phụ trách: Dev B (Presence & Typing RTDB).
 */
public class TypingIndicatorManager {

    private static volatile TypingIndicatorManager INSTANCE;

    private static final class TypingSession {
        boolean active;
        long lastEmitMs;
        @Nullable
        Runnable autoClearRunnable;
    }

    private final TypingDataSource dataSource;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object lock = new Object();
    private final Map<String, TypingSession> sessionsByChat = new HashMap<>();

    public static TypingIndicatorManager getInstance() {
        if (INSTANCE == null) {
            synchronized (TypingIndicatorManager.class) {
                if (INSTANCE == null) {
                    INSTANCE = new TypingIndicatorManager(new TypingDataSource());
                }
            }
        }
        return INSTANCE;
    }

    public TypingIndicatorManager(@NonNull TypingDataSource dataSource) {
        this.dataSource = dataSource;
    }

    /**
     * Gọi mỗi khi người dùng gõ ký tự trong ô nhập tin nhắn của {@code chatId}.
     * Áp dụng throttle 2 giây ({@link PresenceTypingPolicy#TYPING_THROTTLE_MS}) để giảm số lượt ghi RTDB,
     * đồng thời đặt lại bộ đếm tự xóa sau 4.5 giây ngừng gõ.
     */
    public void onLocalUserTyping(@Nullable String chatId) {
        if (chatId == null || chatId.trim().isEmpty()) {
            return;
        }
        String uid = getCurrentUserId();
        if (uid == null || uid.isEmpty()) {
            return;
        }

        long now = System.currentTimeMillis();
        boolean shouldEmit;

        synchronized (lock) {
            TypingSession session = sessionsByChat.get(chatId);
            if (session == null) {
                session = new TypingSession();
                sessionsByChat.put(chatId, session);
            }

            shouldEmit = PresenceTypingPolicy.shouldEmitTyping(now, session.lastEmitMs, session.active);
            if (shouldEmit) {
                session.active = true;
                session.lastEmitMs = now;
            }

            if (session.autoClearRunnable != null) {
                mainHandler.removeCallbacks(session.autoClearRunnable);
            }
            Runnable clearTask = () -> clearTypingForUser(chatId, uid);
            session.autoClearRunnable = clearTask;
            mainHandler.postDelayed(clearTask, PresenceTypingPolicy.TYPING_AUTO_CLEAR_MS);
        }

        if (shouldEmit) {
            dataSource.setTypingActive(chatId, uid);
        }
    }

    /**
     * Gọi khi người dùng gửi tin nhắn xong, xóa trống ô nhập, hoặc rời {@code ChatDetailFragment}.
     */
    public void onLocalUserStoppedTyping(@Nullable String chatId) {
        if (chatId == null || chatId.trim().isEmpty()) {
            return;
        }
        String uid = getCurrentUserId();
        clearTypingForUser(chatId, uid);
    }

    /**
     * Dọn toàn bộ node {@code /typing/{chatId}/{uid}} đang hoạt động của user hiện tại
     * (gọi khi ứng dụng xuống nền).
     */
    public void clearAllActiveTyping() {
        clearAllActiveTypingForUser(getCurrentUserId());
    }

    /**
     * Dọn toàn bộ node typing của một UID cụ thể (gọi khi đăng xuất hoặc đổi tài khoản).
     */
    public void clearAllActiveTypingForUser(@Nullable String uid) {
        List<String> activeChats;
        synchronized (lock) {
            activeChats = new ArrayList<>();
            for (Map.Entry<String, TypingSession> entry : sessionsByChat.entrySet()) {
                TypingSession session = entry.getValue();
                if (session.autoClearRunnable != null) {
                    mainHandler.removeCallbacks(session.autoClearRunnable);
                    session.autoClearRunnable = null;
                }
                if (session.active) {
                    activeChats.add(entry.getKey());
                    session.active = false;
                }
            }
            sessionsByChat.clear();
        }

        if (uid != null && !uid.isEmpty()) {
            for (String chatId : activeChats) {
                dataSource.clearTyping(chatId, uid);
            }
        }
    }

    private void clearTypingForUser(@NonNull String chatId, @Nullable String uid) {
        boolean wasActive = false;
        synchronized (lock) {
            TypingSession session = sessionsByChat.remove(chatId);
            if (session != null) {
                if (session.autoClearRunnable != null) {
                    mainHandler.removeCallbacks(session.autoClearRunnable);
                    session.autoClearRunnable = null;
                }
                wasActive = session.active;
                session.active = false;
            }
        }

        if (wasActive && uid != null && !uid.isEmpty()) {
            dataSource.clearTyping(chatId, uid);
        }
    }

    /**
     * Đăng ký lắng nghe realtime danh sách UID đang gõ (đã loại trừ chính mình) và trả về handle hủy.
     * Dùng trực tiếp trong ViewModel (ví dụ {@code ChatDetailViewModel.observeTypingStatus}).
     */
    @Nullable
    public PresenceDataSource.Registration observeTypingUsers(
            @NonNull String chatId,
            @NonNull TypingDataSource.TypingListener listener
    ) {
        return dataSource.observeChatTyping(chatId, getCurrentUserId(), listener);
    }

    /**
     * Quan sát realtime danh sách UID đang gõ trong phòng chat {@code chatId} (đã loại trừ chính mình).
     * Tự động gắn RTDB listener ở {@code onActive()} và gỡ ở {@code onInactive()}.
     */
    @NonNull
    public LiveData<List<String>> observeTypingUsers(@NonNull String chatId) {
        return new LiveData<List<String>>() {
            @Nullable
            private PresenceDataSource.Registration registration;

            @Override
            protected void onActive() {
                super.onActive();
                if (registration == null) {
                    String excludeUid = getCurrentUserId();
                    registration = dataSource.observeChatTyping(chatId, excludeUid, this::postValue);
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
     * Tiện ích định dạng chuỗi hiển thị song ngữ VI/EN cho thanh Typing Indicator (Dev C gọi trực tiếp).
     */
    @NonNull
    public static String formatTypingLabel(
            @NonNull Context context,
            @Nullable List<String> typingDisplayNames
    ) {
        if (typingDisplayNames == null || typingDisplayNames.isEmpty()) {
            return "";
        }
        int count = typingDisplayNames.size();
        if (count == 1) {
            return context.getString(R.string.typing_single_user, typingDisplayNames.get(0));
        }
        if (count == 2) {
            return context.getString(
                    R.string.typing_two_users,
                    typingDisplayNames.get(0),
                    typingDisplayNames.get(1)
            );
        }
        return context.getString(
                R.string.typing_multiple_users,
                typingDisplayNames.get(0),
                count - 1
        );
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
