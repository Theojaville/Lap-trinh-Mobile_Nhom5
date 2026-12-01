package com.prosumerchat.app.ui.main;

import android.os.Bundle;
import android.view.View;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentTransaction;
import androidx.slidingpanelayout.widget.SlidingPaneLayout;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.repository.OutboxNetworkMonitor;
import com.prosumerchat.app.databinding.ActivityMainBinding;
import com.prosumerchat.app.ui.chatdetail.ChatDetailFragment;
import com.prosumerchat.app.ui.chatlist.ChatListFragment;

/**
 * MainActivity — Màn hình khung chính dùng SlidingPaneLayout 2-pane (FR-06.01).
 *
 * - Pane trái  : ChatListFragment (danh sách hội thoại).
 * - Pane phải  : ChatDetailFragment (chi tiết chat).
 * - Hỗ trợ nút Back đóng pane phải về pane trái trên điện thoại.
 * - Đăng ký OutboxNetworkMonitor để tự động xả hàng đợi Outbox khi có mạng trở lại.
 * - Tinh chỉnh Tablet/Foldable nâng cao (WindowManager) sẽ do Dev A phối hợp ở Tuần 4.
 */
public class MainActivity extends AppCompatActivity implements ChatListFragment.OnChatSelectedListener {

    private ActivityMainBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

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

        // TODO Dev A (Tuần 1): Kiểm tra trạng thái auth — nếu chưa login, redirect sang LoginActivity.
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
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
