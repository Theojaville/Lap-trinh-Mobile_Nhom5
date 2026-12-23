package com.prosumerchat.app.ui.main;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentTransaction;
import androidx.slidingpanelayout.widget.SlidingPaneLayout;

import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.messaging.FirebaseMessaging;
import com.prosumerchat.app.notification.ChatMessagingService;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.OutboxNetworkMonitor;
import com.prosumerchat.app.databinding.ActivityMainBinding;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SessionManager;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.ui.auth.VerifyEmailActivity;
import com.prosumerchat.app.ui.chatdetail.ChatDetailFragment;
import com.prosumerchat.app.ui.chatlist.ChatListFragment;
import com.prosumerchat.app.ui.common.OtterBottomNavHelper;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.group.CreateGroupActivity;
import com.prosumerchat.app.ui.profile.ProfileActivity;
import com.prosumerchat.app.ui.settings.SettingsActivity;

/**
 * MainActivity — Màn hình khung chính dùng SlidingPaneLayout 2-pane (FR-06.01).
 *
 * - Auth Gate + SessionManager (Dev A): kiểm tra đăng nhập hợp lệ trước khi hiển thị nội dung,
 *   tự đăng xuất ≤ 2s khi phiên bị thu hồi từ thiết bị khác, banner nhắc xác minh email.
 * - Toolbar chính (toolbar_main) + xử lý edge-to-edge insets, menu điều hướng Search/Friends (Dev B).
 * - FriendRepository.startRealtimeSync(): đồng bộ realtime danh bạ / lời mời kết bạn vào Room (Dev B).
 * - Pane trái  : ChatListFragment (danh sách hội thoại) — Dev C.
 * - Pane phải  : ChatDetailFragment (chi tiết chat) — Dev C.
 * - Hỗ trợ nút Back đóng pane phải về pane trái trên điện thoại.
 * - Đăng ký OutboxNetworkMonitor để tự động xả hàng đợi Outbox khi có mạng trở lại.
 */
public class MainActivity extends AppCompatActivity
        implements ChatListFragment.OnChatSelectedListener, SessionManager.SessionRevokedCallback {

    public static final String EXTRA_LIMITED_MODE = "extra_limited_mode";
    public static final String EXTRA_OPEN_CHAT_ID = "extra_open_chat_id";
    public static final String EXTRA_OPEN_CHAT_TITLE = "extra_open_chat_title";

    private ActivityMainBinding binding;
    private SessionManager mSessionManager;
    @Nullable
    private ListenerRegistration chatsSyncRegistration;
    @Nullable
    private PopupWindow mainMenuPopup;
    @Nullable
    private TwoPaneOnBackPressedCallback twoPaneBackCallback;
    private int latestIncomingFriendRequestCount = 0;

    @NonNull
    public static Intent createOpenChatIntent(
            @NonNull Context context,
            @NonNull String chatId,
            @Nullable String chatTitle
    ) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_OPEN_CHAT_ID, chatId);
        if (chatTitle != null) {
            intent.putExtra(EXTRA_OPEN_CHAT_TITLE, chatTitle);
        }
        return intent;
    }
    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> { });

    private final ActivityResultLauncher<Intent> createGroupLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null && binding != null) {
                    String createdChatId = result.getData().getStringExtra(CreateGroupActivity.EXTRA_CREATED_CHAT_ID);
                    String createdTitle = result.getData().getStringExtra(CreateGroupActivity.EXTRA_CREATED_CHAT_TITLE);
                    if (createdChatId != null && !createdChatId.isEmpty()) {
                        getSupportFragmentManager()
                                .beginTransaction()
                                .setReorderingAllowed(true)
                                .replace(R.id.pane_chat_detail, ChatDetailFragment.newInstance(createdChatId, createdTitle))
                                .commit();
                        binding.slidingPaneLayout.openPane();
                        if (twoPaneBackCallback != null && binding.slidingPaneLayout.isSlideable()) {
                            twoPaneBackCallback.setEnabled(true);
                        }
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // ── Auth Gate (Dev A) ──────────────────────────────────────────────
        if (!isAuthValid()) {
            redirectToLogin(false);
            return;
        }

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setupMainToolbarAndInsets();

        // ── SessionManager (Dev A) & Friend sync (Dev B) ──────────────────
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser != null) {
            com.prosumerchat.app.security.SecurePreferencesManager prefs =
                    com.prosumerchat.app.security.SecurePreferencesManager.getInstance(this);
            // Đảm bảo dữ liệu cục bộ ghi nhận chủ sở hữu cho tài khoản đang đăng nhập khi nâng cấp app
            String ownerUid = prefs.getLocalDataOwnerUid();
            if (ownerUid == null || ownerUid.trim().isEmpty()) {
                prefs.setLocalDataOwnerUid(currentUser.getUid());
            } else if (!ownerUid.equals(currentUser.getUid())) {
                com.prosumerchat.app.util.AppExecutors.getInstance().diskIO().execute(() -> {
                    try {
                        com.prosumerchat.app.data.local.room.AppDatabase.getInstance(getApplicationContext()).clearAllTables();
                    } catch (Exception ignored) {
                    }
                    prefs.setLocalDataOwnerUid(currentUser.getUid());
                });
            }

            mSessionManager = SessionManager.getInstance(this);
            String existingSessionId = prefs.getCurrentSessionId();
            if (existingSessionId == null || existingSessionId.trim().isEmpty()) {
                String newSessionId = java.util.UUID.randomUUID().toString();
                String cachedFcm = prefs.getFcmToken();
                new com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource().writeSession(
                        currentUser.getUid(),
                        newSessionId,
                        com.prosumerchat.app.util.DeviceInfoProvider.getDeviceId(this),
                        com.prosumerchat.app.util.DeviceInfoProvider.getDeviceName(),
                        com.prosumerchat.app.util.DeviceInfoProvider.getOsVersion(),
                        cachedFcm != null ? cachedFcm : ""
                ).addOnCompleteListener(task -> {
                    if (!task.isSuccessful()) {
                        // Ghi phiên lỗi (mạng/quyền): chưa theo dõi phiên lần này, lần mở app sau thử lại
                        android.util.Log.w("MainActivity", "writeSession failed; session tracking skipped",
                                task.getException());
                        return;
                    }
                    prefs.setCurrentSessionId(newSessionId);
                    if (!isFinishing() && !isDestroyed()) {
                        mSessionManager.startListening(currentUser.getUid(), this);
                        ChatMessagingService.syncCurrentToken(getApplicationContext());
                    }
                });
            } else {
                mSessionManager.startListening(currentUser.getUid(), this);
                ChatMessagingService.syncCurrentToken(getApplicationContext());
            }

            com.prosumerchat.app.util.CurrentUserName.syncFromProfile(currentUser);

            // Bắt đầu đồng bộ realtime danh bạ / lời mời kết bạn vào Room (Dev B)
            FriendRepository friendRepo = FriendRepository.getInstance();
            friendRepo.startRealtimeSync(currentUser.getUid());
            friendRepo.getIncomingRequestCount(currentUser.getUid()).observe(this, count -> {
                latestIncomingFriendRequestCount = count != null ? count : 0;
                updateMainMenuRequestBadge();
            });
            // Đồng bộ realtime danh sách hội thoại (/chats) của người dùng vào Room
            chatsSyncRegistration = ChatRepository.getInstance(this).startUserChatsSync();
            // Thẻ 7: thẻ việc mình liên quan (thông báo khi app chạy, lịch nhắc hạn) + kiểm tra 15 phút khi app tắt
            com.prosumerchat.app.data.repository.TaskRepository taskRepo =
                    com.prosumerchat.app.data.repository.TaskRepository.getInstance(this);
            taskRepo.startMyTasksListener();
            taskRepo.rescheduleMyRemindersAsync();
            com.prosumerchat.app.task.TaskSyncWorker.schedule(this);
        }

        // Android 13+: xin quyền hiển thị thông báo (từ chối thì app vẫn chạy, chỉ không có push)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        }

        OutboxNetworkMonitor.register(getApplicationContext());

        if (savedInstanceState == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .setReorderingAllowed(true)
                    .replace(R.id.pane_chat_list, new ChatListFragment())
                    .replace(R.id.pane_chat_detail, new ChatDetailFragment())
                    .commit();
        }

        handleOpenChatIntent(getIntent());

        // Khóa kéo ngang trực tiếp trên SlidingPaneLayout để không tranh cử chỉ chạm ở mép trái (nút mũi tên Back)
        binding.slidingPaneLayout.setLockMode(SlidingPaneLayout.LOCK_MODE_LOCKED);

        // Kết nối nút Back hệ thống với trạng thái đóng/mở của SlidingPaneLayout trên điện thoại
        twoPaneBackCallback = new TwoPaneOnBackPressedCallback(binding.slidingPaneLayout, this::dismissMainMenuPopup);
        getOnBackPressedDispatcher().addCallback(this, twoPaneBackCallback);
        binding.slidingPaneLayout.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (twoPaneBackCallback != null && binding != null) {
                twoPaneBackCallback.syncEnabledState();
            }
        });

        // Banner: nhắc xác minh email (Dev A)
        setupEmailVerificationBanner();

        // Hiển thị thông báo nếu được chuyển đến từ session revoke
        if (getIntent().getBooleanExtra("EXTRA_SESSION_REVOKED", false)) {
            Snackbar.make(binding.getRoot(),
                    R.string.error_session_revoked, Snackbar.LENGTH_LONG).show();
        }
    }

    // ── Toolbar & Edge-to-Edge Insets (Dev B entry points) ──────────────────

    private void setupMainToolbarAndInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootMain, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomInset = Math.max(systemBars.bottom, ime.bottom);
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, bottomInset);
            return insets;
        });
        ViewCompat.requestApplyInsets(binding.rootMain);

        binding.btnMainCompose.setOnClickListener(v -> showMainMenu(v));
        OtterBottomNavHelper.bind(this, binding.includeBottomNav.getRoot(), OtterBottomNavHelper.TAB_CHATS);
    }

    private void showMainMenu(@NonNull View anchor) {
        if (mainMenuPopup != null && mainMenuPopup.isShowing()) {
            mainMenuPopup.dismiss();
        }
        View popupView = LayoutInflater.from(this).inflate(R.layout.popup_main_menu, null);
        int popupWidthPx = getResources().getDimensionPixelSize(R.dimen.popup_menu_width);
        PopupWindow popupWindow = new PopupWindow(
                popupView,
                popupWidthPx,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true
        );
        popupWindow.setOutsideTouchable(true);
        popupWindow.setElevation(16f);
        popupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        bindMenuRow(
                popupView.findViewById(R.id.rowProfile),
                R.drawable.ic_person_outline,
                getString(R.string.profile_title),
                () -> {
                    popupWindow.dismiss();
                    startActivity(new Intent(this, ProfileActivity.class));
                }
        );
        bindMenuRow(
                popupView.findViewById(R.id.rowFriends),
                R.drawable.ic_people_outline,
                getString(R.string.label_friends),
                latestIncomingFriendRequestCount,
                () -> {
                    popupWindow.dismiss();
                    startActivity(new Intent(this, FriendsActivity.class));
                }
        );
        bindMenuRow(
                popupView.findViewById(R.id.rowCreateGroup),
                R.drawable.ic_group_add,
                getString(R.string.group_create_title),
                () -> {
                    popupWindow.dismiss();
                    createGroupLauncher.launch(new Intent(this, CreateGroupActivity.class));
                }
        );
        bindMenuRow(
                popupView.findViewById(R.id.rowSettings),
                R.drawable.ic_settings,
                getString(R.string.action_settings),
                () -> {
                    popupWindow.dismiss();
                    startActivity(new Intent(this, SettingsActivity.class));
                }
        );

        int yOff = getResources().getDimensionPixelSize(R.dimen.popup_menu_vertical_offset);
        int endMargin = getResources().getDimensionPixelSize(R.dimen.popup_menu_end_margin);
        int xOff = anchor.getWidth() - popupWidthPx - endMargin;
        popupWindow.showAsDropDown(anchor, xOff, yOff);
        mainMenuPopup = popupWindow;
    }

    private void updateMainMenuRequestBadge() {
        if (binding == null) {
            return;
        }
        if (latestIncomingFriendRequestCount > 0) {
            binding.badgeMainMenuRequests.setVisibility(View.VISIBLE);
            binding.badgeMainMenuRequests.setText(
                    latestIncomingFriendRequestCount > 99
                            ? "99+"
                            : String.valueOf(latestIncomingFriendRequestCount)
            );
        } else {
            binding.badgeMainMenuRequests.setVisibility(View.GONE);
        }
    }

    private void bindMenuRow(@NonNull View row, int iconRes, @NonNull String title, @NonNull Runnable onClick) {
        bindMenuRow(row, iconRes, title, 0, onClick);
    }

    private void bindMenuRow(
            @NonNull View row,
            int iconRes,
            @NonNull String title,
            int badgeCount,
            @NonNull Runnable onClick
    ) {
        ((ImageView) row.findViewById(R.id.ivMenuIcon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.tvMenuTitle)).setText(title);
        TextView tvBadge = row.findViewById(R.id.tvMenuBadge);
        if (tvBadge != null) {
            if (badgeCount > 0) {
                tvBadge.setVisibility(View.VISIBLE);
                tvBadge.setText(badgeCount > 99 ? "99+" : String.valueOf(badgeCount));
            } else {
                tvBadge.setVisibility(View.GONE);
            }
        }
        row.setOnClickListener(v -> onClick.run());
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOpenChatIntent(intent);
    }

    private void handleOpenChatIntent(@Nullable Intent intent) {
        if (intent == null || binding == null) {
            return;
        }
        String openChatId = intent.getStringExtra(EXTRA_OPEN_CHAT_ID);
        if (TextUtils.isEmpty(openChatId)) {
            return;
        }
        String openChatTitle = intent.getStringExtra(EXTRA_OPEN_CHAT_TITLE);
        intent.removeExtra(EXTRA_OPEN_CHAT_ID);
        intent.removeExtra(EXTRA_OPEN_CHAT_TITLE);
        openChatDetail(openChatId, openChatTitle);
    }

    private void openChatDetail(@NonNull String chatId, @Nullable String chatTitle) {
        if (binding == null) {
            return;
        }
        FragmentTransaction transaction = getSupportFragmentManager()
                .beginTransaction()
                .setReorderingAllowed(true)
                .replace(
                        R.id.pane_chat_detail,
                        ChatDetailFragment.newInstance(chatId, chatTitle)
                );

        if (binding.slidingPaneLayout.isOpen()) {
            transaction.setTransition(FragmentTransaction.TRANSIT_FRAGMENT_FADE);
        }

        transaction.commit();
        dismissMainMenuPopup();
        binding.slidingPaneLayout.post(() -> {
            if (binding != null) {
                binding.slidingPaneLayout.openPane();
                if (twoPaneBackCallback != null && binding.slidingPaneLayout.isSlideable()) {
                    twoPaneBackCallback.setEnabled(true);
                }
            }
        });
    }

    /**
     * Đóng khung chat chi tiết và quay về danh sách cuộc trò chuyện (gọi từ nút mũi tên ← của ChatDetailFragment).
     */
    public void closeChatDetail() {
        if (binding == null) {
            return;
        }
        if (binding.slidingPaneLayout.isSlideable()) {
            binding.slidingPaneLayout.closePane();
            if (twoPaneBackCallback != null) {
                twoPaneBackCallback.setEnabled(false);
            }
        }
    }

    private void dismissMainMenuPopup() {
        if (mainMenuPopup != null && mainMenuPopup.isShowing()) {
            mainMenuPopup.dismiss();
        }
    }

    @Override
    public void onChatSelected(@NonNull ChatEntity chat) {
        if (chat.isSecureMode()) {
            if (!com.prosumerchat.app.security.BiometricLockHelper.canAuthenticate(this)) {
                openChatDetail(chat.getChatId(), chat.getTitle());
                if (binding != null) {
                    Snackbar.make(
                            binding.getRoot(),
                            R.string.secure_chat_no_device_lock_warning,
                            Snackbar.LENGTH_LONG
                    ).show();
                }
                return;
            }
            if (com.prosumerchat.app.security.AppLockManager.getInstance()
                    .shouldPromptForSecureChat(chat.getChatId(), true)) {
                com.prosumerchat.app.security.BiometricLockHelper.authenticate(
                        this,
                        getString(R.string.secure_chat_prompt_title),
                        getString(R.string.secure_chat_prompt_subtitle),
                        new com.prosumerchat.app.security.BiometricLockHelper.AuthCallback() {
                            @Override
                            public void onSucceeded() {
                                com.prosumerchat.app.security.AppLockManager.getInstance()
                                        .markSecureChatUnlocked(chat.getChatId());
                                openChatDetail(chat.getChatId(), chat.getTitle());
                            }

                            @Override
                            public void onCancelledOrFailed() {
                                // Giữ nguyên ở danh sách chat
                            }
                        }
                );
                return;
            }
        }
        openChatDetail(chat.getChatId(), chat.getTitle());
    }

    // ── Auth Gate (Dev A) ────────────────────────────────────────────────────

    private boolean isAuthValid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return false;

        String sessionId = SecurePreferencesManager.getInstance(this).getCurrentSessionId();
        return sessionId != null && !sessionId.isEmpty();
    }

    private void setupEmailVerificationBanner() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) return;

        boolean isLimitedMode = getIntent().getBooleanExtra(EXTRA_LIMITED_MODE, false);

        if (!user.isEmailVerified() && isLimitedMode) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(),
                                R.string.warning_email_not_verified,
                                Snackbar.LENGTH_INDEFINITE)
                        .setAction(R.string.action_verify_now, v ->
                                startActivity(new Intent(this, VerifyEmailActivity.class)))
                        .show();
            }
        }
    }

    // ── SessionRevokedCallback (Dev A) ───────────────────────────────────────

    @Override
    public void onSessionRevoked() {
        com.prosumerchat.app.security.AppLockManager.getInstance().clearSessionLocks();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra("EXTRA_SESSION_REVOKED", true);
        startActivity(intent);
        finish();
    }

    // ── Lifecycle ────────────────────────────────────────────────────────────

    @Override
    protected void onResume() {
        super.onResume();
        if (!isAuthValid()) {
            redirectToLogin(false);
            return;
        }
        ChatMessagingService.retryPendingTokenSync(getApplicationContext());
    }

    @Override
    protected void onDestroy() {
        if (mainMenuPopup != null && mainMenuPopup.isShowing()) {
            mainMenuPopup.dismiss();
        }
        mainMenuPopup = null;
        if (mSessionManager != null) {
            mSessionManager.stopListening();
        }
        if (chatsSyncRegistration != null) {
            chatsSyncRegistration.remove();
            chatsSyncRegistration = null;
        }
        if (isFinishing()) {
            com.prosumerchat.app.data.repository.TaskRepository.getInstance(this).stopMyTasksListener();
        }
        super.onDestroy();
        binding = null;
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    private void redirectToLogin(boolean sessionRevoked) {
        com.prosumerchat.app.security.AppLockManager.getInstance().clearSessionLocks();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (sessionRevoked) {
            intent.putExtra("EXTRA_SESSION_REVOKED", true);
        }
        startActivity(intent);
        finish();
    }

    /**
     * Callback xử lý nút Back trên màn hình nhỏ khi pane phải đang mở (theo tài liệu SlidingPaneLayout).
     */
    private static class TwoPaneOnBackPressedCallback extends OnBackPressedCallback
            implements SlidingPaneLayout.PanelSlideListener {

        private final SlidingPaneLayout slidingPaneLayout;
        private final Runnable onPaneStateChanged;

        TwoPaneOnBackPressedCallback(
                @NonNull SlidingPaneLayout slidingPaneLayout,
                @NonNull Runnable onPaneStateChanged
        ) {
            super(slidingPaneLayout.isSlideable() && slidingPaneLayout.isOpen());
            this.slidingPaneLayout = slidingPaneLayout;
            this.onPaneStateChanged = onPaneStateChanged;
            slidingPaneLayout.addPanelSlideListener(this);
        }

        void syncEnabledState() {
            setEnabled(slidingPaneLayout.isSlideable() && slidingPaneLayout.isOpen());
        }

        @Override
        public void handleOnBackPressed() {
            slidingPaneLayout.closePane();
            setEnabled(false);
        }

        @Override
        public void onPanelSlide(@NonNull View panel, float slideOffset) {
            // Không cần xử lý
        }

        @Override
        public void onPanelOpened(@NonNull View panel) {
            setEnabled(slidingPaneLayout.isSlideable());
            onPaneStateChanged.run();
        }

        @Override
        public void onPanelClosed(@NonNull View panel) {
            setEnabled(false);
            onPaneStateChanged.run();
        }
    }
}