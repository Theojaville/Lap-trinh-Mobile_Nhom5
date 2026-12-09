package com.prosumerchat.app.ui.main;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentTransaction;
import androidx.slidingpanelayout.widget.SlidingPaneLayout;

import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.OutboxNetworkMonitor;
import com.prosumerchat.app.databinding.ActivityMainBinding;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SessionManager;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.ui.auth.VerifyEmailActivity;
import com.prosumerchat.app.ui.chatdetail.ChatDetailFragment;
import com.prosumerchat.app.ui.chatlist.ChatListFragment;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.group.CreateGroupActivity;
import com.prosumerchat.app.ui.search.SearchActivity;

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

    private ActivityMainBinding binding;
    private SessionManager mSessionManager;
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
            mSessionManager = SessionManager.getInstance(this);
            mSessionManager.startListening(currentUser.getUid(), this);
            // Bắt đầu đồng bộ realtime danh bạ / lời mời kết bạn vào Room (Dev B)
            FriendRepository.getInstance().startRealtimeSync(currentUser.getUid());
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

        // Kết nối nút Back hệ thống với trạng thái đóng/mở của SlidingPaneLayout trên điện thoại
        getOnBackPressedDispatcher().addCallback(
                this,
                new TwoPaneOnBackPressedCallback(binding.slidingPaneLayout)
        );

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
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.toolbarMain.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_create_group) {
                createGroupLauncher.launch(new Intent(this, CreateGroupActivity.class));
                return true;
            }
            if (id == R.id.action_open_search) {
                startActivity(new Intent(this, SearchActivity.class));
                return true;
            }
            if (id == R.id.action_open_friends) {
                startActivity(new Intent(this, FriendsActivity.class));
                return true;
            }
            return false;
        });
    }

    @Override
    public void onChatSelected(@NonNull ChatEntity chat) {
        FragmentTransaction transaction = getSupportFragmentManager()
                .beginTransaction()
                .setReorderingAllowed(true)
                .replace(
                        R.id.pane_chat_detail,
                        ChatDetailFragment.newInstance(chat.getChatId(), chat.getTitle())
                );

        if (binding.slidingPaneLayout.isOpen()) {
            transaction.setTransition(FragmentTransaction.TRANSIT_FRAGMENT_FADE);
        }

        transaction.commit();
        binding.slidingPaneLayout.openPane();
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
        }
    }

    @Override
    protected void onDestroy() {
        if (mSessionManager != null) {
            mSessionManager.stopListening();
        }
        super.onDestroy();
        binding = null;
    }

    // ── Helpers ─────────────────────────────────────────────────────────────

    private void redirectToLogin(boolean sessionRevoked) {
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

        TwoPaneOnBackPressedCallback(@NonNull SlidingPaneLayout slidingPaneLayout) {
            super(slidingPaneLayout.isSlideable() && slidingPaneLayout.isOpen());
            this.slidingPaneLayout = slidingPaneLayout;
            slidingPaneLayout.addPanelSlideListener(this);
        }

        @Override
        public void handleOnBackPressed() {
            slidingPaneLayout.closePane();
        }

        @Override
        public void onPanelSlide(@NonNull View panel, float slideOffset) {
            // Không cần xử lý
        }

        @Override
        public void onPanelOpened(@NonNull View panel) {
            setEnabled(slidingPaneLayout.isSlideable());
        }

        @Override
        public void onPanelClosed(@NonNull View panel) {
            setEnabled(false);
        }
    }
}